package com.hr.presence.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.hr.presence.domain.ModeCalculRegime;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Contrats JSON snake_case des régimes de travail, affectations historisées et Portail Web RO (SPEC § 4.3).
 */
public final class RegimeTravailDtos {

	private RegimeTravailDtos() {
	}

	public record RegimeTravailRequest(
			@JsonProperty("code")
			@Pattern(regexp = "^[A-Za-z0-9_-]{2,40}$", message = "Le code doit contenir entre 2 et 40 caractères alphanumériques, _ ou -")
			String code,

			@JsonProperty("libelle")
			@NotBlank(message = "Le libellé est obligatoire")
			@Size(min = 2, max = 120, message = "Le libellé doit contenir entre 2 et 120 caractères")
			String libelle,

			@JsonProperty("description")
			@Size(max = 500, message = "La description ne peut pas dépasser 500 caractères")
			String description,

			@JsonProperty("mode_calcul")
			@NotNull(message = "Le mode de calcul est obligatoire")
			ModeCalculRegime modeCalcul,

			@JsonProperty("heures_hebdomadaires")
			@DecimalMin(value = "1.00", message = "Les heures hebdomadaires doivent être >= 1")
			@DecimalMax(value = "84.00", message = "Les heures hebdomadaires doivent être <= 84")
			BigDecimal heuresHebdomadaires,

			@JsonProperty("forfait_jours_mensuel")
			@Min(value = 1, message = "Le forfait jours doit être >= 1")
			@Max(value = 31, message = "Le forfait jours doit être <= 31")
			Integer forfaitJoursMensuel,

			@JsonProperty("heures_jour_reference")
			@DecimalMin(value = "1.00", message = "Les heures/jour de référence doivent être >= 1")
			@DecimalMax(value = "24.00", message = "Les heures/jour de référence doivent être <= 24")
			BigDecimal heuresJourReference,

			@JsonProperty("plafond_mensuel_heures")
			@DecimalMin(value = "1.00", message = "Le plafond mensuel doit être >= 1")
			@DecimalMax(value = "350.00", message = "Le plafond mensuel doit être <= 350")
			BigDecimal plafondMensuelHeures,

			@JsonProperty("seuil_jour_travaille_heures")
			@DecimalMin(value = "0.00", message = "Le seuil jour travaillé doit être >= 0")
			@DecimalMax(value = "24.00", message = "Le seuil jour travaillé doit être <= 24")
			BigDecimal seuilJourTravailleHeures,

			@JsonProperty("jours_ouvres")
			@NotEmpty(message = "Sélectionnez au moins un jour ouvré")
			List<String> joursOuvres,

			@JsonProperty("genere_heures_sup")
			Boolean genereHeuresSup,

			@JsonProperty("version")
			Long version
	) {
	}

	public record RegimeTravailResponse(
			@JsonProperty("id") UUID id,
			@JsonProperty("code") String code,
			@JsonProperty("libelle") String libelle,
			@JsonProperty("description") String description,
			@JsonProperty("mode_calcul") ModeCalculRegime modeCalcul,
			@JsonProperty("heures_hebdomadaires") BigDecimal heuresHebdomadaires,
			@JsonProperty("forfait_jours_mensuel") Integer forfaitJoursMensuel,
			@JsonProperty("heures_jour_reference") BigDecimal heuresJourReference,
			@JsonProperty("plafond_mensuel_heures") BigDecimal plafondMensuelHeures,
			@JsonProperty("seuil_jour_travaille_heures") BigDecimal seuilJourTravailleHeures,
			@JsonProperty("jours_ouvres") List<String> joursOuvres,
			@JsonProperty("genere_heures_sup") boolean genereHeuresSup,
			@JsonProperty("est_defaut") boolean estDefaut,
			@JsonProperty("actif") boolean actif,
			@JsonProperty("nb_affectations") long nbAffectations,
			@JsonProperty("version") long version,
			@JsonProperty("cree_le") Instant creeLe,
			@JsonProperty("modifie_le") Instant modifieLe
	) {
	}

	public record RegimeResume(
			@JsonProperty("id") UUID id,
			@JsonProperty("code") String code,
			@JsonProperty("libelle") String libelle,
			@JsonProperty("mode_calcul") ModeCalculRegime modeCalcul,
			@JsonProperty("heures_hebdomadaires") BigDecimal heuresHebdomadaires,
			@JsonProperty("forfait_jours_mensuel") Integer forfaitJoursMensuel,
			@JsonProperty("heures_jour_reference") BigDecimal heuresJourReference,
			@JsonProperty("plafond_mensuel_heures") BigDecimal plafondMensuelHeures,
			@JsonProperty("jours_ouvres") List<String> joursOuvres,
			@JsonProperty("genere_heures_sup") boolean genereHeuresSup,
			@JsonProperty("est_defaut") boolean estDefaut
	) {
	}

	public record AffecterRegimeRequest(
			@JsonProperty("regime_id")
			@NotNull(message = "Le régime est obligatoire")
			UUID regimeId,

			@JsonProperty("date_debut")
			@NotNull(message = "La date de début est obligatoire")
			LocalDate dateDebut,

			@JsonProperty("date_fin")
			LocalDate dateFin,

			@JsonProperty("retour_regime_precedent")
			Boolean retourRegimePrecedent,

			@JsonProperty("motif")
			@Size(max = 300, message = "Le motif ne peut pas dépasser 300 caractères")
			String motif
	) {
	}

	public record AffectationRegimeResponse(
			@JsonProperty("id") UUID id,
			@JsonProperty("collaborateur_id") UUID collaborateurId,
			@JsonProperty("regime_id") UUID regimeId,
			@JsonProperty("regime_code") String regimeCode,
			@JsonProperty("regime_libelle") String regimeLibelle,
			@JsonProperty("mode_calcul") ModeCalculRegime modeCalcul,
			@JsonProperty("heures_hebdomadaires") BigDecimal heuresHebdomadaires,
			@JsonProperty("forfait_jours_mensuel") Integer forfaitJoursMensuel,
			@JsonProperty("date_debut") LocalDate dateDebut,
			@JsonProperty("date_fin") LocalDate dateFin,
			@JsonProperty("motif") String motif,
			@JsonProperty("cree_le") Instant creeLe,
			@JsonProperty("cree_par_nom") String creeParNom,
			@JsonProperty("cree_par_role") String creeParRole,
			@JsonProperty("modifiable_par_appelant") boolean modifiableParAppelant
	) {
	}

	public record HistoriqueRegimeCollaborateurResponse(
			@JsonProperty("collaborateur_id") UUID collaborateurId,
			@JsonProperty("collaborateur_nom") String collaborateurNom,
			@JsonProperty("collaborateur_matricule") String collaborateurMatricule,
			@JsonProperty("regime_actuel") RegimeResume regimeActuel,
			@JsonProperty("est_regime_defaut") boolean estRegimeDefaut,
			@JsonProperty("affectations") List<AffectationRegimeResponse> affectations
	) {
	}

	public record EquipeCollaborateurDto(
			@JsonProperty("collaborateur_id") UUID collaborateurId,
			@JsonProperty("compte_id") UUID compteId,
			@JsonProperty("matricule") String matricule,
			@JsonProperty("nom") String nom,
			@JsonProperty("prenom") String prenom,
			@JsonProperty("qualification") String qualification,
			@JsonProperty("affectation") String affectation,
			@JsonProperty("direction_libelle") String directionLibelle,
			@JsonProperty("departement_libelle") String departementLibelle,
			@JsonProperty("service_libelle") String serviceLibelle,
			@JsonProperty("regime_actuel") RegimeResume regimeActuel,
			@JsonProperty("est_regime_defaut") boolean estRegimeDefaut,
			@JsonProperty("prochaine_affectation") AffectationRegimeResponse prochaineAffectation
	) {
	}
}
