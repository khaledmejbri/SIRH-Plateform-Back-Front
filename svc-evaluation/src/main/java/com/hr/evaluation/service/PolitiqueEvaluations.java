package com.hr.evaluation.service;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Politique dynamique des évaluations résolue par le moteur de règles {@code REGLES_EVALUATIONS}
 * de {@code svc-workflow} (D-P45).
 */
public record PolitiqueEvaluations(
		boolean eligibleCampagne,
		int ancienneteMinMois,
		Integer seuilAlerteOrange,
		Integer seuilAlerteRouge,
		boolean alerteUrgenteActivee) {

	public static final int ANCIENNETE_MIN = 0;
	public static final int ANCIENNETE_MAX = 60;
	public static final int SEUIL_MIN = 1;
	public static final int SEUIL_MAX = 4;

	public static final PolitiqueEvaluations STANDARD =
			new PolitiqueEvaluations(true, 0, null, null, true);

	public PolitiqueEvaluations {
		ancienneteMinMois = Math.max(ANCIENNETE_MIN, Math.min(ANCIENNETE_MAX, ancienneteMinMois));
		seuilAlerteOrange = normaliserSeuil(seuilAlerteOrange);
		seuilAlerteRouge = normaliserSeuil(seuilAlerteRouge);
	}

	/** Construit une politique à partir de la map {@code actions} renvoyée par {@code svc-workflow}. */
	public static PolitiqueEvaluations depuisActions(Map<String, Object> actions) {
		if (actions == null || actions.isEmpty()) {
			return STANDARD;
		}
		boolean eligible = lireBoolean(actions.get("eligible_campagne"), true);
		Integer anciennete = lireEntier(actions.get("anciennete_min_mois"));
		int ancienneteBornee = anciennete != null ? Math.max(ANCIENNETE_MIN, Math.min(ANCIENNETE_MAX, anciennete)) : 0;
		Integer seuilOrange = normaliserSeuil(lireEntier(actions.get("seuil_alerte_orange")));
		Integer seuilRouge = normaliserSeuil(lireEntier(actions.get("seuil_alerte_rouge")));
		boolean urgenteActivee = lireBoolean(actions.get("alerte_urgente_activee"), true);
		return new PolitiqueEvaluations(eligible, ancienneteBornee, seuilOrange, seuilRouge, urgenteActivee);
	}

	private static Integer normaliserSeuil(Integer valeur) {
		if (valeur == null) {
			return null;
		}
		return (valeur >= SEUIL_MIN && valeur <= SEUIL_MAX) ? valeur : null;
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
				return Boolean.TRUE;
			}
			if ("false".equalsIgnoreCase(trimmed)) {
				return Boolean.FALSE;
			}
		}
		return defaut;
	}

	private static Integer lireEntier(Object valeur) {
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
}
