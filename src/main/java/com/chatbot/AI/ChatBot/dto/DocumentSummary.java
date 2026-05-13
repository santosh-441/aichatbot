package com.chatbot.AI.ChatBot.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.Instant;
import java.util.UUID;

@Data
@AllArgsConstructor
public class DocumentSummary {
    private UUID id;
    private String filename;
    private String mimeType;
    private Long sizeBytes;
    private Integer chunkCount;
    private Instant createdAt;
}