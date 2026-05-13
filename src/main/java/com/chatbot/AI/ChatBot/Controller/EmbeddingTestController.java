package com.chatbot.AI.ChatBot.Controller;

import com.chatbot.AI.ChatBot.service.EmbeddingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.Map;

@RestController
@RequestMapping("/api/embeddings")
@Tag(name = "Embeddings (test)", description = "Sanity-check endpoints for the embedding pipeline")
public class EmbeddingTestController {

    private final EmbeddingService embeddingService;

    public EmbeddingTestController(EmbeddingService embeddingService) {
        this.embeddingService = embeddingService;
    }

    @Operation(summary = "Embed text and return a vector preview")
    @PostMapping(value = "/test",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> testEmbed(
            @AuthenticationPrincipal UserDetails principal,
            @RequestBody Map<String, String> body) {

        String text = body.get("text");
        if (text == null || text.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Provide 'text' in JSON body"));
        }

        long start = System.currentTimeMillis();
        float[] vec = embeddingService.embed(text);
        long duration = System.currentTimeMillis() - start;

        // Truncated preview so the response isn't huge
        int previewLen = Math.min(8, vec.length);
        float[] preview = Arrays.copyOf(vec, previewLen);

        return ResponseEntity.ok(Map.of(
                "model", embeddingService.getModelName(),
                "dimensions", vec.length,
                "durationMs", duration,
                "preview", preview,
                "note", "First " + previewLen + " dimensions shown of " + vec.length + " total."
        ));
    }
}