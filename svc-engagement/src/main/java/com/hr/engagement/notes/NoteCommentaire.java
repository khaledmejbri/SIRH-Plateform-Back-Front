package com.hr.engagement.notes;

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
@Table(name = "eng_note_commentaire")
@Getter
@Setter
@NoArgsConstructor
public class NoteCommentaire {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@TenantId
	@Column(name = "societe_id", nullable = false, updatable = false)
	private UUID societeId;

	@Column(name = "note_id", nullable = false, updatable = false)
	private UUID noteId;

	@Column(name = "auteur_compte_id", nullable = false, updatable = false)
	private UUID auteurCompteId;

	@Column(name = "auteur_nom", nullable = false, length = 150)
	private String auteurNom;

	@Column(name = "auteur_role", nullable = false, length = 40)
	private String auteurRole;

	@Column(name = "contenu", nullable = false, columnDefinition = "TEXT")
	private String contenu;

	@Column(name = "cree_le", nullable = false, updatable = false)
	private Instant creeLe = Instant.now();
}
