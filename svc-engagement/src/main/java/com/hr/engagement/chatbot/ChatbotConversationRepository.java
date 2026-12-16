package com.hr.engagement.chatbot;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ChatbotConversationRepository extends JpaRepository<ChatbotConversation, UUID> {

	Page<ChatbotConversation> findByCompteIdOrderByModifieeLeDesc(UUID compteId, Pageable pageable);
}
