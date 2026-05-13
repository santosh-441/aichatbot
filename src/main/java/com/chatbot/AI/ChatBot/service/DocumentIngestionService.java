package com.chatbot.AI.ChatBot.service;

import com.chatbot.AI.ChatBot.models.Document;
import com.chatbot.AI.ChatBot.models.User;
import com.chatbot.AI.ChatBot.repository.DocumentChunkDao;
import com.chatbot.AI.ChatBot.repository.DocumentRepository;
import com.chatbot.AI.ChatBot.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@Service
public class DocumentIngestionService {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestionService.class);

    private final DocumentRepository documentRepository;
    private final DocumentChunkDao chunkDao;
    private final UserRepository userRepository;
    private final PdfTextExtractor pdfExtractor;
    private final TextChunker chunker;
    private final EmbeddingService embeddingService;

    public DocumentIngestionService(DocumentRepository documentRepository,
                                    DocumentChunkDao chunkDao,
                                    UserRepository userRepository,
                                    PdfTextExtractor pdfExtractor,
                                    TextChunker chunker,
                                    EmbeddingService embeddingService) {
        this.documentRepository = documentRepository;
        this.chunkDao = chunkDao;
        this.userRepository = userRepository;
        this.pdfExtractor = pdfExtractor;
        this.chunker = chunker;
        this.embeddingService = embeddingService;
    }

    @Transactional
    public Document ingest(String username, MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file is empty");
        }

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));

        String filename = file.getOriginalFilename();
        String mime = file.getContentType();
        long size = file.getSize();
        byte[] bytes = file.getBytes();

        // 1. Extract text
        String text = extractText(filename, mime, bytes);
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Could not extract any text from this file");
        }

        // 2. Chunk
        List<String> chunks = chunker.chunk(text);
        if (chunks.isEmpty()) {
            throw new IllegalArgumentException("Text could not be chunked");
        }
        log.info("Ingesting '{}' for user '{}': {} chunks", filename, username, chunks.size());

        // 3. Persist document row AND flush so the FK is visible to JdbcTemplate
        Document doc = Document.builder()
                .user(user)
                .filename(filename)
                .mimeType(mime)
                .sizeBytes(size)
                .chunkCount(0)
                .build();
        doc = documentRepository.saveAndFlush(doc);   // ← KEY CHANGE

        // 4. Embed + insert each chunk
        int inserted = 0;
        for (int i = 0; i < chunks.size(); i++) {
            String chunk = chunks.get(i);
            try {
                float[] embedding = embeddingService.embed(chunk);
                chunkDao.insert(doc.getId(), user.getId(), i, chunk, embedding);
                inserted++;
            } catch (Exception e) {
                log.error("Failed to embed chunk {} of {}: {}", i, filename, e.getMessage());
            }
        }

        if (inserted == 0) {
            throw new RuntimeException("Failed to store any chunks. Check Ollama and embedding model.");
        }

        // 5. Update chunk count
        doc.setChunkCount(inserted);
        doc = documentRepository.saveAndFlush(doc);

        log.info("Ingested '{}': {}/{} chunks stored", filename, inserted, chunks.size());
        return doc;
    }

    @Transactional(readOnly = true)
    public List<Document> listForUser(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));
        return documentRepository.findByUserOrderByCreatedAtDesc(user);
    }

    @Transactional
    public void delete(String username, UUID documentId) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));
        Document doc = documentRepository.findByIdAndUser(documentId, user)
                .orElseThrow(() -> new AccessDeniedException("Document not found or not yours"));
        // FK cascade deletes chunks
        documentRepository.delete(doc);
    }

    private String extractText(String filename, String mimeType, byte[] bytes) {
        String name = (filename != null) ? filename.toLowerCase() : "";
        boolean isPdf = "application/pdf".equalsIgnoreCase(mimeType) || name.endsWith(".pdf");
        boolean isText = (mimeType != null && mimeType.startsWith("text/"))
                || name.endsWith(".txt") || name.endsWith(".md");

        if (isPdf) {
            return pdfExtractor.extract(bytes);
        } else if (isText) {
            return new String(bytes, StandardCharsets.UTF_8);
        } else {
            throw new IllegalArgumentException(
                    "Unsupported file type. Supported: PDF, .txt, .md");
        }
    }
}