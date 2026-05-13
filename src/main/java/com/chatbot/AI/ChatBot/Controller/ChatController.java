package com.chatbot.AI.ChatBot.Controller;

import com.chatbot.AI.ChatBot.dto.*;
import com.chatbot.AI.ChatBot.models.ChatMessage;
import com.chatbot.AI.ChatBot.models.Conversation;
import com.chatbot.AI.ChatBot.service.ConversationService;
import com.chatbot.AI.ChatBot.service.OllamaService;
import com.chatbot.AI.ChatBot.service.RetrievalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

@RestController
@RequestMapping("/api/chat")
@Tag(name = "Chat", description = "Chat with persisted history, personas, and RAG")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    private final OllamaService ollamaService;
    private final ConversationService conversationService;
    private final RetrievalService retrievalService;
    private final Executor streamExecutor = Executors.newCachedThreadPool();

    public ChatController(OllamaService ollamaService,
                          ConversationService conversationService,
                          RetrievalService retrievalService) {
        this.ollamaService = ollamaService;
        this.conversationService = conversationService;
        this.retrievalService = retrievalService;
    }

    /* =========================================================
       Conversation management endpoints
       ========================================================= */

    @Operation(summary = "List my conversations")
    @GetMapping(value = "/conversations", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<ConversationSummary>> listConversations(
            @AuthenticationPrincipal UserDetails principal) {
        return ResponseEntity.ok(conversationService.listForUser(principal.getUsername()));
    }

    @Operation(summary = "Get a conversation with all its messages")
    @GetMapping(value = "/conversations/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ConversationDetail> getConversation(
            @AuthenticationPrincipal UserDetails principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(conversationService.getDetail(principal.getUsername(), id));
    }

    @Operation(summary = "Delete a conversation")
    @DeleteMapping("/conversations/{id}")
    public ResponseEntity<Void> deleteConversation(
            @AuthenticationPrincipal UserDetails principal,
            @PathVariable UUID id) {
        conversationService.delete(principal.getUsername(), id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Health check")
    @GetMapping(value = "/health", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> health() {
        return ResponseEntity.ok("Chatbot API is up");
    }

    /* =========================================================
       Non-streaming chat endpoint (kept for compatibility / testing)
       ========================================================= */

    @Operation(summary = "Send a message and wait for the full reply (non-streaming)")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ChatResponse> chat(
            @AuthenticationPrincipal UserDetails principal,
            @RequestBody ChatRequest request) {

        if (request.getMessage() == null || request.getMessage().isBlank()) {
            return ResponseEntity.badRequest().build();
        }

        String username = principal.getUsername();

        Conversation conv = conversationService.getOrCreate(
                username,
                request.getConversationId(),
                request.getMessage(),
                request.getSystemPrompt(),
                request.getUseRag());

        conversationService.appendMessage(conv, "user", request.getMessage());

        // Retrieve RAG context if the conversation has it enabled
        List<RetrievedChunk> retrieved = List.of();
        if (Boolean.TRUE.equals(conv.getUseRag())) {
            try {
                retrieved = retrievalService.retrieve(username, request.getMessage());
            } catch (Exception e) {
                log.warn("RAG retrieval failed: {}", e.getMessage());
            }
        }

        List<Message> history = buildHistoryForOllama(conv, retrieved);

        long start = System.currentTimeMillis();
        OllamaChatResponse ollamaResponse = ollamaService.chat(history);
        long duration = System.currentTimeMillis() - start;

        String reply = ollamaResponse.getMessage().getContent();
        conversationService.appendMessage(conv, "assistant", reply);

        return ResponseEntity.ok(new ChatResponse(
                reply, conv.getId(), ollamaResponse.getModel(), duration));
    }

    /* =========================================================
       Streaming chat endpoint (SSE) — the main one
       ========================================================= */

    @Operation(summary = "Send a message, stream the reply token-by-token (SSE)")
    @PostMapping(value = "/stream",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(
            @AuthenticationPrincipal UserDetails principal,
            @RequestBody ChatRequest request) {

        // 0 = no timeout. The connection closes when we call .complete().
        SseEmitter emitter = new SseEmitter(0L);

        streamExecutor.execute(() -> {
            try {
                String username = principal.getUsername();

                Conversation conv;

                if (request.isRegenerate()) {
                    /* ===== REGENERATE: drop last assistant reply, re-stream a new one ===== */
                    if (request.getConversationId() == null) {
                        sendErrorAndClose(emitter, "regenerate requires conversationId");
                        return;
                    }
                    conv = conversationService.getOrCreate(
                            username, request.getConversationId(), null, null, null);
                    conversationService.removeLastAssistantMessage(conv);

                } else if (request.getEditMessageId() != null) {
                    /* ===== EDIT: truncate from a user message and re-stream ===== */
                    if (request.getMessage() == null || request.getMessage().isBlank()) {
                        sendErrorAndClose(emitter, "edit requires new message text");
                        return;
                    }
                    if (request.getConversationId() == null) {
                        sendErrorAndClose(emitter, "edit requires conversationId");
                        return;
                    }
                    conv = conversationService.getOrCreate(
                            username, request.getConversationId(), null, null, null);
                    ChatMessage editTarget = conversationService.requireOwnedMessage(
                            username, conv.getId(), request.getEditMessageId());
                    if (!"user".equals(editTarget.getRole())) {
                        sendErrorAndClose(emitter, "only user messages can be edited");
                        return;
                    }
                    conversationService.truncateFrom(conv, editTarget);
                    conversationService.appendMessage(conv, "user", request.getMessage());

                } else {
                    /* ===== NORMAL SEND ===== */
                    if (request.getMessage() == null || request.getMessage().isBlank()) {
                        sendErrorAndClose(emitter, "empty message");
                        return;
                    }
                    conv = conversationService.getOrCreate(
                            username,
                            request.getConversationId(),
                            request.getMessage(),
                            request.getSystemPrompt(),
                            request.getUseRag());
                    conversationService.appendMessage(conv, "user", request.getMessage());
                }

                /* ===== RAG retrieval (only if conversation has useRag=true) ===== */
                List<RetrievedChunk> retrieved = List.of();
                if (Boolean.TRUE.equals(conv.getUseRag())) {
                    String queryForRetrieval;
                    if (request.isRegenerate()) {
                        queryForRetrieval = findLastUserMessage(conv);
                    } else {
                        queryForRetrieval = request.getMessage();
                    }
                    if (queryForRetrieval != null && !queryForRetrieval.isBlank()) {
                        try {
                            retrieved = retrievalService.retrieve(username, queryForRetrieval);
                        } catch (Exception e) {
                            log.warn("RAG retrieval failed: {}", e.getMessage());
                            // Continue without RAG context rather than failing the whole chat
                        }
                    }
                }

                /* ===== Send metadata event ===== */
                emitter.send(SseEmitter.event()
                        .name("meta")
                        .data("{\"conversationId\":\"" + conv.getId() + "\"," +
                                "\"model\":\"" + ollamaService.getModelName() + "\"," +
                                "\"ragEnabled\":" + Boolean.TRUE.equals(conv.getUseRag()) + "}"));

                /* ===== Send sources event (before chunks start) ===== */
                if (!retrieved.isEmpty()) {
                    emitter.send(SseEmitter.event()
                            .name("sources")
                            .data(buildSourcesJson(retrieved)));
                }

                /* ===== Build the full prompt for Ollama ===== */
                List<Message> history = buildHistoryForOllama(conv, retrieved);

                /* ===== Stream the reply ===== */
                long start = System.currentTimeMillis();
                ollamaService.chatStream(
                        history,
                        chunk -> {
                            try {
                                String safe = chunk
                                        .replace("\\", "\\\\")
                                        .replace("\"", "\\\"")
                                        .replace("\n", "\\n")
                                        .replace("\r", "\\r");
                                emitter.send(SseEmitter.event()
                                        .name("chunk")
                                        .data("{\"content\":\"" + safe + "\"}"));
                            } catch (IOException e) {
                                emitter.completeWithError(e);
                            }
                        },
                        fullReply -> {
                            try {
                                conversationService.appendMessage(conv, "assistant", fullReply);
                                long duration = System.currentTimeMillis() - start;
                                emitter.send(SseEmitter.event()
                                        .name("done")
                                        .data("{\"durationMs\":" + duration + "}"));
                                emitter.complete();
                            } catch (IOException e) {
                                emitter.completeWithError(e);
                            }
                        },
                        emitter::completeWithError
                );

            } catch (Exception e) {
                log.error("Stream failed: {}", e.getMessage(), e);
                emitter.completeWithError(e);
            }
        });

        return emitter;
    }

    /* =========================================================
       Helpers
       ========================================================= */

    /**
     * Builds the message list sent to Ollama.
     * Combines (optional) persona system prompt with (optional) RAG context
     * into a single system message at the front, followed by the conversation.
     */
    private List<Message> buildHistoryForOllama(Conversation conv, List<RetrievedChunk> ragChunks) {
        List<Message> history = new ArrayList<>();

        StringBuilder sys = new StringBuilder();

        // 1. User's persona (if any)
        if (conv.getSystemPrompt() != null && !conv.getSystemPrompt().isBlank()) {
            sys.append(conv.getSystemPrompt().trim());
        }

        // 2. RAG context (if any)
        if (ragChunks != null && !ragChunks.isEmpty()) {
            if (sys.length() > 0) sys.append("\n\n");
            sys.append("You may use the following context from the user's uploaded documents to answer. ");
            sys.append("If the context is not relevant, ignore it and answer from general knowledge. ");
            sys.append("When you use information from the context, briefly cite the source filename.\n\n");
            sys.append("--- BEGIN CONTEXT ---\n");
            for (int i = 0; i < ragChunks.size(); i++) {
                RetrievedChunk c = ragChunks.get(i);
                sys.append("\n[").append(i + 1).append("] Source: ").append(c.getFilename())
                        .append(" (chunk ").append(c.getChunkIndex()).append(")\n");
                sys.append(c.getContent().trim()).append("\n");
            }
            sys.append("--- END CONTEXT ---");
        }

        if (sys.length() > 0) {
            history.add(new Message("system", sys.toString()));
        }

        // 3. Actual conversation messages
        conversationService.getMessages(conv).forEach(m ->
                history.add(new Message(m.getRole(), m.getContent())));

        return history;
    }

    /** Find the most recent user message in a conversation; null if none. */
    private String findLastUserMessage(Conversation conv) {
        var msgs = conversationService.getMessages(conv);
        for (int i = msgs.size() - 1; i >= 0; i--) {
            if ("user".equals(msgs.get(i).getRole())) {
                return msgs.get(i).getContent();
            }
        }
        return null;
    }

    /** Serialize retrieved chunks into a JSON payload for the SSE 'sources' event. */
    private String buildSourcesJson(List<RetrievedChunk> chunks) {
        StringBuilder sb = new StringBuilder("{\"sources\":[");
        for (int i = 0; i < chunks.size(); i++) {
            RetrievedChunk c = chunks.get(i);
            if (i > 0) sb.append(',');
            String preview = c.getContent().length() > 200
                    ? c.getContent().substring(0, 197) + "..."
                    : c.getContent();
            String safeFilename = jsonEscape(c.getFilename());
            String safePreview = jsonEscape(preview);
            sb.append("{\"filename\":\"").append(safeFilename).append("\",")
                    .append("\"chunkIndex\":").append(c.getChunkIndex()).append(",")
                    .append("\"distance\":").append(String.format("%.3f", c.getDistance())).append(",")
                    .append("\"preview\":\"").append(safePreview).append("\"}");
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String jsonEscape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    /** Sends an error event and closes the emitter. Swallows IOException since we're already closing. */
    private void sendErrorAndClose(SseEmitter emitter, String message) {
        try {
            emitter.send(SseEmitter.event()
                    .name("error")
                    .data("{\"message\":\"" + jsonEscape(message) + "\"}"));
        } catch (IOException ignored) {
        }
        emitter.complete();
    }
}