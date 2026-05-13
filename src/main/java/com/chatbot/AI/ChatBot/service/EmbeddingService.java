package com.chatbot.AI.ChatBot.service;

import com.chatbot.AI.ChatBot.dto.OllamaEmbeddingRequest;
import com.chatbot.AI.ChatBot.dto.OllamaEmbeddingResponse;
import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
public class EmbeddingService {

    private final RestClient restClient;
    private final String embeddingModel;
    @Getter
    private final int dimensions;

    public EmbeddingService(
            @Value("${ollama.base-url}") String baseUrl,
            @Value("${ollama.embedding-model}") String embeddingModel,
            @Value("${ollama.embedding-dimensions}") int dimensions) {
        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
        this.embeddingModel = embeddingModel;
        this.dimensions = dimensions;
    }

    /**
     * Generate an embedding vector for the given text.
     * Returns a float[] of length `dimensions`.
     */
    public float[] embed(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Cannot embed empty text");
        }
        try {
            OllamaEmbeddingResponse response = restClient.post()
                    .uri("/api/embeddings")
                    .body(new OllamaEmbeddingRequest(embeddingModel, text))
                    .retrieve()
                    .body(OllamaEmbeddingResponse.class);

            if (response == null || response.getEmbedding() == null) {
                throw new RuntimeException("Empty embedding response from Ollama");
            }
            if (response.getEmbedding().length != dimensions) {
                throw new RuntimeException(
                        "Expected " + dimensions + "-dim vector but got "
                                + response.getEmbedding().length
                                + ". Check ollama.embedding-dimensions config.");
            }
            return response.getEmbedding();
        } catch (RestClientException ex) {
            throw new RuntimeException("Failed to call embeddings: " +  ex);
        }
    }

    public String getModelName() {
        return embeddingModel;
    }
}