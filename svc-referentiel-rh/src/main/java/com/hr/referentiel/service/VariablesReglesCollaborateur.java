package com.hr.referentiel.service;

import com.hr.referentiel.domain.TypeNoeudOrganisation;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.entity.UniteOrganisation;
import com.hr.referentiel.repository.UniteOrganisationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Construit les variables collaborateur/organisation communes aux moteurs de règles
 * {@code REGLES_DOCUMENTS} et {@code REGLES_CONGES} (D-P44).
 */
final class VariablesReglesCollaborateur {

	private static final Logger log = LoggerFactory.getLogger(VariablesReglesCollaborateur.class);

	private VariablesReglesCollaborateur() {
	}

	static Map<String, Object> variablesDemandeur(
			Collaborateur demandeur,
			UniteOrganisationRepository uniteRepository,
			Clock clock) {
		Map<String, Object> vars = new LinkedHashMap<>();
		if (demandeur == null) {
			vars.put("direction", null);
			vars.put("departement", null);
			vars.put("service", null);
			vars.put("demandeur_profil_acces", null);
			vars.put("demandeur_type_noeud", null);
			vars.put("demandeur_anciennete_mois", null);
			vars.put("demandeur_est_manager", false);
			return vars;
		}
		UniteOrganisation unite = demandeur.getUnite();
		String direction = libelleDuType(unite, TypeNoeudOrganisation.DIRECTION);
		String departement = libelleDuType(unite, TypeNoeudOrganisation.DEPARTEMENT);
		if (departement == null && demandeur.getDepartementLibelle() != null
				&& !demandeur.getDepartementLibelle().isBlank()) {
			departement = demandeur.getDepartementLibelle();
		}
		String service = libelleDuType(unite, TypeNoeudOrganisation.SERVICE);
		LocalDate aujourdhui = LocalDate.now((clock != null ? clock : Clock.systemUTC()).withZone(FormatJours.TUNIS));
		Long ancienneteMois = null;
		if (demandeur.getDateRecrutement() != null) {
			long mois = ChronoUnit.MONTHS.between(demandeur.getDateRecrutement(), aujourdhui);
			ancienneteMois = Math.max(0L, mois);
		}
		boolean estManager = false;
		if (uniteRepository != null && demandeur.getId() != null) {
			try {
				estManager = uniteRepository.findByManagerId(demandeur.getId()).stream()
						.anyMatch(UniteOrganisation::isActif);
			} catch (RuntimeException ex) {
				log.debug("Lecture statut manager impossible pour collab={} : {}",
						demandeur.getId(), ex.getMessage());
			}
		}

		String typeNoeudCanonique = unite != null && unite.getTypeNoeud() != null
				? TypeNoeudOrganisation.depuisLibelle(unite.getTypeNoeud())
						.map(Enum::name)
						.orElse(unite.getTypeNoeud())
				: null;

		vars.put("direction", direction);
		vars.put("departement", departement);
		vars.put("service", service);
		vars.put("demandeur_profil_acces", demandeur.getProfilAcces());
		vars.put("demandeur_type_noeud", typeNoeudCanonique);
		vars.put("demandeur_anciennete_mois", ancienneteMois);
		vars.put("demandeur_est_manager", estManager);
		return vars;
	}

	/** Premier nœud du type voulu en remontant depuis l'unité du collaborateur (lui compris, anti-cycle). */
	private static String libelleDuType(UniteOrganisation unite, TypeNoeudOrganisation type) {
		Set<UUID> vus = new HashSet<>();
		for (UniteOrganisation u = unite; u != null && (u.getId() == null || vus.add(u.getId())); u = u.getParent()) {
			if (TypeNoeudOrganisation.depuisLibelle(u.getTypeNoeud()).orElse(null) == type) {
				return u.getLibelle();
			}
		}
		return null;
	}
}
