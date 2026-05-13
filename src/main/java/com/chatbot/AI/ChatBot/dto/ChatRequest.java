package com.chatbot.AI.ChatBot.dto;


import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;

import java.util.UUID;

@Data
@RequiredArgsConstructor
@AllArgsConstructor
public class ChatRequest {
    private String message;
    private UUID conversationId;
    private String systemPrompt;
    /** If true, skip persisting `message` (it's empty/ignored) and re-run the last user turn. */
    private boolean regenerate;
    private Boolean useRag;
    /** If set, delete this message and everything after, then send `message` as the new user turn. */
    private UUID editMessageId;
}
