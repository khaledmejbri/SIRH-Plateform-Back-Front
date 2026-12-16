package com.hr.engagement.chatbot;

import com.hr.commun.societe.SocieteGardeEcriture;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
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
@Table(name = "eng_chatbot_faq")
@Getter
@Setter
@NoArgsConstructor
public class ChatbotFaq {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@TenantId
	@Column(name = "societe_id", nullable = false, updatable = false)
	private UUID societeId;

	@Column(name = "question", nullable = false, length = 300)
	private String question;

	@Column(name = "mots_cles", nullable = false, length = 400)
	private String motsCles;

	@Column(name = "reponse", nullable = false, columnDefinition = "TEXT")
	private String reponse;

	@Column(name = "categorie", nullable = false, length = 60)
	private String categorie = "GENERALE";

	@Column(name = "roles_autorises", nullable = false, length = 200)
	private String rolesAutorises = "ALL";

	@Column(name = "lien_web", length = 200)
	private String lienWeb;

	@Column(name = "lien_mobile", length = 200)
	private String lienMobile;

	@Column(name = "actif", nullable = false)
	private boolean actif = true;

	@Column(name = "cree_le", nullable = false, updatable = false)
	private Instant creeLe = Instant.now();

	@Column(name = "modifiee_le", nullable = false)
	private Instant modifieeLe = Instant.now();
}
