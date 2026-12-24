package com.hr.presence.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTOs des horaires spécifiques par collaborateur / gardien de nuit (D-P41). */
public final class HoraireCollaborateurDtos {

	private HoraireCollaborateurDtos() {
	}

	public record JourHoraireCollaborateurRequest(
			@JsonProperty("jour") @NotBlank String jour,
			@JsonProperty("debut") @NotBlank String debut,
			@JsonProperty("fin") @NotBlank String fin
	) {
	}

	public record GrilleHoraireCollaborateurRequest(
			@JsonProperty("collaborateur_id") @NotNull UUID collaborateurId,
			@JsonProperty("date_debut") @NotNull LocalDate dateDebut,
			@JsonProperty("date_fin") LocalDate dateFin,
			@JsonProperty("tolerance_avant_minutes") Integer toleranceAvantMinutes,
			@JsonProperty("tolerance_apres_minutes") Integer toleranceApresMinutes,
			@JsonProperty("jours") @NotEmpty @Valid List<JourHoraireCollaborateurRequest> jours
	) {
	}

	public record HoraireCollaborateurResponse(
			@JsonProperty("id") UUID id,
			@JsonProperty("collaborateur_id") UUID collaborateurId,
			@JsonProperty("jour") String jour,
			@JsonProperty("jour_semaine") int jourSemaine,
			@JsonProperty("debut") String debut,
			@JsonProperty("fin") String fin,
			@JsonProperty("nuit") boolean nuit,
			@JsonProperty("tolerance_avant_minutes") int toleranceAvantMinutes,
			@JsonProperty("tolerance_apres_minutes") int toleranceApresMinutes,
			@JsonProperty("date_debut") LocalDate dateDebut,
			@JsonProperty("date_fin") LocalDate dateFin,
			@JsonProperty("actif") boolean actif,
			@JsonProperty("created_at") Instant createdAt,
			@JsonProperty("updated_at") Instant updatedAt,
			@JsonProperty("updated_by") String updatedBy
	) {
	}

	public record GrilleHoraireCollaborateurResponse(
			@JsonProperty("collaborateur_id") UUID collaborateurId,
			@JsonProperty("date_debut") LocalDate dateDebut,
			@JsonProperty("date_fin") LocalDate dateFin,
			@JsonProperty("tolerance_avant_minutes") int toleranceAvantMinutes,
			@JsonProperty("tolerance_apres_minutes") int toleranceApresMinutes,
			@JsonProperty("actif") boolean actif,
			@JsonProperty("lignes") List<HoraireCollaborateurResponse> lignes
	) {
	}
}
