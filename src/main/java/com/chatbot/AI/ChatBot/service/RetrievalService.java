package com.chatbot.AI.ChatBot.service;

import com.chatbot.AI.ChatBot.dto.RetrievedChunk;
import com.chatbot.AI.ChatBot.models.User;
import com.chatbot.AI.ChatBot.repository.DocumentChunkDao;
import com.chatbot.AI.ChatBot.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class RetrievalService {

    private static final Logger log = LoggerFactory.getLogger(RetrievalService.class);

    private final EmbeddingService embeddingService;
    private final DocumentChunkDao chunkDao;
    private final UserRepository userRepository;
    private final int topK;
    private final double maxDistance;

    public RetrievalService(EmbeddingService embeddingService,
                            DocumentChunkDao chunkDao,
                            UserRepository userRepository,
                            @Value("${rag.top-k:5}") int topK,
                            @Value("${rag.max-distance:1.2}") double maxDistance) {
        this.embeddingService = embeddingService;
        this.chunkDao = chunkDao;
        this.userRepository = userRepository;
        this.topK = topK;
        this.maxDistance = maxDistance;
    }

    /**
     * Retrieves chunks relevant to the given query for a user.
     * Returns empty list if no chunks meet the relevance threshold.
     */
    public List<RetrievedChunk> retrieve(String username, String query) {
        if (query == null || query.isBlank()) return List.of();

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));

        long start = System.currentTimeMillis();
        float[] queryVec = embeddingService.embed(query);
        long embedMs = System.currentTimeMillis() - start;

        start = System.currentTimeMillis();
        List<RetrievedChunk> raw = chunkDao.findSimilar(user.getId(), queryVec, topK);
        long searchMs = System.currentTimeMillis() - start;

        // Filter out chunks that are too dissimilar to be relevant
        List<RetrievedChunk> filtered = raw.stream()
                .filter(c -> c.getDistance() <= maxDistance)
                .toList();

        log.info("RAG retrieve for '{}': embed={}ms search={}ms candidates={} kept={}",
                username, embedMs, searchMs, raw.size(), filtered.size());

        return filtered;
    }
}