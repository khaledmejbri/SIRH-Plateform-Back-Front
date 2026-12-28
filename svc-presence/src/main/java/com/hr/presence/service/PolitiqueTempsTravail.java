package com.hr.presence.service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Politique dynamique de calcul et d'export « Temps de travail » résolue par le moteur de règles
 * {@code TEMPS_TRAVAIL} de {@code svc-workflow} (D-P43).
 */
public record PolitiqueTempsTravail(
		boolean comptabiliserJourFerie,
		boolean exporterJourFerieExcel,
		String valeurCelluleJfExclu,
		Boolean genererHeuresSup,
		BigDecimal seuilJourTravailleHeures,
		boolean inclureDansExportExcel,
		String observationExcel) {

	private static final Set<String> VALEURS_CELLULE_AUTORISEES = Set.of("VIDE", "ZERO", "RH", "A");
	private static final int LONGUEUR_MAX_OBSERVATION = 120;

	public static final PolitiqueTempsTravail STANDARD =
			new PolitiqueTempsTravail(true, true, "VIDE", null, null, true, null);

	public PolitiqueTempsTravail {
		valeurCelluleJfExclu = normaliserValeurCellule(valeurCelluleJfExclu);
		observationExcel = normaliserObservation(observationExcel);
	}

	/** Construit une politique à partir de la map {@code actions} renvoyée par {@code svc-workflow}. */
	public static PolitiqueTempsTravail depuisActions(Map<String, Object> actions) {
		if (actions == null || actions.isEmpty()) {
			return STANDARD;
		}
		boolean comptabiliserJf = lireBoolean(actions.get("comptabiliser_jour_ferie"), true);
		boolean exporterJfExcel = lireBoolean(actions.get("exporter_jour_ferie_excel"), true);
		String valeurCellule = normaliserValeurCellule(lireString(actions.get("valeur_cellule_jf_exclu")));
		Boolean genereHs = lireBooleanOptionnel(actions.get("generer_heures_sup"));
		BigDecimal seuilJour = lireBigDecimal(actions.get("seuil_jour_travaille_heures"));
		boolean inclureExport = lireBoolean(actions.get("inclure_dans_export_excel"), true);
		String observation = normaliserObservation(lireString(actions.get("observation_excel")));
		return new PolitiqueTempsTravail(
				comptabiliserJf,
				exporterJfExcel,
				valeurCellule,
				genereHs,
				seuilJour,
				inclureExport,
				observation);
	}

	/** Clé stable de corrélation entre un collaborateur et un régime de travail. */
	public static String cle(UUID collaborateurId, String regimeCode) {
		return collaborateurId + "|" + (regimeCode != null ? regimeCode : "");
	}

	/** Texte à écrire dans la cellule Excel lorsqu'un jour férié est exclu du statut {@code JF}. */
	public String texteCelluleJfExclu() {
		return switch (valeurCelluleJfExclu) {
			case "ZERO" -> "0";
			case "RH" -> "RH";
			case "A" -> "A";
			default -> "";
		};
	}

	private static String normaliserValeurCellule(String brut) {
		if (brut == null || brut.isBlank()) {
			return "VIDE";
		}
		String upper = brut.trim().toUpperCase(Locale.ROOT);
		return VALEURS_CELLULE_AUTORISEES.contains(upper) ? upper : "VIDE";
	}

	private static String normaliserObservation(String brut) {
		if (brut == null) {
			return null;
		}
		String trimmed = brut.trim();
		if (trimmed.isEmpty()) {
			return null;
		}
		return trimmed.length() <= LONGUEUR_MAX_OBSERVATION
				? trimmed
				: trimmed.substring(0, LONGUEUR_MAX_OBSERVATION);
	}

	private static boolean lireBoolean(Object valeur, boolean defaut) {
		Boolean opt = lireBooleanOptionnel(valeur);
		return opt != null ? opt : defaut;
	}

	private static Boolean lireBooleanOptionnel(Object valeur) {
		if (valeur == null) {
			return null;
		}
		if (valeur instanceof Boolean b) {
			return b;
		}
		if (valeur instanceof String s) {
			String trimmed = s.trim();
			if ("true".equalsIgnoreCase(trimmed)) {
				return Boolean.TRUE;
			}
			if ("false".equalsIgnoreCase(trimmed)) {
				return Boolean.FALSE;
			}
		}
		return null;
	}

	private static BigDecimal lireBigDecimal(Object valeur) {
		if (valeur == null) {
			return null;
		}
		try {
			BigDecimal bd;
			if (valeur instanceof BigDecimal b) {
				bd = b;
			} else if (valeur instanceof Number n) {
				bd = new BigDecimal(n.toString());
			} else if (valeur instanceof String s) {
				String trimmed = s.trim();
				if (trimmed.isEmpty()) {
					return null;
				}
				bd = new BigDecimal(trimmed);
			} else {
				return null;
			}
			return bd.signum() < 0 ? null : bd;
		} catch (NumberFormatException ex) {
			return null;
		}
	}

	private static String lireString(Object valeur) {
		if (valeur == null) {
			return null;
		}
		return valeur instanceof String s ? s : String.valueOf(valeur);
	}
}
