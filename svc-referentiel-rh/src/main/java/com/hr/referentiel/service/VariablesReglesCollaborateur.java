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
 * {@code REGLES_DOCUMENTS}, {@code REGLES_CONGES} et {@code REGLES_FORMATIONS} (D-P44 / D-P45).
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
		Long ancienneteMois = calculerAncienneteMois(demandeur.getDateRecrutement(), aujourdhui);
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

		vars.put("direction", direction);
		vars.put("departement", departement);
		vars.put("service", service);
		vars.put("demandeur_profil_acces", demandeur.getProfilAcces());
		vars.put("demandeur_type_noeud", canoniserTypeNoeud(unite));
		vars.put("demandeur_anciennete_mois", ancienneteMois);
		vars.put("demandeur_est_manager", estManager);
		return vars;
	}

	static Long calculerAncienneteMois(LocalDate dateRecrutement, LocalDate aujourdhui) {
		if (dateRecrutement == null || aujourdhui == null) {
			return null;
		}
		long mois = ChronoUnit.MONTHS.between(dateRecrutement, aujourdhui);
		return Math.max(0L, mois);
	}

	static String canoniserTypeNoeud(UniteOrganisation unite) {
		if (unite == null || unite.getTypeNoeud() == null) {
			return null;
		}
		return TypeNoeudOrganisation.depuisLibelle(unite.getTypeNoeud())
				.map(Enum::name)
				.orElse(unite.getTypeNoeud());
	}

	/** Premier nœud du type voulu en remontant depuis l'unité du collaborateur (anti-cycle), avec index préchargé optionnel. */
	static String libelleDuType(
			UniteOrganisation unite,
			TypeNoeudOrganisation type,
			Map<UUID, UniteOrganisation> unitesParId) {
		Set<UUID> vus = new HashSet<>();
		UniteOrganisation u = unite;
		while (u != null && (u.getId() == null || vus.add(u.getId()))) {
			UniteOrganisation resolue = (unitesParId != null && u.getId() != null)
					? unitesParId.getOrDefault(u.getId(), u)
					: u;
			if (TypeNoeudOrganisation.depuisLibelle(resolue.getTypeNoeud()).orElse(null) == type) {
				return resolue.getLibelle();
			}
			u = resolue.getParent();
		}
		return null;
	}

	/** Premier nœud du type voulu en remontant depuis l'unité du collaborateur (lui compris, anti-cycle). */
	private static String libelleDuType(UniteOrganisation unite, TypeNoeudOrganisation type) {
		return libelleDuType(unite, type, null);
	}
}
