package com.hr.engagement.notes;

import com.hr.commun.societe.SocieteGardeEcriture;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

@Entity
@EntityListeners(SocieteGardeEcriture.class)
@Table(name = "eng_note_lecture", uniqueConstraints = {
		@UniqueConstraint(name = "uq_eng_note_lecture", columnNames = {"societe_id", "note_id", "compte_id"})
})
@Getter
@Setter
@NoArgsConstructor
public class NoteLecture {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@TenantId
	@Column(name = "societe_id", nullable = false, updatable = false)
	private UUID societeId;

	@Column(name = "note_id", nullable = false, updatable = false)
	private UUID noteId;

	@Column(name = "compte_id", nullable = false, updatable = false)
	private UUID compteId;

	@Column(name = "nom_complet", nullable = false, length = 150)
	private String nomComplet;

	@Column(name = "lu_le", nullable = false, updatable = false)
	private Instant luLe = Instant.now();
}
