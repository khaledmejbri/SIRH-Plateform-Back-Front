package com.hr.presence.service;

import com.hr.presence.dto.PolitiquePointageMobileDto;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Politique dynamique de pointage résolue par le moteur de règles {@code POINTAGE}
 * de {@code svc-workflow} (D-P44 / rétro-compatible D-P27).
 */
public record PolitiquePointage(
		boolean pausesActivees,
		int pauseAutoDeduiteMinutes,
		BigDecimal seuilPauseAutoHeures,
		String modeCalculJournee,
		BigDecimal dureeJourneeForfaitaireHeures,
		Integer delaiGraceRetardMinutes,
		boolean notifierRo,
		boolean notifierRh,
		List<String> notifierTypesPointage,
		boolean notifierUniquementSiRetard,
		String canalNotification) {

	public static final String MODE_PAIRES_STRICTES = "PAIRES_STRICTES";
	public static final String MODE_PREMIERE_DERNIERE = "PREMIERE_ENTREE_DERNIERE_SORTIE";
	public static final String MODE_POINTAGE_UNIQUE = "POINTAGE_UNIQUE_PRESENCE";

	private static final Set<String> MODES_CALCUL_AUTORISES = Set.of(
			MODE_PAIRES_STRICTES, MODE_PREMIERE_DERNIERE, MODE_POINTAGE_UNIQUE);
	private static final Set<String> TYPES_POINTAGE_AUTORISES = Set.of(
			"ENTREE", "SORTIE", "DEBUT_PAUSE", "FIN_PAUSE");
	private static final BigDecimal SEUIL_PAUSE_DEFAUT = new BigDecimal("6.00");
	private static final BigDecimal DUREE_FORFAIT_MIN = new BigDecimal("0.5");
	private static final BigDecimal DUREE_FORFAIT_MAX = new BigDecimal("24");
	private static final BigDecimal SEUIL_PAUSE_MAX = new BigDecimal("24");

	public static final PolitiquePointage STANDARD = new PolitiquePointage(
			true,
			0,
			SEUIL_PAUSE_DEFAUT,
			MODE_PAIRES_STRICTES,
			null,
			null,
			false,
			false,
			List.of("ENTREE", "SORTIE"),
			false,
			"WEBSOCKET");

	public PolitiquePointage {
		pauseAutoDeduiteMinutes = Math.clamp(pauseAutoDeduiteMinutes, 0, 240);
		seuilPauseAutoHeures = normaliserSeuilPause(seuilPauseAutoHeures);
		modeCalculJournee = normaliserModeCalcul(modeCalculJournee);
		dureeJourneeForfaitaireHeures = normaliserDureeForfaitaire(dureeJourneeForfaitaireHeures);
		delaiGraceRetardMinutes = delaiGraceRetardMinutes != null
				? Math.clamp(delaiGraceRetardMinutes, 0, 180)
				: null;
		notifierTypesPointage = normaliserTypesPointage(notifierTypesPointage);
		canalNotification = "BOTH".equalsIgnoreCase(canalNotification) ? "BOTH" : "WEBSOCKET";
	}

	/** Construit une politique {@code POINTAGE} depuis la map {@code actions} renvoyée par {@code svc-workflow}. */
	public static PolitiquePointage depuisActions(Map<String, Object> actions) {
		if (actions == null || actions.isEmpty()) {
			return STANDARD;
		}
		boolean pausesActivees = lireBoolean(actions.get("pauses_activees"), true);
		int pauseAutoMin = lireInt(actions.get("pause_auto_deduite_minutes"), 0);
		BigDecimal seuilPause = lireBigDecimal(actions.get("seuil_pause_auto_heures"));
		String modeCalcul = lireString(actions.get("mode_calcul_journee"));
		BigDecimal dureeForfait = lireBigDecimal(actions.get("duree_journee_forfaitaire_heures"));
		Integer delaiGrace = lireIntOptionnel(actions.get("delai_grace_retard_minutes"));
		boolean notifierRo = lireBoolean(actions.get("notifier_ro"), false);
		boolean notifierRh = lireBoolean(actions.get("notifier_rh"), false);
		List<String> typesNotif = lireListeStrings(actions.get("notifier_types_pointage"));
		boolean uniquementSiRetard = lireBoolean(actions.get("notifier_uniquement_si_retard"), false);
		String canal = lireString(actions.get("canal_notification"));
		if (canal == null) {
			canal = lireString(actions.get("canal"));
		}
		return new PolitiquePointage(
				pausesActivees,
				pauseAutoMin,
				seuilPause != null ? seuilPause : SEUIL_PAUSE_DEFAUT,
				modeCalcul,
				dureeForfait,
				delaiGrace,
				notifierRo,
				notifierRh,
				typesNotif,
				uniquementSiRetard,
				canal);
	}

	/** Clé stable de corrélation entre un collaborateur et un site de pointage. */
	public static String cle(String collaborateurId, UUID siteId) {
		return (collaborateurId != null ? collaborateurId : "") + "|" + (siteId != null ? siteId : "");
	}

	/** Clé stable de corrélation entre un collaborateur (UUID) et un site de pointage. */
	public static String cle(UUID collaborateurId, UUID siteId) {
		return cle(collaborateurId != null ? collaborateurId.toString() : null, siteId);
	}

	/** Convertit cette politique en DTO léger destiné à RH Connect (mobile). */
	public PolitiquePointageMobileDto toMobileDto() {
		boolean sortieRequise = !MODE_POINTAGE_UNIQUE.equals(modeCalculJournee);
		List<String> typesAutorises = new ArrayList<>();
		typesAutorises.add("ENTREE");
		if (sortieRequise) {
			typesAutorises.add("SORTIE");
		}
		if (pausesActivees) {
			typesAutorises.add("DEBUT_PAUSE");
			typesAutorises.add("FIN_PAUSE");
		}
		return new PolitiquePointageMobileDto(
				pausesActivees,
				modeCalculJournee,
				sortieRequise,
				List.copyOf(typesAutorises),
				pauseAutoDeduiteMinutes);
	}

	private static String normaliserModeCalcul(String brut) {
		if (brut == null || brut.isBlank()) {
			return MODE_PAIRES_STRICTES;
		}
		String upper = brut.trim().toUpperCase(Locale.ROOT);
		return MODES_CALCUL_AUTORISES.contains(upper) ? upper : MODE_PAIRES_STRICTES;
	}

	private static BigDecimal normaliserSeuilPause(BigDecimal brut) {
		if (brut == null) {
			return SEUIL_PAUSE_DEFAUT;
		}
		if (brut.signum() < 0 || brut.compareTo(SEUIL_PAUSE_MAX) > 0) {
			return SEUIL_PAUSE_DEFAUT;
		}
		return brut;
	}

	private static BigDecimal normaliserDureeForfaitaire(BigDecimal brut) {
		if (brut == null) {
			return null;
		}
		if (brut.compareTo(DUREE_FORFAIT_MIN) < 0 || brut.compareTo(DUREE_FORFAIT_MAX) > 0) {
			return null;
		}
		return brut;
	}

	private static List<String> normaliserTypesPointage(List<String> brut) {
		if (brut == null) {
			return List.of("ENTREE", "SORTIE");
		}
		Set<String> propres = new LinkedHashSet<>();
		for (String item : brut) {
			if (item == null || item.isBlank()) {
				continue;
			}
			String upper = item.trim().toUpperCase(Locale.ROOT);
			if (TYPES_POINTAGE_AUTORISES.contains(upper)) {
				propres.add(upper);
			}
		}
		return List.copyOf(propres);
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

	private static String lireString(Object valeur) {
		if (valeur == null) {
			return null;
		}
		return valeur instanceof String s ? s : String.valueOf(valeur);
	}

	private static List<String> lireListeStrings(Object valeur) {
		if (valeur == null) {
			return null;
		}
		if (valeur instanceof Collection<?> col) {
			List<String> out = new ArrayList<>();
			for (Object o : col) {
				if (o != null) {
					out.add(String.valueOf(o));
				}
			}
			return out;
		}
		if (valeur instanceof String s) {
			String trimmed = s.trim();
			if (trimmed.isEmpty()) {
				return List.of();
			}
			List<String> out = new ArrayList<>();
			for (String part : trimmed.split(",")) {
				if (!part.isBlank()) {
					out.add(part.trim());
				}
			}
			return out;
		}
		return null;
	}
}
