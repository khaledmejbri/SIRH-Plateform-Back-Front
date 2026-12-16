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

import java.util.UUID;

@Entity
@EntityListeners(SocieteGardeEcriture.class)
@Table(name = "eng_compteur_numero", uniqueConstraints = {
		@UniqueConstraint(name = "uq_eng_compteur_periode", columnNames = {"societe_id", "periode"})
})
@Getter
@Setter
@NoArgsConstructor
public class CompteurNumero {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@TenantId
	@Column(name = "societe_id", nullable = false, updatable = false)
	private UUID societeId;

	@Column(name = "periode", nullable = false, length = 6, updatable = false)
	private String periode;

	@Column(name = "dernier_numero", nullable = false)
	private int dernierNumero = 0;
}
