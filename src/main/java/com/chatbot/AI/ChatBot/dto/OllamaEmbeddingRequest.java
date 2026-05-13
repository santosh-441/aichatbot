package com.chatbot.AI.ChatBot.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class OllamaEmbeddingRequest {
    private String model;
    private String prompt;
}
