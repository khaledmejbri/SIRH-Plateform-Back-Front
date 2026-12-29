package com.hr.referentiel.service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Politique dynamique de contrôle et d'éligibilité des demandes de formation
 * résolue par le moteur de règles {@code REGLES_FORMATIONS} de {@code svc-workflow} (D-P45).
 */
public record PolitiqueFormations(
		int ancienneteMinMois,
		BigDecimal plafondCoutFormation,
		Integer maxFormationsParAn,
		int delaiCarencesJours,
		boolean justificationObligatoire) {

	private static final int ANCIENNETE_MIN = 0;
	private static final int ANCIENNETE_MAX = 120;
	private static final BigDecimal PLAFOND_COUT_MAX = new BigDecimal("1000000");
	private static final int MAX_FORMATIONS_MIN = 0;
	private static final int MAX_FORMATIONS_MAX = 50;
	private static final int CARENCE_MIN = 0;
	private static final int CARENCE_MAX = 365;

	public static final PolitiqueFormations STANDARD = new PolitiqueFormations(
			0,
			null,
			null,
			0,
			false);

	public PolitiqueFormations {
		ancienneteMinMois = Math.clamp(ancienneteMinMois, ANCIENNETE_MIN, ANCIENNETE_MAX);
		plafondCoutFormation = normaliserPlafondCout(plafondCoutFormation);
		maxFormationsParAn = normaliserMaxFormations(maxFormationsParAn);
		delaiCarencesJours = Math.clamp(delaiCarencesJours, CARENCE_MIN, CARENCE_MAX);
	}

	/** Construit une politique {@code REGLES_FORMATIONS} depuis la map {@code actions} renvoyée par {@code svc-workflow}. */
	public static PolitiqueFormations depuisActions(Map<String, Object> actions) {
		if (actions == null || actions.isEmpty()) {
			return STANDARD;
		}
		int ancienneteMin = lireInt(actions.get("anciennete_min_mois"), 0);
		BigDecimal plafondCout = lireBigDecimal(actions.get("plafond_cout_formation"));
		Integer maxFormations = lireIntOptionnel(actions.get("max_formations_par_an"));
		int carence = lireInt(actions.get("delai_carence_jours"), 0);
		boolean justificationObligatoire = lireBoolean(actions.get("justification_obligatoire"), false);
		return new PolitiqueFormations(
				ancienneteMin,
				plafondCout,
				maxFormations,
				carence,
				justificationObligatoire);
	}

	public static String cle(UUID demandeurId, String origine) {
		return (demandeurId != null ? demandeurId.toString() : "") + "|" + (origine != null ? origine : "");
	}

	private static BigDecimal normaliserPlafondCout(BigDecimal brut) {
		if (brut == null) {
			return null;
		}
		if (brut.signum() < 0) {
			return BigDecimal.ZERO;
		}
		if (brut.compareTo(PLAFOND_COUT_MAX) > 0) {
			return PLAFOND_COUT_MAX;
		}
		return brut;
	}

	private static Integer normaliserMaxFormations(Integer brut) {
		if (brut == null) {
			return null;
		}
		return Math.clamp(brut, MAX_FORMATIONS_MIN, MAX_FORMATIONS_MAX);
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

	private static BigDecimal lireBigDecimal(Object valeur) {
		if (valeur == null) {
			return null;
		}
		try {
			if (valeur instanceof BigDecimal b) {
				return b;
			}
			if (valeur instanceof Number n) {
				return new BigDecimal(n.toString());
			}
			if (valeur instanceof String s) {
				String trimmed = s.trim();
				return trimmed.isEmpty() ? null : new BigDecimal(trimmed);
			}
			return null;
		} catch (NumberFormatException ex) {
			return null;
		}
	}
}
