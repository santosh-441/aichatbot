package com.chatbot.AI.ChatBot.repository;

import com.chatbot.AI.ChatBot.models.Conversation;
import com.chatbot.AI.ChatBot.models.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ConversationRepository extends JpaRepository<Conversation, UUID> {
    List<Conversation> findByUserOrderByUpdatedAtDesc(User user);
    Optional<Conversation> findByIdAndUser(UUID id, User user);
}
