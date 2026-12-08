package com.hr.presence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Affectation historisée d'un régime de travail à un collaborateur (D-P30).
 * Aucune période ne se chevauche pour un même collaborateur.
 */
@Entity
@Table(
		name = "presence_collaborateur_regime",
		uniqueConstraints = @UniqueConstraint(
				name = "uk_presence_collab_regime_debut",
				columnNames = {"collaborateur_id", "date_debut"})
)
public class PresenceCollaborateurRegime {

	@Id
	@Column(nullable = false, updatable = false)
	private UUID id;

	@Column(name = "collaborateur_id", nullable = false)
	private UUID collaborateurId;

	@Column(name = "regime_id", nullable = false)
	private UUID regimeId;

	@Column(name = "date_debut", nullable = false)
	private LocalDate dateDebut;

	@Column(name = "date_fin")
	private LocalDate dateFin;

	@Column(length = 300)
	private String motif;

	@Column(name = "cree_le", nullable = false, updatable = false)
	private Instant creeLe;

	@Column(name = "cree_par_compte_id", nullable = false, length = 64, updatable = false)
	private String creeParCompteId;

	@Column(name = "cree_par_nom", length = 160, updatable = false)
	private String creeParNom;

	@Column(name = "cree_par_role", nullable = false, length = 30, updatable = false)
	private String creeParRole;

	@Column(name = "modifie_le", nullable = false)
	private Instant modifieLe;

	@Version
	@Column(nullable = false)
	private long version;

	@PrePersist
	void onCreate() {
		if (id == null) {
			id = UUID.randomUUID();
		}
		Instant now = Instant.now();
		if (creeLe == null) {
			creeLe = now;
		}
		if (modifieLe == null) {
			modifieLe = now;
		}
	}

	@PreUpdate
	void onUpdate() {
		modifieLe = Instant.now();
	}

	public UUID getId() { return id; }
	public void setId(UUID id) { this.id = id; }

	public UUID getCollaborateurId() { return collaborateurId; }
	public void setCollaborateurId(UUID collaborateurId) { this.collaborateurId = collaborateurId; }

	public UUID getRegimeId() { return regimeId; }
	public void setRegimeId(UUID regimeId) { this.regimeId = regimeId; }

	public LocalDate getDateDebut() { return dateDebut; }
	public void setDateDebut(LocalDate dateDebut) { this.dateDebut = dateDebut; }

	public LocalDate getDateFin() { return dateFin; }
	public void setDateFin(LocalDate dateFin) { this.dateFin = dateFin; }

	public String getMotif() { return motif; }
	public void setMotif(String motif) { this.motif = motif; }

	public Instant getCreeLe() { return creeLe; }
	public void setCreeLe(Instant creeLe) { this.creeLe = creeLe; }

	public String getCreeParCompteId() { return creeParCompteId; }
	public void setCreeParCompteId(String creeParCompteId) { this.creeParCompteId = creeParCompteId; }

	public String getCreeParNom() { return creeParNom; }
	public void setCreeParNom(String creeParNom) { this.creeParNom = creeParNom; }

	public String getCreeParRole() { return creeParRole; }
	public void setCreeParRole(String creeParRole) { this.creeParRole = creeParRole; }

	public Instant getModifieLe() { return modifieLe; }
	public void setModifieLe(Instant modifieLe) { this.modifieLe = modifieLe; }

	public long getVersion() { return version; }
	public void setVersion(long version) { this.version = version; }
}
