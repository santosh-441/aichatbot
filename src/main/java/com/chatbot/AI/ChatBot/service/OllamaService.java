package com.chatbot.AI.ChatBot.service;

import com.chatbot.AI.ChatBot.dto.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

@Service
public class OllamaService {

    private final RestClient restClient;
    private final String model;
    private final ObjectMapper mapper = new ObjectMapper();

    public OllamaService(
            @Value("${ollama.base-url}") String baseUrl,
            @Value("${ollama.model}") String model) {
        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
        this.model = model;
    }

    public OllamaChatResponse chat(List<Message> messages) {
        OllamaChatRequest request = new OllamaChatRequest(model, messages, false);
        try {
            return restClient.post()
                    .uri("/api/chat")
                    .body(request)
                    .retrieve()
                    .body(OllamaChatResponse.class);
        } catch (RestClientException ex) {
            throw new RuntimeException("Failed to call Ollama chat: ", ex);
        }
    }

    /**
     * Streams chunks from Ollama. Calls onChunk for each token, onDone when complete.
     * This blocks the calling thread until streaming finishes.
     */
    public void chatStream(List<Message> messages,
                           Consumer<String> onChunk,
                           Consumer<String> onDone,
                           Consumer<Throwable> onError) {

        OllamaChatRequest request = new OllamaChatRequest(model, messages, true); // stream=true

        try {
            restClient.post()
                    .uri("/api/chat")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .exchange((req, res) -> {
                        try (InputStream is = res.getBody();
                             BufferedReader reader = new BufferedReader(
                                     new InputStreamReader(is, StandardCharsets.UTF_8))) {

                            StringBuilder full = new StringBuilder();
                            String line;
                            while ((line = reader.readLine()) != null) {
                                if (line.isBlank()) continue;
                                OllamaChatStreamChunk chunk =
                                        mapper.readValue(line, OllamaChatStreamChunk.class);

                                if (chunk.getMessage() != null
                                        && chunk.getMessage().getContent() != null) {
                                    String piece = chunk.getMessage().getContent();
                                    full.append(piece);
                                    onChunk.accept(piece);
                                }
                                if (chunk.isDone()) {
                                    onDone.accept(full.toString());
                                    break;
                                }
                            }
                            return null;
                        } catch (IOException e) {
                            onError.accept(e);
                            return null;
                        }
                    });
        } catch (Exception ex) {
            onError.accept(ex);
        }
    }

    public String getModelName() {
        return model;
    }
}