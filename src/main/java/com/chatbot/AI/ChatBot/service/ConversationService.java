package com.chatbot.AI.ChatBot.service;

import com.chatbot.AI.ChatBot.dto.*;
import com.chatbot.AI.ChatBot.models.ChatMessage;
import com.chatbot.AI.ChatBot.models.Conversation;
import com.chatbot.AI.ChatBot.models.User;
import com.chatbot.AI.ChatBot.repository.ChatMessageRepository;
import com.chatbot.AI.ChatBot.repository.ConversationRepository;
import com.chatbot.AI.ChatBot.repository.UserRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ConversationService {

    private final ConversationRepository conversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final UserRepository userRepository;

    public ConversationService(ConversationRepository conversationRepository,
                               ChatMessageRepository chatMessageRepository,
                               UserRepository userRepository) {
        this.conversationRepository = conversationRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<ConversationSummary> listForUser(String username) {
        User user = requireUser(username);
        return conversationRepository.findByUserOrderByUpdatedAtDesc(user)
                .stream()
                .map(c -> new ConversationSummary(
                        c.getId(),
                        c.getTitle(),
                        c.getSystemPrompt() != null && !c.getSystemPrompt().isBlank(),
                        Boolean.TRUE.equals(c.getUseRag()),
                        c.getCreatedAt(),
                        c.getUpdatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public ConversationDetail getDetail(String username, UUID conversationId) {
        Conversation conv = requireOwnedConversation(username, conversationId);
        List<MessageView> messages = chatMessageRepository
                .findByConversationOrderByCreatedAtAsc(conv)
                .stream()
                .map(m -> new MessageView(m.getId(), m.getRole(), m.getContent(), m.getCreatedAt()))
                .toList();
        return new ConversationDetail(
                conv.getId(),
                conv.getTitle(),
                conv.getSystemPrompt(),
                Boolean.TRUE.equals(conv.getUseRag()),
                conv.getCreatedAt(),
                conv.getUpdatedAt(),
                messages);
    }

    @Transactional
    public Conversation createForUser(String username, String firstUserMessage,
                                      String systemPrompt, Boolean useRag) {
        User user = requireUser(username);
        String title = makeTitle(firstUserMessage);
        Conversation conv = Conversation.builder()
                .user(user)
                .title(title)
                .systemPrompt(systemPrompt != null && !systemPrompt.isBlank() ? systemPrompt.trim() : null)
                .useRag(Boolean.TRUE.equals(useRag))
                .build();
        return conversationRepository.save(conv);
    }

    @Transactional
    public Conversation getOrCreate(String username, UUID conversationId,
                                    String firstUserMessage, String systemPrompt, Boolean useRag) {
        if (conversationId == null) {
            return createForUser(username, firstUserMessage, systemPrompt, useRag);
        }
        return requireOwnedConversation(username, conversationId);
    }

    @Transactional
    public void appendMessage(Conversation conv, String role, String content) {
        ChatMessage msg = ChatMessage.builder()
                .conversation(conv)
                .role(role)
                .content(content)
                .build();
        chatMessageRepository.save(msg);

        // Touch conversation's updatedAt so the sidebar reorders
        conv.setUpdatedAt(java.time.Instant.now());
        conversationRepository.save(conv);
    }

    @Transactional(readOnly = true)
    public List<ChatMessage> getMessages(Conversation conv) {
        return chatMessageRepository.findByConversationOrderByCreatedAtAsc(conv);
    }

    @Transactional
    public void delete(String username, UUID conversationId) {
        Conversation conv = requireOwnedConversation(username, conversationId);
        conversationRepository.delete(conv);
    }

    @Transactional
    public ChatMessage requireOwnedMessage(String username, UUID conversationId, UUID messageId) {
        Conversation conv = requireOwnedConversation(username, conversationId);
        ChatMessage msg = chatMessageRepository.findById(messageId)
                .orElseThrow(() -> new AccessDeniedException("Message not found"));
        if (!msg.getConversation().getId().equals(conv.getId())) {
            throw new AccessDeniedException("Message does not belong to this conversation");
        }
        return msg;
    }

    /** Removes the message and all messages after it. */
    @Transactional
    public void truncateFrom(Conversation conv, ChatMessage fromMessage) {
        chatMessageRepository.deleteFromTimestamp(conv, fromMessage.getCreatedAt());
        conv.setUpdatedAt(Instant.now());
        conversationRepository.save(conv);
    }

    /** Removes the most recent assistant reply, if any. */
    @Transactional
    public void removeLastAssistantMessage(Conversation conv) {
        chatMessageRepository.deleteLastByRole(conv, "assistant");
        conv.setUpdatedAt(Instant.now());
        conversationRepository.save(conv);
    }

    /* --------------- helpers --------------- */

    private User requireUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));
    }

    private Conversation requireOwnedConversation(String username, UUID conversationId) {
        User user = requireUser(username);
        return conversationRepository.findByIdAndUser(conversationId, user)
                .orElseThrow(() -> new AccessDeniedException("Conversation not found or not yours"));
    }

    private String makeTitle(String firstMessage) {
        if (firstMessage == null || firstMessage.isBlank()) return "New chat";
        String trimmed = firstMessage.strip().replaceAll("\\s+", " ");
        return trimmed.length() > 80 ? trimmed.substring(0, 77) + "..." : trimmed;
    }
}