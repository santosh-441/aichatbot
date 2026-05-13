package com.chatbot.AI.ChatBot.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import java.util.List;

@Data
@AllArgsConstructor
public class OllamaChatRequest {
    private String model;
    private List<Message> messages;
    private boolean stream;

}
