package com.chatbot.AI.ChatBot.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.Instant;
import java.util.UUID;

@Data
@AllArgsConstructor
public class ConversationSummary {
    private UUID id;
    private String title;
    private boolean hasSystemPrompt;
    private boolean useRag;
    private Instant createdAt;
    private Instant updatedAt;
}
