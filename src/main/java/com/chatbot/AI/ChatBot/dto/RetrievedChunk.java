package com.chatbot.AI.ChatBot.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.UUID;

@Data
@AllArgsConstructor
public class RetrievedChunk {
    private UUID chunkId;
    private UUID documentId;
    private String filename;
    private int chunkIndex;
    private String content;
    private double distance;     // cosine distance (smaller = more similar)
}