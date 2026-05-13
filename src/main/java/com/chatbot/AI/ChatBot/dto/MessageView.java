package com.chatbot.AI.ChatBot.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.Instant;
import java.util.UUID;

@Data
@AllArgsConstructor
public class MessageView {
    private UUID id;
    private String role;
    private String content;
    private Instant createdAt;
}