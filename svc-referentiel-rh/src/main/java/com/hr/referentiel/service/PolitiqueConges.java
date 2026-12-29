package com.hr.referentiel.service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Politique dynamique de validation et de décompte des demandes de congés
 * résolue par le moteur de règles {@code REGLES_CONGES} de {@code svc-workflow} (D-P44).
 */
public record PolitiqueConges(
		int delaiPrevenanceJours,
		boolean autoriserDemandeRetroactive,
		int delaiMaxRetroactifJours,
		Boolean pieceJointeObligatoire,
		BigDecimal dureeMaxConsecutifsJours,
		Boolean autoriserSoldeNegatif,
		BigDecimal plafondSoldeNegatifJours) {

	private static final int PREVENANCE_MIN = 0;
	private static final int PREVENANCE_MAX = 180;
	private static final int RETROACTIF_MIN = 0;
	private static final int RETROACTIF_MAX = 90;
	private static final BigDecimal PLAFOND_NEGATIF_MAX = new BigDecimal("30");

	public static final PolitiqueConges STANDARD = new PolitiqueConges(
			0,
			true,
			RETROACTIF_MAX,
			null,
			null,
			null,
			BigDecimal.ZERO);

	public PolitiqueConges {
		delaiPrevenanceJours = Math.clamp(delaiPrevenanceJours, PREVENANCE_MIN, PREVENANCE_MAX);
		delaiMaxRetroactifJours = Math.clamp(delaiMaxRetroactifJours, RETROACTIF_MIN, RETROACTIF_MAX);
		dureeMaxConsecutifsJours = normaliserDureeMax(dureeMaxConsecutifsJours);
		plafondSoldeNegatifJours = normaliserPlafondNegatif(plafondSoldeNegatifJours);
	}

	/** Construit une politique {@code REGLES_CONGES} depuis la map {@code actions} renvoyée par {@code svc-workflow}. */
	public static PolitiqueConges depuisActions(Map<String, Object> actions) {
		if (actions == null || actions.isEmpty()) {
			return STANDARD;
		}
		int delaiPrevenance = lireInt(actions.get("delai_prevenance_jours"), 0);
		boolean autoriserRetroactif = lireBoolean(actions.get("autoriser_demande_retroactive"), true);
		int delaiMaxRetroactif = lireInt(actions.get("delai_max_retroactif_jours"), RETROACTIF_MAX);
		Boolean pjObligatoire = lireBooleanOptionnel(actions.get("piece_jointe_obligatoire"));
		BigDecimal dureeMax = lireBigDecimal(actions.get("duree_max_consecutifs_jours"));
		Boolean autoriserNegatif = lireBooleanOptionnel(actions.get("autoriser_solde_negatif"));
		BigDecimal plafondNegatif = lireBigDecimal(actions.get("plafond_solde_negatif_jours"));
		return new PolitiqueConges(
				delaiPrevenance,
				autoriserRetroactif,
				delaiMaxRetroactif,
				pjObligatoire,
				dureeMax,
				autoriserNegatif,
				plafondNegatif != null ? plafondNegatif : BigDecimal.ZERO);
	}

	/**
	 * Calcule le plancher de solde figé à la soumission (Q3).
	 * Retourne {@code null} si la politique hérite du paramètre société.
	 */
	public BigDecimal soldeMinFige() {
		if (autoriserSoldeNegatif == null) {
			return null;
		}
		return Boolean.TRUE.equals(autoriserSoldeNegatif)
				? plafondSoldeNegatifJours.negate()
				: BigDecimal.ZERO;
	}

	public static String cle(UUID demandeurId, String typeConge) {
		return (demandeurId != null ? demandeurId.toString() : "") + "|" + (typeConge != null ? typeConge : "");
	}

	private static BigDecimal normaliserDureeMax(BigDecimal brut) {
		if (brut == null || brut.signum() <= 0) {
			return null;
		}
		return brut;
	}

	private static BigDecimal normaliserPlafondNegatif(BigDecimal brut) {
		if (brut == null || brut.signum() < 0) {
			return BigDecimal.ZERO;
		}
		if (brut.compareTo(PLAFOND_NEGATIF_MAX) > 0) {
			return PLAFOND_NEGATIF_MAX;
		}
		return brut;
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
				return true;
			}
			if ("false".equalsIgnoreCase(trimmed)) {
				return false;
			}
		}
		return null;
	}

	private static int lireInt(Object valeur, int defaut) {
		if (valeur == null) {
			return defaut;
		}
		if (valeur instanceof Number n) {
			return n.intValue();
		}
		if (valeur instanceof String s) {
			String trimmed = s.trim();
			if (trimmed.isEmpty()) {
				return defaut;
			}
			try {
				return Integer.parseInt(trimmed);
			} catch (NumberFormatException ex) {
				try {
					return new BigDecimal(trimmed).intValue();
				} catch (NumberFormatException ignored) {
					return defaut;
				}
			}
		}
		return defaut;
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
