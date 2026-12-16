package com.hr.engagement.notes;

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
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

@Entity
@EntityListeners(SocieteGardeEcriture.class)
@Table(name = "eng_note_service", uniqueConstraints = {
		@UniqueConstraint(name = "uq_eng_note_numero", columnNames = {"societe_id", "numero"})
})
@Getter
@Setter
@NoArgsConstructor
public class NoteService {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@TenantId
	@Column(name = "societe_id", nullable = false, updatable = false)
	private UUID societeId;

	@Column(name = "numero", nullable = false, length = 20, updatable = false)
	private String numero;

	@Column(name = "titre", nullable = false, length = 200)
	private String titre;

	@Column(name = "contenu", nullable = false, columnDefinition = "TEXT")
	private String contenu;

	@Enumerated(EnumType.STRING)
	@Column(name = "categorie", nullable = false, length = 20)
	private CategorieNote categorie = CategorieNote.GENERALE;

	@Enumerated(EnumType.STRING)
	@Column(name = "statut", nullable = false, length = 20)
	private StatutNote statut = StatutNote.BROUILLON;

	@Column(name = "epinglee", nullable = false)
	private boolean epinglee = false;

	@Column(name = "accuse_lecture_requis", nullable = false)
	private boolean accuseLectureRequis = false;

	@Column(name = "image_objet_minio", length = 255)
	private String imageObjetMinio;

	@Column(name = "image_content_type", length = 64)
	private String imageContentType;

	@Column(name = "auteur_compte_id", nullable = false, updatable = false)
	private UUID auteurCompteId;

	@Column(name = "auteur_nom", nullable = false, length = 150)
	private String auteurNom;

	@Column(name = "auteur_role", nullable = false, length = 40)
	private String auteurRole;

	@Column(name = "nb_likes", nullable = false)
	private int nbLikes = 0;

	@Column(name = "nb_commentaires", nullable = false)
	private int nbCommentaires = 0;

	@Column(name = "nb_lectures", nullable = false)
	private int nbLectures = 0;

	@Column(name = "publiee_le")
	private Instant publieeLe;

	@Column(name = "cree_le", nullable = false, updatable = false)
	private Instant creeLe = Instant.now();

	@Column(name = "modifiee_le", nullable = false)
	private Instant modifieeLe = Instant.now();

	@Version
	private Long version;
}
