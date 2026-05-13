package com.chatbot.AI.ChatBot.Controller;

import com.chatbot.AI.ChatBot.dto.DocumentSummary;
import com.chatbot.AI.ChatBot.models.Document;
import com.chatbot.AI.ChatBot.service.DocumentIngestionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/documents")
@Tag(name = "Documents", description = "Upload and manage RAG knowledge base")
public class DocumentController {

    private final DocumentIngestionService ingestionService;

    public DocumentController(DocumentIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @Operation(summary = "Upload a PDF or text file. Will be chunked and embedded.")
    @PostMapping(value = "/upload",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DocumentSummary> upload(
            @AuthenticationPrincipal UserDetails principal,
            @RequestParam("file") MultipartFile file) throws IOException {

        Document doc = ingestionService.ingest(principal.getUsername(), file);
        return ResponseEntity.ok(toSummary(doc));
    }

    @Operation(summary = "List my uploaded documents")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<DocumentSummary>> list(
            @AuthenticationPrincipal UserDetails principal) {
        List<DocumentSummary> docs = ingestionService.listForUser(principal.getUsername())
                .stream()
                .map(this::toSummary)
                .toList();
        return ResponseEntity.ok(docs);
    }

    @Operation(summary = "Delete a document and all its chunks")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal UserDetails principal,
            @PathVariable UUID id) {
        ingestionService.delete(principal.getUsername(), id);
        return ResponseEntity.noContent().build();
    }

    private DocumentSummary toSummary(Document d) {
        return new DocumentSummary(
                d.getId(), d.getFilename(), d.getMimeType(),
                d.getSizeBytes(), d.getChunkCount(), d.getCreatedAt()
        );
    }
}