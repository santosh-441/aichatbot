package com.chatbot.AI.ChatBot.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;


@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class OllamaChatStreamChunk {
    private String model;
    private Message message;   // contains role + content (the next token chunk)
    private boolean done;
}
