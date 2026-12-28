package com.hr.presence.service;

import com.hr.presence.config.ClockConfig;
import com.hr.presence.domain.EtatJourHeuresSup;
import com.hr.presence.domain.PointageStatut;
import com.hr.presence.domain.PointageType;
import com.hr.presence.entity.PresencePointage;
import com.hr.presence.service.CalculHeuresSupService.Appariement;
import com.hr.presence.service.CalculHeuresSupService.Paire;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Calcul pur du temps de travail (D-P17) : journée de travail (D-P17.b), appariement (D-P17.c, repris de D-P14.a),
 * total tronqué à la minute (D-P17.d) et état du jour (D-P17.e). Sans accès aux données : les pointages retenus
 * (VALIDE et VALIDE_MANUEL) sont fournis par l'appelant.
 */
public final class TempsTravailCalcul {

	private TempsTravailCalcul() {
	}

	/** Journée de travail d'un collaborateur sur un site, avec ses paires, pauses et orphelins. */
	public record JourTravail(String collaborateur, UUID siteId, LocalDate jour, List<Paire> paires,
							  List<PresencePointage> orphelins, long secondes, Instant premiereEntree,
							  Instant derniereSortie, Instant horaireFin, boolean manuel,
							  /** D-P19 : minutes de retard ; nul si non calculable (« — »), 0 si à l'heure. */
							  Integer retardMinutes,
							  /** D-P39 : paires DEBUT_PAUSE / FIN_PAUSE et durée totale en secondes. */
							  List<Paire> pauses, long secondesPause) {

		/** Constructeur rétro-compatible (sans pauses). */
		public JourTravail(String collaborateur, UUID siteId, LocalDate jour, List<Paire> paires,
						   List<PresencePointage> orphelins, long secondes, Instant premiereEntree,
						   Instant derniereSortie, Instant horaireFin, boolean manuel, Integer retardMinutes) {
			this(collaborateur, siteId, jour, paires, orphelins, secondes, premiereEntree, derniereSortie,
					horaireFin, manuel, retardMinutes, List.of(), 0L);
		}

		public long minutes() {
			return secondes / 60;
		}

		public long minutesPause() {
			return secondesPause / 60;
		}
	}

	private record Cle(String collaborateur, UUID siteId) {
	}

	private record CleJour(String collaborateur, UUID siteId, LocalDate jour) {
	}

	/**
	 * @param pointages     pointages retenus, dans n'importe quel ordre
	 * @param collaborateur identité de regroupement d'un pointage (fiche ou compte ramenés à la même clé)
	 * @param dureeMaxHeures rattachement après minuit d'une SORTIE à l'ENTREE ouverte, sans horaire (16 h)
	 */
	public static List<JourTravail> regrouper(Collection<PresencePointage> pointages,
											  Function<String, String> collaborateur, int dureeMaxHeures) {
		return regrouper(pointages, collaborateur, dureeMaxHeures, Duration.ZERO);
	}

	/** Idem, avec le délai de grâce des retards (D-P19.d). */
	public static List<JourTravail> regrouper(Collection<PresencePointage> pointages,
											  Function<String, String> collaborateur, int dureeMaxHeures,
											  Duration delaiGrace) {
		return regrouper(pointages, collaborateur, dureeMaxHeures, delaiGrace,
				(collab, siteId) -> PolitiquePointage.STANDARD, collab -> null);
	}

	/**
	 * Regroupement enrichi avec politique dynamique {@code POINTAGE} (D-P44 : 3 modes de journée,
	 * pauses/pause auto anti double-déduction, délai de grâce retard dynamique).
	 */
	public static List<JourTravail> regrouper(
			Collection<PresencePointage> pointages,
			Function<String, String> collaborateur,
			int dureeMaxHeures,
			Duration delaiGraceDefaut,
			BiFunction<String, UUID, PolitiquePointage> politiqueResolver,
			Function<String, BigDecimal> heuresRefParCollab) {
		Map<Cle, List<PresencePointage>> parCollaborateurSite = new LinkedHashMap<>();
		for (PresencePointage p : pointages) {
			parCollaborateurSite.computeIfAbsent(new Cle(collaborateur.apply(p.getCollaborateurId()), p.getSiteId()),
					k -> new ArrayList<>()).add(p);
		}
		Map<CleJour, List<PresencePointage>> parJour = new LinkedHashMap<>();
		parCollaborateurSite.forEach((cle, liste) -> {
			liste.sort(Comparator.comparing(PresencePointage::getServerTs));
			Map<PresencePointage, LocalDate> journees = attribuerJournees(liste, dureeMaxHeures);
			for (PresencePointage p : liste) {
				parJour.computeIfAbsent(new CleJour(cle.collaborateur(), cle.siteId(), journees.get(p)),
						k -> new ArrayList<>()).add(p);
			}
		});
		List<JourTravail> out = new ArrayList<>();
		parJour.forEach((cle, liste) -> {
			PolitiquePointage pol = politiqueResolver != null
					? politiqueResolver.apply(cle.collaborateur(), cle.siteId())
					: PolitiquePointage.STANDARD;
			if (pol == null) {
				pol = PolitiquePointage.STANDARD;
			}
			BigDecimal hRef = heuresRefParCollab != null ? heuresRefParCollab.apply(cle.collaborateur()) : null;
			out.add(construire(cle, liste, delaiGraceDefaut, pol, hRef));
		});
		return out;
	}

	/**
	 * D-P17.b : la journée enregistrée sur le pointage prévaut ; sinon date Africa/Tunis de l'ENTREE, et une SORTIE
	 * rejoint l'ENTREE ouverte qui la précède si elle arrive au plus {@code dureeMaxHeures} après elle.
	 */
	private static Map<PresencePointage, LocalDate> attribuerJournees(List<PresencePointage> triees, int dureeMaxHeures) {
		Map<PresencePointage, LocalDate> journees = new java.util.IdentityHashMap<>();
		PresencePointage entreeOuverte = null;
		for (PresencePointage p : triees) {
			if (p.getJournee() != null) {
				journees.put(p, p.getJournee());
				continue;
			}
			if (p.getType() == PointageType.ENTREE) {
				journees.put(p, dateTunis(p.getServerTs()));
				entreeOuverte = p;
			} else if (p.getType() == PointageType.DEBUT_PAUSE || p.getType() == PointageType.FIN_PAUSE) {
				if (entreeOuverte != null
						&& Duration.between(entreeOuverte.getServerTs(), p.getServerTs()).compareTo(Duration.ofHours(dureeMaxHeures)) <= 0) {
					// D-P39 : rattachement à la journée en cours sans fermer l'ENTREE ouverte.
					journees.put(p, journees.get(entreeOuverte));
				} else {
					journees.put(p, dateTunis(p.getServerTs()));
				}
			} else if (entreeOuverte != null
					&& Duration.between(entreeOuverte.getServerTs(), p.getServerTs()).compareTo(Duration.ofHours(dureeMaxHeures)) <= 0) {
				journees.put(p, journees.get(entreeOuverte));
				entreeOuverte = null;
			} else {
				journees.put(p, dateTunis(p.getServerTs()));
				entreeOuverte = null;
			}
		}
		return journees;
	}

	private static JourTravail construire(
			CleJour cle,
			List<PresencePointage> pointages,
			Duration delaiGraceDefaut,
			PolitiquePointage politique,
			BigDecimal heuresRefCollab) {
		Instant derniereSortie = null;
		Instant premiereEntree = null;
		Instant horaireDebut = null;
		Instant horaireFin = null;
		boolean manuel = false;
		for (PresencePointage p : pointages) {
			if (horaireDebut == null && p.getHoraireDebutTs() != null) {
				horaireDebut = p.getHoraireDebutTs();
			}
			if (horaireFin == null && p.getHoraireFinTs() != null) {
				horaireFin = p.getHoraireFinTs();
			}
			if (p.getType() == PointageType.ENTREE && premiereEntree == null) {
				premiereEntree = p.getServerTs();
			}
			if (p.getType() == PointageType.SORTIE) {
				derniereSortie = p.getServerTs();
			}
			manuel |= estManuel(p);
		}

		List<Paire> paires;
		List<Paire> pauses;
		List<PresencePointage> orphelins;
		long secondesBrutes;
		long secondesPause;
		long secondesPauseDeduites;

		String mode = politique.modeCalculJournee();
		if (PolitiquePointage.MODE_POINTAGE_UNIQUE.equals(mode)) {
			// Q2 / D-P44 : COMPLET dès qu'au moins une ENTREE existe
			if (premiereEntree != null) {
				paires = List.of();
				orphelins = List.of();
				pauses = politique.pausesActivees() ? apparierPausesSeules(pointages) : List.of();
				if (politique.dureeJourneeForfaitaireHeures() != null) {
					secondesBrutes = politique.dureeJourneeForfaitaireHeures()
							.multiply(BigDecimal.valueOf(3600))
							.setScale(0, RoundingMode.HALF_UP)
							.longValue();
				} else if (horaireDebut != null && horaireFin != null && horaireFin.isAfter(horaireDebut)) {
					secondesBrutes = Duration.between(horaireDebut, horaireFin).getSeconds();
				} else {
					BigDecimal hRef = (heuresRefCollab != null && heuresRefCollab.signum() > 0)
							? heuresRefCollab
							: BigDecimal.valueOf(8);
					secondesBrutes = hRef.multiply(BigDecimal.valueOf(3600))
							.setScale(0, RoundingMode.HALF_UP)
							.longValue();
				}
				secondesPause = calculerDureePauses(pauses);
				secondesPauseDeduites = Math.min(secondesPause, secondesBrutes);
			} else {
				paires = List.of();
				pauses = List.of();
				orphelins = new ArrayList<>(pointages);
				orphelins.sort(Comparator.comparing(PresencePointage::getServerTs));
				secondesBrutes = 0L;
				secondesPause = 0L;
				secondesPauseDeduites = 0L;
			}
		} else if (PolitiquePointage.MODE_PREMIERE_DERNIERE.equals(mode)) {
			PresencePointage firstEntree = null;
			PresencePointage lastSortieApres = null;
			PresencePointage lastSortie = null;
			for (PresencePointage p : pointages) {
				if (p.getType() == PointageType.ENTREE && firstEntree == null) {
					firstEntree = p;
				} else if (p.getType() == PointageType.SORTIE) {
					lastSortie = p;
					if (firstEntree != null && !p.getServerTs().isBefore(firstEntree.getServerTs())) {
						lastSortieApres = p;
					}
				}
			}
			if (firstEntree != null && lastSortieApres != null) {
				paires = List.of(new Paire(firstEntree, lastSortieApres));
				orphelins = List.of();
			} else if (firstEntree != null) {
				paires = List.of();
				orphelins = List.of(firstEntree);
			} else if (lastSortie != null) {
				paires = List.of();
				orphelins = List.of(lastSortie);
			} else {
				paires = List.of();
				orphelins = List.of();
			}
			pauses = politique.pausesActivees() ? apparierPausesSeules(pointages) : List.of();
			secondesBrutes = calculerDureePaires(paires);
			secondesPause = calculerDureePauses(pauses);
			secondesPauseDeduites = calculerOverlapPauses(paires, pauses);
		} else {
			// Mode par défaut : PAIRES_STRICTES
			Appariement appariement = CalculHeuresSupService.apparier(pointages);
			paires = appariement.paires();
			pauses = appariement.pauses();
			orphelins = new ArrayList<>(appariement.orphelins());
			orphelins.sort(Comparator.comparing(PresencePointage::getServerTs));
			secondesBrutes = calculerDureePaires(paires);
			secondesPause = calculerDureePauses(pauses);
			secondesPauseDeduites = calculerOverlapPauses(paires, pauses);
		}

		// D-P44 : pauses & pause auto sans double déduction
		long secondesPausePointees = politique.pausesActivees() ? secondesPauseDeduites : 0L;
		long seuilPauseAutoSec = politique.seuilPauseAutoHeures()
				.multiply(BigDecimal.valueOf(3600))
				.setScale(0, RoundingMode.HALF_UP)
				.longValue();
		long secondesPauseAuto = (politique.pauseAutoDeduiteMinutes() > 0 && secondesBrutes >= seuilPauseAutoSec)
				? politique.pauseAutoDeduiteMinutes() * 60L
				: 0L;
		long pauseEffective = Math.max(secondesPausePointees, secondesPauseAuto);
		long secondes = Math.max(0L, secondesBrutes - pauseEffective);

		Duration delaiGrace = politique.delaiGraceRetardMinutes() != null
				? Duration.ofMinutes(politique.delaiGraceRetardMinutes())
				: (delaiGraceDefaut != null ? delaiGraceDefaut : Duration.ZERO);

		return new JourTravail(cle.collaborateur(), cle.siteId(), cle.jour(), paires, orphelins,
				secondes, premiereEntree, derniereSortie, horaireFin, manuel,
				RetardCalcul.calculer(pointages, delaiGrace),
				pauses, secondesPause);
	}

	private static long calculerDureePaires(List<Paire> paires) {
		long total = 0L;
		for (Paire paire : paires) {
			total += Duration.between(paire.entree().getServerTs(), paire.sortie().getServerTs()).getSeconds();
		}
		return total;
	}

	private static long calculerDureePauses(List<Paire> pauses) {
		long total = 0L;
		for (Paire pause : pauses) {
			total += Duration.between(pause.entree().getServerTs(), pause.sortie().getServerTs()).getSeconds();
		}
		return total;
	}

	private static long calculerOverlapPauses(List<Paire> paires, List<Paire> pauses) {
		long deduites = 0L;
		for (Paire pause : pauses) {
			for (Paire travail : paires) {
				Instant debut = pause.entree().getServerTs().isAfter(travail.entree().getServerTs())
						? pause.entree().getServerTs() : travail.entree().getServerTs();
				Instant fin = pause.sortie().getServerTs().isBefore(travail.sortie().getServerTs())
						? pause.sortie().getServerTs() : travail.sortie().getServerTs();
				if (fin.isAfter(debut)) {
					deduites += Duration.between(debut, fin).getSeconds();
				}
			}
		}
		return deduites;
	}

	private static List<Paire> apparierPausesSeules(List<PresencePointage> pointagesTries) {
		List<Paire> pauses = new ArrayList<>();
		PresencePointage pauseEnCours = null;
		for (PresencePointage p : pointagesTries) {
			if (p.getType() == PointageType.DEBUT_PAUSE) {
				pauseEnCours = p;
			} else if (p.getType() == PointageType.FIN_PAUSE && pauseEnCours != null) {
				pauses.add(new Paire(pauseEnCours, p));
				pauseEnCours = null;
			}
		}
		return pauses;
	}

	/**
	 * D-P17.e : COMPLET sans orphelin ; sinon EN_COURS tant que la fenêtre est ouverte, INCOMPLET ensuite.
	 * Fenêtre avec horaire : fin + tolérance après + ouverture après des heures sup validées ; sans horaire : dernière
	 * ENTREE orpheline + {@code dureeMaxHeures}. Une SORTIE orpheline seule ferme la fenêtre d'emblée.
	 */
	public static EtatJourHeuresSup etat(JourTravail jour, Instant maintenant, int toleranceApresMinutes,
										 int ouvertureApresMinutes, int dureeMaxHeures) {
		Instant fermeture = fermetureFenetre(jour, toleranceApresMinutes, ouvertureApresMinutes, dureeMaxHeures);
		return CalculHeuresSupService.etat(!jour.orphelins().isEmpty(), maintenant, fermeture);
	}

	/**
	 * Instant où la fenêtre du jour se ferme (D-P17.e) : une journée « En cours » bascule en « Incomplet » juste après
	 * (D-P18.d). Nul si aucune fenêtre ne reste ouverte.
	 */
	public static Instant fermetureFenetre(JourTravail jour, int toleranceApresMinutes, int ouvertureApresMinutes,
										   int dureeMaxHeures) {
		Instant fermeture = null;
		if (jour.horaireFin() != null) {
			fermeture = jour.horaireFin().plus((long) toleranceApresMinutes + ouvertureApresMinutes, ChronoUnit.MINUTES);
		} else {
			// Seule l'ENTREE orpheline finale (après la dernière paire) garde la fenêtre ouverte : une ENTREE
			// remplacée par une suivante (ENTREE, ENTREE, SORTIE) est déjà perdue.
			Instant derniereSortiePaire = jour.paires().stream().map(p -> p.sortie().getServerTs())
					.max(Comparator.naturalOrder()).orElse(null);
			for (PresencePointage o : jour.orphelins()) {
				if (o.getType() == PointageType.ENTREE
						&& (derniereSortiePaire == null || o.getServerTs().isAfter(derniereSortiePaire))) {
					fermeture = o.getServerTs().plus(dureeMaxHeures, ChronoUnit.HOURS);
				}
			}
		}
		return fermeture;
	}

	public static boolean estManuel(PresencePointage p) {
		return p.getStatut() == PointageStatut.VALIDE_MANUEL;
	}

	public static LocalDate dateTunis(Instant instant) {
		return instant.atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
	}
}
