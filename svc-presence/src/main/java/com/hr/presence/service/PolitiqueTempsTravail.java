package com.hr.presence.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Politique dynamique de calcul et d'export « Temps de travail » résolue par le moteur de règles
 * {@code TEMPS_TRAVAIL} de {@code svc-workflow} (D-P43 / D-P44).
 */
public record PolitiqueTempsTravail(
		boolean comptabiliserJourFerie,
		boolean exporterJourFerieExcel,
		String valeurCelluleJfExclu,
		Boolean genererHeuresSup,
		BigDecimal seuilJourTravailleHeures,
		boolean inclureDansExportExcel,
		String observationExcel,
		boolean inclureJfDansJoursTravailles,
		boolean inclureCongeDansJoursTravailles,
		BigDecimal plafondMensuelHeures,
		String modeArrondiHeuresJour) {

	private static final Set<String> VALEURS_CELLULE_AUTORISEES = Set.of("VIDE", "ZERO", "RH", "A");
	private static final Set<String> MODES_ARRONDI_AUTORISES = Set.of(
			"AUCUN", "QUART_HEURE_INF", "QUART_HEURE_PROCHE", "DEMI_HEURE_INF");
	private static final int LONGUEUR_MAX_OBSERVATION = 120;
	private static final BigDecimal PLAFOND_MIN = BigDecimal.ONE;
	private static final BigDecimal PLAFOND_MAX = new BigDecimal("350");
	private static final BigDecimal DEUX = BigDecimal.valueOf(2);
	private static final BigDecimal QUATRE = BigDecimal.valueOf(4);

	public static final PolitiqueTempsTravail STANDARD =
			new PolitiqueTempsTravail(true, true, "VIDE", null, null, true, null,
					false, false, null, "AUCUN");

	/** Constructeur rétro-compatible à 7 paramètres (valeurs par défaut D-P44 pour les 4 nouveaux champs). */
	public PolitiqueTempsTravail(
			boolean comptabiliserJourFerie,
			boolean exporterJourFerieExcel,
			String valeurCelluleJfExclu,
			Boolean genererHeuresSup,
			BigDecimal seuilJourTravailleHeures,
			boolean inclureDansExportExcel,
			String observationExcel) {
		this(comptabiliserJourFerie, exporterJourFerieExcel, valeurCelluleJfExclu,
				genererHeuresSup, seuilJourTravailleHeures, inclureDansExportExcel, observationExcel,
				false, false, null, "AUCUN");
	}

	public PolitiqueTempsTravail {
		valeurCelluleJfExclu = normaliserValeurCellule(valeurCelluleJfExclu);
		observationExcel = normaliserObservation(observationExcel);
		plafondMensuelHeures = normaliserPlafond(plafondMensuelHeures);
		modeArrondiHeuresJour = normaliserModeArrondi(modeArrondiHeuresJour);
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
		boolean inclureJf = lireBoolean(actions.get("inclure_jf_dans_jours_travailles"), false);
		boolean inclureConge = lireBoolean(actions.get("inclure_conge_dans_jours_travailles"), false);
		BigDecimal plafondMensuel = normaliserPlafond(lireBigDecimal(actions.get("plafond_mensuel_heures")));
		String modeArrondi = normaliserModeArrondi(lireString(actions.get("mode_arrondi_heures_jour")));
		return new PolitiqueTempsTravail(
				comptabiliserJf,
				exporterJfExcel,
				valeurCellule,
				genereHs,
				seuilJour,
				inclureExport,
				observation,
				inclureJf,
				inclureConge,
				plafondMensuel,
				modeArrondi);
	}

	/**
	 * Arrondit les heures journalières selon {@code mode} (D-P44).
	 */
	public static BigDecimal arrondirHeures(BigDecimal heures, String mode) {
		if (heures == null || heures.signum() <= 0 || mode == null) {
			return heures;
		}
		return switch (normaliserModeArrondi(mode)) {
			case "QUART_HEURE_INF" -> heures.multiply(QUATRE)
					.setScale(0, RoundingMode.FLOOR)
					.divide(QUATRE, 4, RoundingMode.HALF_UP);
			case "QUART_HEURE_PROCHE" -> heures.multiply(QUATRE)
					.setScale(0, RoundingMode.HALF_UP)
					.divide(QUATRE, 4, RoundingMode.HALF_UP);
			case "DEMI_HEURE_INF" -> heures.multiply(DEUX)
					.setScale(0, RoundingMode.FLOOR)
					.divide(DEUX, 4, RoundingMode.HALF_UP);
			default -> heures;
		};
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

	private static String normaliserModeArrondi(String brut) {
		if (brut == null || brut.isBlank()) {
			return "AUCUN";
		}
		String upper = brut.trim().toUpperCase(Locale.ROOT);
		return MODES_ARRONDI_AUTORISES.contains(upper) ? upper : "AUCUN";
	}

	private static BigDecimal normaliserPlafond(BigDecimal brut) {
		if (brut == null) {
			return null;
		}
		if (brut.compareTo(PLAFOND_MIN) < 0 || brut.compareTo(PLAFOND_MAX) > 0) {
			return null;
		}
		return brut;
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
