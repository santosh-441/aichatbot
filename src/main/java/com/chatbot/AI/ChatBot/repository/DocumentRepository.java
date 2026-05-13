package com.chatbot.AI.ChatBot.repository;

import com.chatbot.AI.ChatBot.models.Document;
import com.chatbot.AI.ChatBot.models.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DocumentRepository extends JpaRepository<Document, UUID> {
    List<Document> findByUserOrderByCreatedAtDesc(User user);
    Optional<Document> findByIdAndUser(UUID id, User user);
}