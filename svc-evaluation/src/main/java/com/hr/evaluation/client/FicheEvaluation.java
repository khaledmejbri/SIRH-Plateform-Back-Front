package com.hr.evaluation.client;

import java.util.UUID;

/** Fiche d'un collaborateur lue au référentiel pour le snapshot d'une alerte d'écart (ADR M07 § 7, D-P45). */
public record FicheEvaluation(
		UUID identifiant,
		UUID compteUtilisateurId,
		String matricule,
		String nomComplet,
		UUID uniteIdentifiant,
		String uniteLibelle,
		String statut,
		String familleMetier,
		String niveauSeniorite,
		String direction,
		String departement,
		String service,
		String profilAcces,
		String typeNoeud,
		Integer ancienneteMois,
		Boolean estManager) {

	/** Constructeur historique à 7 paramètres (sans attributs BRMS {@code REGLES_EVALUATIONS}). */
	public FicheEvaluation(
			UUID identifiant,
			UUID compteUtilisateurId,
			String matricule,
			String nomComplet,
			UUID uniteIdentifiant,
			String uniteLibelle,
			String statut) {
		this(identifiant, compteUtilisateurId, matricule, nomComplet, uniteIdentifiant, uniteLibelle, statut,
				null, null, null, null, null, null, null, null, null);
	}
}
