package com.hr.referentiel.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Fiche d'un collaborateur pour le snapshot d'une alerte d'écart M07 (appel interne de svc-evaluation) :
 * compte, matricule, nom, unité de rattachement et attributs organisationnels BRMS (D-P45 / B5).
 */
public record FicheEvaluationResponse(
		@JsonProperty("identifiant") UUID identifiant,
		@JsonProperty("compte_utilisateur_id") UUID compteUtilisateurId,
		@JsonProperty("matricule") String matricule,
		@JsonProperty("nom_complet") String nomComplet,
		@JsonProperty("unite_identifiant") UUID uniteIdentifiant,
		@JsonProperty("unite_libelle") String uniteLibelle,
		@JsonProperty("statut") String statut,
		@JsonProperty("famille_metier") String familleMetier,
		@JsonProperty("niveau_seniorite") String niveauSeniorite,
		@JsonProperty("direction") String direction,
		@JsonProperty("departement") String departement,
		@JsonProperty("service") String service,
		@JsonProperty("profil_acces") String profilAcces,
		@JsonProperty("type_noeud") String typeNoeud,
		@JsonProperty("anciennete_mois") Integer ancienneteMois,
		@JsonProperty("est_manager") Boolean estManager
) {
	/** Constructeur historique conservé pour rétrocompatibilité des tests existants. */
	public FicheEvaluationResponse(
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
