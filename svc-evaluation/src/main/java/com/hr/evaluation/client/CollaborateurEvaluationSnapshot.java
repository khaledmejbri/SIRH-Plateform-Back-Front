package com.hr.evaluation.client;

import java.util.UUID;

/**
 * Snapshot collaborateur pour activation campagne (E4).
 */
public record CollaborateurEvaluationSnapshot(
		UUID identifiant,
		String statut,
		String familleMetierCode,
		String niveauSeniorite,
		UUID superieurIdentifiant,
		String profilAcces,
		UUID compteUtilisateurId,
		String nomComplet,
		String posteLibelle,
		UUID superieurCompteUtilisateurId,
		String superieurNomComplet,
		String familleMetierLibelle,
		String niveauSenioriteLibelle,
		String direction,
		String departement,
		String service,
		String typeNoeud,
		Integer ancienneteMois,
		Boolean estManager
) {

	/** Constructeur historique à 13 paramètres (sans attributs d'organisation / ancienneté BRMS). */
	public CollaborateurEvaluationSnapshot(UUID identifiant, String statut, String familleMetierCode,
			String niveauSeniorite, UUID superieurIdentifiant, String profilAcces, UUID compteUtilisateurId,
			String nomComplet, String posteLibelle, UUID superieurCompteUtilisateurId, String superieurNomComplet,
			String familleMetierLibelle, String niveauSenioriteLibelle) {
		this(identifiant, statut, familleMetierCode, niveauSeniorite, superieurIdentifiant, profilAcces,
				compteUtilisateurId, nomComplet, posteLibelle, superieurCompteUtilisateurId, superieurNomComplet,
				familleMetierLibelle, niveauSenioriteLibelle, null, null, null, null, null, null);
	}

	/** Constructeur sans libellés (référentiel ancien ou tests) : les libellés restent nuls. */
	public CollaborateurEvaluationSnapshot(UUID identifiant, String statut, String familleMetierCode,
			String niveauSeniorite, UUID superieurIdentifiant, String profilAcces, UUID compteUtilisateurId,
			String nomComplet, String posteLibelle, UUID superieurCompteUtilisateurId, String superieurNomComplet) {
		this(identifiant, statut, familleMetierCode, niveauSeniorite, superieurIdentifiant, profilAcces,
				compteUtilisateurId, nomComplet, posteLibelle, superieurCompteUtilisateurId, superieurNomComplet,
				null, null, null, null, null, null, null, null);
	}
}
