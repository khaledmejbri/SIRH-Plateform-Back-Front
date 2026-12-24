package com.hr.presence.service;

import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.Affectation;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.domain.PointageType;
import com.hr.presence.domain.StatutHeuresSup;
import com.hr.presence.entity.PresenceHeuresSupDemande;
import com.hr.presence.entity.PresenceHeuresSupJour;
import com.hr.presence.entity.PresenceHoraireCollaborateur;
import com.hr.presence.entity.PresenceHoraireSite;
import com.hr.presence.entity.PresenceSite;
import com.hr.presence.repository.PresenceHeuresSupDemandeRepository;
import com.hr.presence.repository.PresenceHeuresSupJourRepository;
import com.hr.presence.repository.PresenceHoraireCollaborateurRepository;
import com.hr.presence.repository.PresenceHoraireSiteRepository;
import com.hr.presence.web.PresenceMetierException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Fenêtre de pointage d'un site (D-P11, D-P12), horaires spécifiques collaborateur (D-P41) et plages d'heures sup
 * d'urgence (D-P40). Fuseau Africa/Tunis ; les bornes sont incluses et comparées à la seconde.
 */
@Service
public class FenetreHoraireService {

	private static final Logger log = LoggerFactory.getLogger(FenetreHoraireService.class);

	/** Tolérance après la fin d'une plage d'heures sup d'urgence pour la sortie (D-P40). */
	static final int TOLERANCE_APRES_URGENCE_MINUTES = 15;

	public static final DateTimeFormatter HEURE_MINUTE = DateTimeFormatter.ofPattern("HH:mm");

	/** Horaire d'un jour : fin ≤ début = horaire de nuit (fin le lendemain). */
	public record Horaire(LocalTime debut, LocalTime fin) {
		public boolean deNuit() {
			return !fin.isAfter(debut);
		}
	}

	/** Fenêtre d'une journée : horaire et plage d'ouverture du pointage (tolérances et heures sup comprises). */
	public record Fenetre(LocalDate journee, ZonedDateTime horaireDebut, ZonedDateTime horaireFin,
						  ZonedDateTime ouvertureDebut, ZonedDateTime ouvertureFin) {
		boolean contient(Instant t) {
			return !t.isBefore(ouvertureDebut.toInstant()) && !t.isAfter(ouvertureFin.toInstant());
		}
	}

	/** Ouverture d'heures sup validée pour un bénéficiaire et une journée. */
	public record OuvertureValidee(LocalDate journee, String reference, int avantMinutes, int apresMinutes) {
	}

	public sealed interface Resultat permits SansHoraire, DansFenetre, HorsFenetre {
	}

	/** Site sans horaire (D-P11.b) : aucun contrôle. */
	public record SansHoraire() implements Resultat {
	}

	public record DansFenetre(LocalDate journee, Instant horaireDebut, Instant horaireFin) implements Resultat {
	}

	public record HorsFenetre(String message) implements Resultat {
	}

	private final PresenceHoraireSiteRepository horaireRepository;
	private final PresenceHeuresSupJourRepository jourRepository;
	private final PresenceHeuresSupDemandeRepository demandeRepository;
	private final PresenceHoraireCollaborateurRepository horaireCollaborateurRepository;
	private final ReferentielClient referentielClient;

	/** Constructeur historique conservé pour les tests existants. */
	public FenetreHoraireService(
			PresenceHoraireSiteRepository horaireRepository,
			PresenceHeuresSupJourRepository jourRepository,
			PresenceHeuresSupDemandeRepository demandeRepository) {
		this(horaireRepository, jourRepository, demandeRepository, null, null);
	}

	@Autowired
	public FenetreHoraireService(
			PresenceHoraireSiteRepository horaireRepository,
			PresenceHeuresSupJourRepository jourRepository,
			PresenceHeuresSupDemandeRepository demandeRepository,
			PresenceHoraireCollaborateurRepository horaireCollaborateurRepository,
			ReferentielClient referentielClient) {
		this.horaireRepository = horaireRepository;
		this.jourRepository = jourRepository;
		this.demandeRepository = demandeRepository;
		this.horaireCollaborateurRepository = horaireCollaborateurRepository;
		this.referentielClient = referentielClient;
	}

	// ---- Calcul pur --------------------------------------------------------------------------------------------

	public static Fenetre fenetre(LocalDate journee, Horaire horaire, int toleranceAvant, int toleranceApres,
								  int ouvertureAvant, int ouvertureApres) {
		ZonedDateTime debut = journee.atTime(horaire.debut()).atZone(ClockConfig.ZONE_TUNIS);
		LocalDate jourFin = horaire.deNuit() ? journee.plusDays(1) : journee;
		ZonedDateTime fin = jourFin.atTime(horaire.fin()).atZone(ClockConfig.ZONE_TUNIS);
		return new Fenetre(journee, debut, fin,
				debut.minusMinutes((long) toleranceAvant + ouvertureAvant),
				fin.plusMinutes((long) toleranceApres + ouvertureApres));
	}

	/**
	 * D-P11.a : les fenêtres de deux jours consécutifs ne se chevauchent pas (égalité tolérée), dimanche vers lundi compris.
	 */
	public static void verifierSemaineSansChevauchement(Map<DayOfWeek, Horaire> jours, int toleranceAvant, int toleranceApres) {
		LocalDate lundiReference = LocalDate.of(2024, 1, 1);
		for (Map.Entry<DayOfWeek, Horaire> e : jours.entrySet()) {
			DayOfWeek suivant = e.getKey().plus(1);
			Horaire horaireSuivant = jours.get(suivant);
			if (horaireSuivant == null) {
				continue;
			}
			LocalDate jour = lundiReference.plusDays(e.getKey().getValue() - 1L);
			Fenetre courante = fenetre(jour, e.getValue(), toleranceAvant, toleranceApres, 0, 0);
			Fenetre suivante = fenetre(jour.plusDays(1), horaireSuivant, toleranceAvant, toleranceApres, 0, 0);
			if (courante.ouvertureFin().isAfter(suivante.ouvertureDebut())) {
				throw PresenceMetierException.unprocessable("HORAIRES_CHEVAUCHANTS",
						"Les fenêtres de pointage de deux jours consécutifs se chevauchent ("
								+ JourFr.de(e.getKey()) + " et " + JourFr.de(suivant) + ")");
			}
		}
	}

	/** Libellés des jours pour les messages. */
	private static final class JourFr {
		static String de(DayOfWeek jour) {
			return com.hr.presence.domain.JourSemaine.de(jour).name().toLowerCase(java.util.Locale.ROOT);
		}
	}

	// ---- Lecture -----------------------------------------------------------------------------------------------

	@Transactional(readOnly = true)
	public Map<DayOfWeek, Horaire> horaires(UUID siteId) {
		return versHoraires(horaireRepository.findBySiteIdOrderByJourSemaine(siteId));
	}

	public static Map<DayOfWeek, Horaire> versHoraires(List<PresenceHoraireSite> lignes) {
		Map<DayOfWeek, Horaire> out = new EnumMap<>(DayOfWeek.class);
		for (PresenceHoraireSite l : lignes) {
			out.put(DayOfWeek.of(l.getJourSemaine()), new Horaire(l.getHeureDebut(), l.getHeureFin()));
		}
		return out;
	}

	/** Heures sup validées d'un pointeur (fiche ou compte) pour des journées d'un site, par journée. */
	@Transactional(readOnly = true)
	public Map<LocalDate, OuvertureValidee> ouverturesValidees(UUID siteId, String pointeurId, Collection<LocalDate> journees) {
		if (pointeurId == null || journees.isEmpty()) {
			return Map.of();
		}
		List<PresenceHeuresSupJour> lignes = jourRepository.findPourPointeur(siteId, journees, pointeurId);
		if (lignes.isEmpty()) {
			return Map.of();
		}
		Set<UUID> ids = lignes.stream().map(PresenceHeuresSupJour::getDemandeId).collect(Collectors.toSet());
		Map<UUID, PresenceHeuresSupDemande> demandes = demandeRepository.findAllById(ids).stream()
				.filter(d -> d.getStatut() == StatutHeuresSup.VALIDEE)
				.collect(Collectors.toMap(PresenceHeuresSupDemande::getId, d -> d));
		Map<LocalDate, OuvertureValidee> out = new HashMap<>();
		for (PresenceHeuresSupJour l : lignes) {
			PresenceHeuresSupDemande d = demandes.get(l.getDemandeId());
			if (d != null && !d.isEstUrgence()) {
				out.put(l.getJournee(), new OuvertureValidee(l.getJournee(), d.getReference(),
						d.getOuvertureAvantMinutes(), d.getOuvertureApresMinutes()));
			}
		}
		return out;
	}

	/** Fenêtre d'une journée précise pour un pointeur (priorité à l'horaire spécifique D-P41, sinon horaire du site). */
	@Transactional(readOnly = true)
	public java.util.Optional<Fenetre> fenetreDuJour(PresenceSite site, String pointeurId, LocalDate journee) {
		OuvertureValidee o = ouverturesValidees(site.getId(), pointeurId, List.of(journee)).get(journee);
		int avant = o != null ? o.avantMinutes() : 0;
		int apres = o != null ? o.apresMinutes() : 0;
		List<PresenceHoraireCollaborateur> specifiques = horairesCollaborateur(pointeurId, journee, journee);
		if (!specifiques.isEmpty()) {
			PresenceHoraireCollaborateur ligne = trouverPourDate(specifiques, journee);
			if (ligne == null) {
				return java.util.Optional.empty();
			}
			return java.util.Optional.of(fenetre(journee, new Horaire(ligne.getHeureDebut(), ligne.getHeureFin()),
					ligne.getToleranceAvantMinutes(), ligne.getToleranceApresMinutes(), avant, apres));
		}
		Horaire h = horaires(site.getId()).get(journee.getDayOfWeek());
		if (h == null) {
			return java.util.Optional.empty();
		}
		return java.util.Optional.of(fenetre(journee, h, site.getToleranceAvantMinutes(), site.getToleranceApresMinutes(),
				avant, apres));
	}

	/**
	 * Contrôle D-P12 / D-P39 / D-P40 / D-P41 d'un pointage (ou d'une heure déclarée en pointage manuel) à {@code instant}.
	 * Priorité : horaire spécifique du collaborateur (D-P41) s'il en existe un actif couvrant la période, sinon horaire
	 * du site. En cas de sortie hors fenêtre (ou sur site sans horaire), vérifie une plage d'heures sup d'urgence
	 * VALIDEE (D-P40). Plusieurs journées candidates : ENTREE → la plus tardive ; SORTIE / DEBUT_PAUSE / FIN_PAUSE →
	 * la plus ancienne.
	 */
	@Transactional(readOnly = true)
	public Resultat evaluer(PresenceSite site, String pointeurId, Instant instant, PointageType type) {
		Instant t = instant.truncatedTo(ChronoUnit.SECONDS);
		LocalDate jourLocal = t.atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
		List<LocalDate> candidats = List.of(jourLocal.minusDays(1), jourLocal, jourLocal.plusDays(1));

		List<PresenceHoraireCollaborateur> specifiques = horairesCollaborateur(pointeurId,
				jourLocal.minusDays(1), jourLocal.plusDays(1));
		Map<DayOfWeek, Horaire> horairesSite = specifiques.isEmpty() ? horaires(site.getId()) : Map.of();

		// Une seule lecture des heures sup (normales + urgences) pour ce pointeur et ces dates.
		HeuresSupPointeur hs = chargerHeuresSup(site.getId(), pointeurId, candidats);

		if (specifiques.isEmpty() && horairesSite.isEmpty()) {
			Optional<DansFenetre> urgence = trouverUrgenceCouvrante(hs.urgences(), t);
			return urgence.<Resultat>map(d -> d).orElseGet(SansHoraire::new);
		}

		List<Fenetre> retenues = new ArrayList<>();
		Fenetre fenetreDuJour = null;
		for (LocalDate c : candidats) {
			OuvertureValidee o = hs.ouvertures().get(c);
			int avant = o != null ? o.avantMinutes() : 0;
			int apres = o != null ? o.apresMinutes() : 0;
			Fenetre f = null;
			if (!specifiques.isEmpty()) {
				PresenceHoraireCollaborateur hc = trouverPourDate(specifiques, c);
				if (hc != null) {
					f = fenetre(c, new Horaire(hc.getHeureDebut(), hc.getHeureFin()),
							hc.getToleranceAvantMinutes(), hc.getToleranceApresMinutes(), avant, apres);
				}
			} else {
				Horaire h = horairesSite.get(c.getDayOfWeek());
				if (h != null) {
					f = fenetre(c, h, site.getToleranceAvantMinutes(), site.getToleranceApresMinutes(), avant, apres);
				}
			}
			if (f == null) {
				continue;
			}
			if (c.equals(jourLocal)) {
				fenetreDuJour = f;
			}
			if (f.contient(t)) {
				retenues.add(f);
			}
		}
		if (retenues.isEmpty()) {
			Optional<DansFenetre> urgence = trouverUrgenceCouvrante(hs.urgences(), t);
			if (urgence.isPresent()) {
				return urgence.get();
			}
			String msgFerme = !specifiques.isEmpty()
					? "Hors horaire spécifique aujourd'hui"
					: "Site fermé aujourd'hui";
			return new HorsFenetre(fenetreDuJour == null
					? msgFerme
					: "Pointage ouvert de " + HEURE_MINUTE.format(fenetreDuJour.ouvertureDebut())
					+ " à " + HEURE_MINUTE.format(fenetreDuJour.ouvertureFin()));
		}
		boolean rattacherJourneeEnCours = type == PointageType.SORTIE
				|| type == PointageType.DEBUT_PAUSE
				|| type == PointageType.FIN_PAUSE;
		Fenetre choisie = rattacherJourneeEnCours
				? retenues.stream().min(java.util.Comparator.comparing(Fenetre::journee)).orElseThrow()
				: retenues.stream().max(java.util.Comparator.comparing(Fenetre::journee)).orElseThrow();
		return new DansFenetre(choisie.journee(), choisie.horaireDebut().toInstant(), choisie.horaireFin().toInstant());
	}

	private record HeuresSupPointeur(Map<LocalDate, OuvertureValidee> ouvertures,
									 List<PresenceHeuresSupDemande> urgences) {
	}

	private HeuresSupPointeur chargerHeuresSup(UUID siteId, String pointeurId, Collection<LocalDate> journees) {
		if (pointeurId == null || journees.isEmpty()) {
			return new HeuresSupPointeur(Map.of(), List.of());
		}
		List<PresenceHeuresSupJour> lignes = jourRepository.findPourPointeur(siteId, journees, pointeurId);
		if (lignes.isEmpty()) {
			return new HeuresSupPointeur(Map.of(), List.of());
		}
		Set<UUID> ids = lignes.stream().map(PresenceHeuresSupJour::getDemandeId).collect(Collectors.toSet());
		Map<UUID, PresenceHeuresSupDemande> demandes = demandeRepository.findAllById(ids).stream()
				.filter(d -> d.getStatut() == StatutHeuresSup.VALIDEE)
				.collect(Collectors.toMap(PresenceHeuresSupDemande::getId, d -> d));
		Map<LocalDate, OuvertureValidee> ouvertures = new HashMap<>();
		List<PresenceHeuresSupDemande> urgences = new ArrayList<>();
		Set<UUID> urgencesVues = new java.util.HashSet<>();
		for (PresenceHeuresSupJour l : lignes) {
			PresenceHeuresSupDemande d = demandes.get(l.getDemandeId());
			if (d == null) {
				continue;
			}
			if (d.isEstUrgence()) {
				if (urgencesVues.add(d.getId())) {
					urgences.add(d);
				}
			} else {
				ouvertures.put(l.getJournee(), new OuvertureValidee(l.getJournee(), d.getReference(),
						d.getOuvertureAvantMinutes(), d.getOuvertureApresMinutes()));
			}
		}
		return new HeuresSupPointeur(ouvertures, urgences);
	}

	private static Optional<DansFenetre> trouverUrgenceCouvrante(List<PresenceHeuresSupDemande> urgences, Instant t) {
		for (PresenceHeuresSupDemande d : urgences) {
			if (d.getPlageDebutTs() == null || d.getPlageFinTs() == null) {
				continue;
			}
			Instant finAvecTolerance = d.getPlageFinTs().plus(TOLERANCE_APRES_URGENCE_MINUTES, ChronoUnit.MINUTES);
			if (!t.isBefore(d.getPlageDebutTs()) && !t.isAfter(finAvecTolerance)) {
				LocalDate journee = d.getDateDebut() != null
						? d.getDateDebut()
						: d.getPlageDebutTs().atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
				return Optional.of(new DansFenetre(journee, d.getPlageDebutTs(), d.getPlageFinTs()));
			}
		}
		return Optional.empty();
	}

	private List<PresenceHoraireCollaborateur> horairesCollaborateur(String pointeurId, LocalDate debut, LocalDate fin) {
		if (horaireCollaborateurRepository == null || pointeurId == null || pointeurId.isBlank()) {
			return List.of();
		}
		Set<UUID> ids = resoudreIdentifiantsCollaborateur(pointeurId);
		if (ids.isEmpty()) {
			return List.of();
		}
		return horaireCollaborateurRepository.findActifsPourCollaborateursEtPeriode(ids, debut, fin);
	}

	private Set<UUID> resoudreIdentifiantsCollaborateur(String pointeurId) {
		Set<UUID> ids = new LinkedHashSet<>();
		UUID direct;
		try {
			direct = UUID.fromString(pointeurId.trim());
		} catch (IllegalArgumentException ex) {
			return ids;
		}
		ids.add(direct);
		if (referentielClient != null) {
			try {
				for (Affectation a : referentielClient.affectations(List.of(direct))) {
					if (a.collaborateurId() != null) {
						ids.add(a.collaborateurId());
					}
					if (a.compteId() != null) {
						ids.add(a.compteId());
					}
				}
			} catch (Exception ex) {
				log.debug("Résolution fiche/compte ignorée pour horaire spécifique {} : {}", pointeurId, ex.getMessage());
			}
		}
		return ids;
	}

	private static PresenceHoraireCollaborateur trouverPourDate(List<PresenceHoraireCollaborateur> lignes, LocalDate date) {
		int isoJour = date.getDayOfWeek().getValue();
		for (PresenceHoraireCollaborateur h : lignes) {
			if (h.getJourSemaine() == isoJour && h.couvreDate(date)) {
				return h;
			}
		}
		return null;
	}
}
