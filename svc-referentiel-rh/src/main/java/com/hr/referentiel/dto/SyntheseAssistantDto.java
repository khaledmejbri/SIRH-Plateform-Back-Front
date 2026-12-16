package com.hr.referentiel.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Synthèse lecture seule d'un collaborateur pour le chatbot guidé M11 (svc-engagement).
 */
public record SyntheseAssistantDto(
		UUID collaborateurId,
		String nomComplet,
		String matricule,
		String poste,
		String uniteNom,
		List<SoldeAssistantDto> soldes,
		List<DemandeRecenteAssistantDto> demandesRecentes,
		long nbDemandesEnAttente) {

	public record SoldeAssistantDto(
			String typeConge,
			String libelle,
			BigDecimal soldeActuel,
			int annee) {
	}

	public record DemandeRecenteAssistantDto(
			UUID id,
			String numero,
			String type,
			String statut,
			LocalDate dateDebut,
			LocalDate dateFin) {
	}
}
