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
@Table(name = "eng_chatbot_conversation")
@Getter
@Setter
@NoArgsConstructor
public class ChatbotConversation {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@TenantId
	@Column(name = "societe_id", nullable = false, updatable = false)
	private UUID societeId;

	@Column(name = "compte_id", nullable = false, updatable = false)
	private UUID compteId;

	@Column(name = "titre", nullable = false, length = 200)
	private String titre;

	@Enumerated(EnumType.STRING)
	@Column(name = "canal", nullable = false, length = 16)
	private CanalChatbot canal = CanalChatbot.WEB;

	@Column(name = "cree_le", nullable = false, updatable = false)
	private Instant creeLe = Instant.now();

	@Column(name = "modifiee_le", nullable = false)
	private Instant modifieeLe = Instant.now();
}
