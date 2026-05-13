package com.chatbot.AI.ChatBot.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@AllArgsConstructor
public class ConversationDetail {
    private UUID id;
    private String title;
    private String systemPrompt;        // ← NEW. Full text in detail view.
    private boolean useRag;
    private Instant createdAt;
    private Instant updatedAt;
    private List<MessageView> messages;
}
