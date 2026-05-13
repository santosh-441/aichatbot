package com.chatbot.AI.ChatBot.repository;

import com.chatbot.AI.ChatBot.models.ChatMessage;
import com.chatbot.AI.ChatBot.models.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public interface ChatMessageRepository extends JpaRepository<ChatMessage, UUID> {
    List<ChatMessage> findByConversationOrderByCreatedAtAsc(Conversation conversation);
    /** Deletes all messages in a conversation created at or after the given timestamp. */
    @Modifying
    @Transactional
    @Query("DELETE FROM ChatMessage m WHERE m.conversation = :conv AND m.createdAt >= :from")
    int deleteFromTimestamp(Conversation conv, Instant from);

    /** Deletes the most recent message of the given role in a conversation. */
    @Modifying
    @Transactional
    @Query("""
        DELETE FROM ChatMessage m
        WHERE m.id = (
            SELECT m2.id FROM ChatMessage m2
            WHERE m2.conversation = :conv AND m2.role = :role
            ORDER BY m2.createdAt DESC
            LIMIT 1
        )
        """)
    int deleteLastByRole(Conversation conv, String role);
}
