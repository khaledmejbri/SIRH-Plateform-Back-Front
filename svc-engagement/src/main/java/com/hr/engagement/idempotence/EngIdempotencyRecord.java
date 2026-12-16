package com.hr.engagement.idempotence;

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
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

@Entity
@EntityListeners(SocieteGardeEcriture.class)
@Table(name = "eng_idempotency_record", uniqueConstraints = {
		@UniqueConstraint(name = "uq_eng_idempotency_cle",
				columnNames = {"societe_id", "compte_id", "methode_chemin", "cle_idempotence"})
})
@Getter
@Setter
@NoArgsConstructor
public class EngIdempotencyRecord {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@TenantId
	@Column(name = "societe_id", nullable = false, updatable = false)
	private UUID societeId;

	@Column(name = "compte_id", nullable = false, updatable = false)
	private UUID compteId;

	@Column(name = "methode_chemin", nullable = false, length = 180, updatable = false)
	private String methodeChemin;

	@Column(name = "cle_idempotence", nullable = false, length = 64, updatable = false)
	private String cleIdempotence;

	@Column(name = "request_hash", nullable = false, length = 64)
	private String requestHash;

	@Enumerated(EnumType.STRING)
	@Column(name = "statut", nullable = false, length = 20)
	private StatutIdempotence statut = StatutIdempotence.EN_COURS;

	@Column(name = "http_status")
	private Integer httpStatus;

	@Column(name = "reponse_json", columnDefinition = "TEXT")
	private String reponseJson;

	@Column(name = "cree_le", nullable = false, updatable = false)
	private Instant creeLe = Instant.now();

	@Column(name = "expire_le", nullable = false)
	private Instant expireLe;
}
