package com.hr.referentiel.service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Politique dynamique de traitement des demandes de documents administratifs
 * résolue par le moteur de règles {@code REGLES_DOCUMENTS} de {@code svc-workflow} (D-P44).
 */
public record PolitiqueDocuments(
		String modeFileTraitement,
		String porteeFileFifo,
		boolean notifierDrhSiDerogation,
		boolean bloquerDoublonEnCours,
		int delaiCarencesJours,
		Integer slaHeures) {

	public static final String MODE_FIFO_AVEC_DEROGATION = "FIFO_AVEC_DEROGATION";
	public static final String MODE_FIFO_STRICT = "FIFO_STRICT";
	public static final String MODE_LIBRE = "LIBRE";

	public static final String PORTEE_GLOBALE = "GLOBALE";
	public static final String PORTEE_PAR_TYPE_DOCUMENT = "PAR_TYPE_DOCUMENT";

	private static final Set<String> MODES_AUTORISES = Set.of(
			MODE_FIFO_AVEC_DEROGATION, MODE_FIFO_STRICT, MODE_LIBRE);
	private static final Set<String> PORTEES_AUTORISEES = Set.of(
			PORTEE_GLOBALE, PORTEE_PAR_TYPE_DOCUMENT);

	private static final int CARENCE_MIN = 0;
	private static final int CARENCE_MAX = 365;
	private static final int SLA_MIN = 1;
	private static final int SLA_MAX = 720;

	public static final PolitiqueDocuments STANDARD = new PolitiqueDocuments(
			MODE_FIFO_AVEC_DEROGATION,
			PORTEE_GLOBALE,
			true,
			true,
			0,
			null);

	public PolitiqueDocuments {
		modeFileTraitement = normaliserMode(modeFileTraitement);
		porteeFileFifo = normaliserPortee(porteeFileFifo);
		delaiCarencesJours = Math.clamp(delaiCarencesJours, CARENCE_MIN, CARENCE_MAX);
		slaHeures = normaliserSla(slaHeures);
	}

	/** Construit une politique {@code REGLES_DOCUMENTS} depuis la map {@code actions} renvoyée par {@code svc-workflow}. */
	public static PolitiqueDocuments depuisActions(Map<String, Object> actions) {
		if (actions == null || actions.isEmpty()) {
			return STANDARD;
		}
		String mode = lireString(actions.get("mode_file_traitement"));
		String portee = lireString(actions.get("portee_file_fifo"));
		boolean notifierDrh = lireBoolean(actions.get("notifier_drh_si_derogation"), true);
		boolean bloquerDoublon = lireBoolean(actions.get("bloquer_doublon_en_cours"), true);
		int carence = lireInt(actions.get("delai_carence_jours"), 0);
		Integer sla = lireIntOptionnel(actions.get("sla_heures"));
		return new PolitiqueDocuments(mode, portee, notifierDrh, bloquerDoublon, carence, sla);
	}

	public static String cle(UUID demandeurId, String typeDocument) {
		return (demandeurId != null ? demandeurId.toString() : "") + "|" + (typeDocument != null ? typeDocument : "");
	}

	private static String normaliserMode(String brut) {
		if (brut == null || brut.isBlank()) {
			return MODE_FIFO_AVEC_DEROGATION;
		}
		String upper = brut.trim().toUpperCase(Locale.ROOT);
		return MODES_AUTORISES.contains(upper) ? upper : MODE_FIFO_AVEC_DEROGATION;
	}

	private static String normaliserPortee(String brut) {
		if (brut == null || brut.isBlank()) {
			return PORTEE_GLOBALE;
		}
		String upper = brut.trim().toUpperCase(Locale.ROOT);
		return PORTEES_AUTORISEES.contains(upper) ? upper : PORTEE_GLOBALE;
	}

	private static Integer normaliserSla(Integer brut) {
		if (brut == null || brut < SLA_MIN || brut > SLA_MAX) {
			return null;
		}
		return brut;
	}

	private static boolean lireBoolean(Object valeur, boolean defaut) {
		if (valeur == null) {
			return defaut;
		}
		if (valeur instanceof Boolean b) {
			return b;
		}
		if (valeur instanceof String s) {
			String trimmed = s.trim();
			if ("true".equalsIgnoreCase(trimmed)) {
				return true;
			}
			if ("false".equalsIgnoreCase(trimmed)) {
				return false;
			}
		}
		return defaut;
	}

	private static int lireInt(Object valeur, int defaut) {
		Integer opt = lireIntOptionnel(valeur);
		return opt != null ? opt : defaut;
	}

	private static Integer lireIntOptionnel(Object valeur) {
		if (valeur == null) {
			return null;
		}
		if (valeur instanceof Number n) {
			return n.intValue();
		}
		if (valeur instanceof String s) {
			String trimmed = s.trim();
			if (trimmed.isEmpty()) {
				return null;
			}
			try {
				return Integer.parseInt(trimmed);
			} catch (NumberFormatException ex) {
				try {
					return new BigDecimal(trimmed).intValue();
				} catch (NumberFormatException ignored) {
					return null;
				}
			}
		}
		return null;
	}

	private static String lireString(Object valeur) {
		if (valeur == null) {
			return null;
		}
		return valeur instanceof String s ? s : String.valueOf(valeur);
	}
}
