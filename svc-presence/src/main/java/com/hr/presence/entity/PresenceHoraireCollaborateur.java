package com.hr.presence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/**
 * Horaire spécifique d'un collaborateur pour un jour de la semaine (D-P41 — ex. gardien de nuit 22:00–06:00).
 * Prioritaire sur {@link PresenceHoraireSite} lorsque la période [dateDebut, dateFin] couvre la journée évaluée.
 * fin ≤ début = horaire de nuit (fin le lendemain, journée rattachée au jour du début).
 */
@Entity
@Table(name = "presence_horaire_collaborateur", indexes = {
		@Index(name = "idx_presence_horaire_collab_actif", columnList = "collaborateur_id,actif"),
		@Index(name = "idx_presence_horaire_collab_dates", columnList = "collaborateur_id,date_debut,date_fin")
})
public class PresenceHoraireCollaborateur {

	@Id
	@Column(nullable = false, updatable = false)
	private UUID id;

	@Column(name = "collaborateur_id", nullable = false)
	private UUID collaborateurId;

	/** 1 = lundi … 7 = dimanche (ISO). */
	@Column(name = "jour_semaine", nullable = false)
	private int jourSemaine;

	@Column(name = "heure_debut", nullable = false)
	private LocalTime heureDebut;

	@Column(name = "heure_fin", nullable = false)
	private LocalTime heureFin;

	@Column(name = "tolerance_avant_minutes", nullable = false)
	private int toleranceAvantMinutes = PresenceSite.TOLERANCE_DEFAUT_MINUTES;

	@Column(name = "tolerance_apres_minutes", nullable = false)
	private int toleranceApresMinutes = PresenceSite.TOLERANCE_DEFAUT_MINUTES;

	@Column(name = "date_debut", nullable = false)
	private LocalDate dateDebut;

	@Column(name = "date_fin")
	private LocalDate dateFin;

	@Column(nullable = false)
	private boolean actif = true;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Column(name = "updated_by", length = 120)
	private String updatedBy;

	@PrePersist
	void onCreate() {
		if (id == null) {
			id = UUID.randomUUID();
		}
		Instant now = Instant.now();
		if (createdAt == null) {
			createdAt = now;
		}
		if (updatedAt == null) {
			updatedAt = now;
		}
	}

	@PreUpdate
	void onUpdate() {
		updatedAt = Instant.now();
	}

	public boolean estDeNuit() {
		return !heureFin.isAfter(heureDebut);
	}

	public boolean couvreDate(LocalDate date) {
		return actif && !date.isBefore(dateDebut) && (dateFin == null || !date.isAfter(dateFin));
	}

	public UUID getId() { return id; }
	public void setId(UUID id) { this.id = id; }

	public UUID getCollaborateurId() { return collaborateurId; }
	public void setCollaborateurId(UUID collaborateurId) { this.collaborateurId = collaborateurId; }

	public int getJourSemaine() { return jourSemaine; }
	public void setJourSemaine(int jourSemaine) { this.jourSemaine = jourSemaine; }

	public LocalTime getHeureDebut() { return heureDebut; }
	public void setHeureDebut(LocalTime heureDebut) { this.heureDebut = heureDebut; }

	public LocalTime getHeureFin() { return heureFin; }
	public void setHeureFin(LocalTime heureFin) { this.heureFin = heureFin; }

	public int getToleranceAvantMinutes() { return toleranceAvantMinutes; }
	public void setToleranceAvantMinutes(int toleranceAvantMinutes) { this.toleranceAvantMinutes = toleranceAvantMinutes; }

	public int getToleranceApresMinutes() { return toleranceApresMinutes; }
	public void setToleranceApresMinutes(int toleranceApresMinutes) { this.toleranceApresMinutes = toleranceApresMinutes; }

	public LocalDate getDateDebut() { return dateDebut; }
	public void setDateDebut(LocalDate dateDebut) { this.dateDebut = dateDebut; }

	public LocalDate getDateFin() { return dateFin; }
	public void setDateFin(LocalDate dateFin) { this.dateFin = dateFin; }

	public boolean isActif() { return actif; }
	public void setActif(boolean actif) { this.actif = actif; }

	public Instant getCreatedAt() { return createdAt; }
	public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

	public Instant getUpdatedAt() { return updatedAt; }
	public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

	public String getUpdatedBy() { return updatedBy; }
	public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
}
