package com.hr.engagement.chatbot;

import com.hr.commun.societe.SocieteGardeEcriture;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

@Entity
@EntityListeners(SocieteGardeEcriture.class)
@Table(name = "eng_chatbot_message")
@Getter
@Setter
@NoArgsConstructor
public class ChatbotMessage {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@TenantId
	@Column(name = "societe_id", nullable = false, updatable = false)
	private UUID societeId;

	@Column(name = "conversation_id", nullable = false, updatable = false)
	private UUID conversationId;

	@Enumerated(EnumType.STRING)
	@Column(name = "role", nullable = false, length = 20)
	private RoleMessageChatbot role;

	@Column(name = "contenu", nullable = false, columnDefinition = "TEXT")
	private String contenu;

	@Column(name = "intention", length = 80)
	private String intention;

	@Column(name = "actions_json", columnDefinition = "TEXT")
	private String actionsJson;

	@Enumerated(EnumType.STRING)
	@Column(name = "feedback", length = 16)
	private FeedbackChatbot feedback;

	@Column(name = "cree_le", nullable = false, updatable = false)
	private Instant creeLe = Instant.now();
}
