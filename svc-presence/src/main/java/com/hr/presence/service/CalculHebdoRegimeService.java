package com.hr.presence.service;

import com.hr.presence.client.ReferentielClient.CongeApprouve;
import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.entity.PresenceCollaborateurRegime;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Moteur de calcul hebdomadaire des heures normales et supplémentaires par régime de travail (D-P31, Q1=A..Q4=A).
 * Calcul entièrement déterministe à la volée, sans persistance des totaux.
 */
@Service
public class CalculHebdoRegimeService {

	private static final BigDecimal SOIXANTE = BigDecimal.valueOf(60);
	private static final BigDecimal CENT = BigDecimal.valueOf(100);
	private static final BigDecimal PLAFOND_DEFAUT = new BigDecimal("208.00");
	private static final DateTimeFormatter FORMAT_COURT = DateTimeFormatter.ofPattern("dd/MM");

	public enum StatutJourPresence {
		TRAVAILLE,
		CONGE,
		JOUR_FERIE,
		REPOS,
		FUTUR,
		ABSENCE
	}

	public record JourCalcule(
			LocalDate date,
			StatutJourPresence statut,
			PresenceRegimeTravail regime,
			BigDecimal heuresPointees,
			BigDecimal heuresCreditees,
			BigDecimal heuresTotales,
			boolean compteJourTravaille) {
	}

	public record TrancheHebdo(
			LocalDate debut,
			LocalDate fin,
			BigDecimal plafondHebdo,
			BigDecimal heuresNormales,
			BigDecimal heuresSup,
			boolean contientForfaitJours,
			boolean contientHebdomadaire,
			BigDecimal hnForfait,
			List<LocalDate> joursHebdomadaires) {
	}

	public record ResultatPeriodeCollaborateur(
			List<JourCalcule> jours,
			List<TrancheHebdo> tranches,
			int joursTravailles,
			int joursFeries,
			int joursAbsence,
			BigDecimal totalHeuresPointees,
			BigDecimal totalHnBrut,
			BigDecimal heuresNormales,
			BigDecimal heuresSup,
			BigDecimal plafondMensuelRef,
			BigDecimal absenceHeures,
			BigDecimal heures100,
			long minutesNormales,
			long minutesHeuresSup,
			long minutesHeures100,
			String regimeCodePrincipal,
			String regimeLibellePrincipal,
			String observationRegimes,
			boolean purForfaitJours) {
	}

	/** Fraction exacte pour éviter tout arrondi intermédiaire sur les proratas (ex. 55/6 × 6 = 55). */
	private record Fraction(BigInteger num, BigInteger den) {
		static final Fraction ZERO = new Fraction(BigInteger.ZERO, BigInteger.ONE);

		static Fraction of(BigDecimal val, int diviseur) {
			BigDecimal scaled = val.multiply(CENT);
			BigInteger n = scaled.toBigIntegerExact();
			BigInteger d = BigInteger.valueOf(100L * diviseur);
			BigInteger gcd = n.gcd(d);
			return new Fraction(n.divide(gcd), d.divide(gcd));
		}

		Fraction add(Fraction other) {
			BigInteger n = this.num.multiply(other.den).add(other.num.multiply(this.den));
			BigInteger d = this.den.multiply(other.den);
			BigInteger gcd = n.gcd(d);
			return new Fraction(n.divide(gcd), d.divide(gcd));
		}

		BigDecimal toBigDecimal(int scale) {
			if (num.signum() == 0) {
				return BigDecimal.ZERO.setScale(scale, RoundingMode.HALF_UP);
			}
			return new BigDecimal(num).divide(new BigDecimal(den), scale, RoundingMode.HALF_UP);
		}
	}

	private final PresenceRegimeTravailRepository regimeRepository;
	private final PresenceCollaborateurRegimeRepository affectationRepository;

	public CalculHebdoRegimeService(
			PresenceRegimeTravailRepository regimeRepository,
			PresenceCollaborateurRegimeRepository affectationRepository) {
		this.regimeRepository = regimeRepository;
		this.affectationRepository = affectationRepository;
	}

	@Transactional(readOnly = true)
	public Map<UUID, ResultatPeriodeCollaborateur> calculerPourCollaborateurs(
			Collection<UUID> collaborateurIds,
			LocalDate du,
			LocalDate au,
			Map<UUID, Map<LocalDate, Long>> minutesParCollabJour,
			Set<LocalDate> joursFeries,
			Map<UUID, List<CongeApprouve>> congesParCollab,
			LocalDate aujourdhui) {
		if (collaborateurIds == null || collaborateurIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, PresenceRegimeTravail> regimesParId = regimeRepository.findAll().stream()
				.collect(Collectors.toMap(PresenceRegimeTravail::getId, r -> r));
		PresenceRegimeTravail regimeDefaut = regimesParId.values().stream()
				.filter(r -> r.isEstDefaut() && r.isActif())
				.findFirst()
				.orElseGet(() -> regimeFallback());

		Map<UUID, List<PresenceCollaborateurRegime>> affsParCollab = new HashMap<>();
		for (PresenceCollaborateurRegime aff : affectationRepository.findAffectationsSurPeriode(collaborateurIds, du, au)) {
			affsParCollab.computeIfAbsent(aff.getCollaborateurId(), k -> new ArrayList<>()).add(aff);
		}

		Map<UUID, ResultatPeriodeCollaborateur> resultats = new LinkedHashMap<>();
		for (UUID collabId : collaborateurIds) {
			ResultatPeriodeCollaborateur res = calculerCollaborateur(
					du,
					au,
					minutesParCollabJour.getOrDefault(collabId, Map.of()),
					joursFeries != null ? joursFeries : Set.of(),
					congesParCollab.getOrDefault(collabId, List.of()),
					affsParCollab.getOrDefault(collabId, List.of()),
					regimesParId,
					regimeDefaut,
					aujourdhui);
			resultats.put(collabId, res);
		}
		return resultats;
	}

	/**
	 * Calcul pur pour un collaborateur sur {@code [du, au]} (testable sans base de données).
	 */
	public ResultatPeriodeCollaborateur calculerCollaborateur(
			LocalDate du,
			LocalDate au,
			Map<LocalDate, Long> minutesParJour,
			Set<LocalDate> joursFeries,
			List<CongeApprouve> conges,
			List<PresenceCollaborateurRegime> affectationsCollab,
			Map<UUID, PresenceRegimeTravail> regimesParId,
			PresenceRegimeTravail regimeDefaut,
			LocalDate aujourdhui) {

		List<PresenceCollaborateurRegime> affsTriees = affectationsCollab == null
				? List.of()
				: affectationsCollab.stream()
						.sorted(Comparator.comparing(PresenceCollaborateurRegime::getDateDebut))
						.toList();

		// Étape 1 & 2 : qualification de chaque jour d dans [du, au]
		List<JourCalcule> jours = new ArrayList<>();
		int nbJoursTravailles = 0;
		int nbJoursFeries = 0;
		int nbJoursAbsence = 0;
		BigDecimal totalPointees = BigDecimal.ZERO;
		BigDecimal totalHnBrut = BigDecimal.ZERO;

		Map<UUID, Integer> joursParRegime = new LinkedHashMap<>();
		List<SegmentRegime> segments = new ArrayList<>();

		for (LocalDate d = du; !d.isAfter(au); d = d.plusDays(1)) {
			PresenceRegimeTravail regime = regimeAuJour(d, affsTriees, regimesParId, regimeDefaut);
			joursParRegime.merge(regime.getId(), 1, Integer::sum);
			if (segments.isEmpty() || !segments.get(segments.size() - 1).regime().getId().equals(regime.getId())) {
				segments.add(new SegmentRegime(regime, d, d));
			} else {
				SegmentRegime dernier = segments.get(segments.size() - 1);
				segments.set(segments.size() - 1, new SegmentRegime(regime, dernier.debut(), d));
			}

			long min = minutesParJour != null ? minutesParJour.getOrDefault(d, 0L) : 0L;
			BigDecimal hPointees = min > 0
					? BigDecimal.valueOf(min).divide(SOIXANTE, 4, RoundingMode.HALF_UP)
					: BigDecimal.ZERO;
			BigDecimal hCreditees = BigDecimal.ZERO;
			boolean jourOuvre = regime.joursOuvresSet().contains(d.getDayOfWeek());
			boolean compteJourTravaille = false;
			StatutJourPresence statut;

			if (min > 0) {
				statut = StatutJourPresence.TRAVAILLE;
				BigDecimal seuil = regime.getSeuilJourTravailleHeures() != null
						? regime.getSeuilJourTravailleHeures()
						: new BigDecimal("6.00");
				if (hPointees.compareTo(seuil) > 0) {
					nbJoursTravailles++;
					compteJourTravaille = true;
				}
			} else if (estEnConge(d, conges)) {
				statut = StatutJourPresence.CONGE;
				if (jourOuvre) {
					hCreditees = regime.getHeuresJourReference();
				}
			} else if (joursFeries != null && joursFeries.contains(d)) {
				statut = StatutJourPresence.JOUR_FERIE;
				nbJoursFeries++;
				if (jourOuvre) {
					hCreditees = regime.getHeuresJourReference();
				}
			} else if (!jourOuvre) {
				statut = StatutJourPresence.REPOS;
			} else if (aujourdhui != null && d.isAfter(aujourdhui)) {
				statut = StatutJourPresence.FUTUR;
			} else {
				statut = StatutJourPresence.ABSENCE;
				nbJoursAbsence++;
			}

			BigDecimal hTotales = hPointees.add(hCreditees);
			totalPointees = totalPointees.add(hPointees);
			totalHnBrut = totalHnBrut.add(hTotales);
			jours.add(new JourCalcule(d, statut, regime, hPointees, hCreditees, hTotales, compteJourTravaille));
		}

		// Étape 3 : découpage en semaines civiles (Lundi -> Dimanche) dans [du, au]
		boolean purForfaitJours = !jours.isEmpty()
				&& jours.stream().allMatch(j -> j.regime().getModeCalcul() == ModeCalculRegime.FORFAIT_JOURS);
		boolean contientForfait = jours.stream()
				.anyMatch(j -> j.regime().getModeCalcul() == ModeCalculRegime.FORFAIT_JOURS);

		List<TrancheHebdo> tranches = new ArrayList<>();
		BigDecimal sommeHn = BigDecimal.ZERO;
		BigDecimal sommeHs = BigDecimal.ZERO;

		LocalDate curseur = du;
		while (!curseur.isAfter(au)) {
			int joursJusquaDimanche = DayOfWeek.SUNDAY.getValue() - curseur.getDayOfWeek().getValue();
			LocalDate finSemaine = curseur.plusDays(joursJusquaDimanche);
			if (finSemaine.isAfter(au)) {
				finSemaine = au;
			}

			LocalDate sDebut = curseur;
			LocalDate sFin = finSemaine;
			List<JourCalcule> joursSemaine = jours.stream()
					.filter(j -> !j.date().isBefore(sDebut) && !j.date().isAfter(sFin))
					.toList();

			TrancheHebdo tranche = calculerTranche(sDebut, sFin, joursSemaine);
			tranches.add(tranche);
			sommeHn = sommeHn.add(tranche.heuresNormales());
			sommeHs = sommeHs.add(tranche.heuresSup());

			curseur = finSemaine.plusDays(1);
		}

		// Étape 4 : synthèse
		boolean cycleMensuelComplet = estCycleMensuelComplet(du, au);
		PresenceRegimeTravail regimeMajoritaire = determinerRegimeMajoritaire(joursParRegime, regimesParId, regimeDefaut);
		PresenceRegimeTravail dernierRegime = jours.isEmpty() ? regimeDefaut : jours.get(jours.size() - 1).regime();
		BigDecimal plafondMensuelRef = regimeMajoritaire.getPlafondMensuelHeures() != null
				? regimeMajoritaire.getPlafondMensuelHeures()
				: PLAFOND_DEFAUT;

		BigDecimal hnFinal;
		BigDecimal hsFinal;
		BigDecimal absenceHeures;
		BigDecimal heures100;

		if (purForfaitJours && cycleMensuelComplet) {
			PresenceRegimeTravail rf = regimeMajoritaire;
			int forfaitJours = rf.getForfaitJoursMensuel() != null ? rf.getForfaitJoursMensuel() : 26;
			BigDecimal baseForfaitaire = BigDecimal.valueOf(forfaitJours).multiply(rf.getHeuresJourReference());
			absenceHeures = BigDecimal.valueOf(nbJoursAbsence).multiply(rf.getHeuresJourReference());
			hnFinal = baseForfaitaire.subtract(absenceHeures).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
			hsFinal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
			heures100 = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
			plafondMensuelRef = baseForfaitaire.setScale(2, RoundingMode.HALF_UP);
		} else if (purForfaitJours) {
			hnFinal = sommeHn.setScale(2, RoundingMode.HALF_UP);
			hsFinal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
			heures100 = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
			absenceHeures = BigDecimal.valueOf(nbJoursAbsence)
					.multiply(regimeMajoritaire.getHeuresJourReference())
					.setScale(2, RoundingMode.HALF_UP);
		} else {
			hnFinal = sommeHn.setScale(2, RoundingMode.HALF_UP);
			hsFinal = sommeHs.setScale(2, RoundingMode.HALF_UP);
			absenceHeures = plafondMensuelRef.subtract(hnFinal).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
			heures100 = !contientForfait && cycleMensuelComplet && hnFinal.compareTo(plafondMensuelRef) > 0
					? hnFinal.subtract(plafondMensuelRef).setScale(2, RoundingMode.HALF_UP)
					: BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
		}

		BigDecimal totalBrutArrondi = totalHnBrut.setScale(2, RoundingMode.HALF_UP);
		BigDecimal totalPointeesArrondi = totalPointees.setScale(2, RoundingMode.HALF_UP);

		long minutesNormales = hnFinal.multiply(SOIXANTE).setScale(0, RoundingMode.HALF_UP).longValue();
		long minutesHs = hsFinal.multiply(SOIXANTE).setScale(0, RoundingMode.HALF_UP).longValue();
		long minutes100 = heures100.multiply(SOIXANTE).setScale(0, RoundingMode.HALF_UP).longValue();

		Set<UUID> distinctRegimes = new LinkedHashSet<>(joursParRegime.keySet());
		String codePrincipal = distinctRegimes.size() > 1 ? "Multiple" : dernierRegime.getCode();
		String libellePrincipal = dernierRegime.getLibelle();
		String observation = construireObservation(segments);

		return new ResultatPeriodeCollaborateur(
				jours,
				tranches,
				nbJoursTravailles,
				nbJoursFeries,
				nbJoursAbsence,
				totalPointeesArrondi,
				totalBrutArrondi,
				hnFinal,
				hsFinal,
				plafondMensuelRef,
				absenceHeures,
				heures100,
				minutesNormales,
				minutesHs,
				minutes100,
				codePrincipal,
				libellePrincipal,
				observation,
				purForfaitJours);
	}

	private TrancheHebdo calculerTranche(LocalDate debut, LocalDate fin, List<JourCalcule> joursSemaine) {
		Fraction plafondHebdoFrac = Fraction.ZERO;
		BigDecimal pointeesHebdo = BigDecimal.ZERO;
		BigDecimal totalHebdo = BigDecimal.ZERO;
		boolean tousGenereHs = true;

		BigDecimal hnForfait = BigDecimal.ZERO;
		boolean contientForfait = false;
		boolean contientHebdo = false;
		List<LocalDate> joursHebdo = new ArrayList<>();

		for (JourCalcule jc : joursSemaine) {
			PresenceRegimeTravail r = jc.regime();
			boolean jourOuvre = r.joursOuvresSet().contains(jc.date().getDayOfWeek());
			if (r.getModeCalcul() == ModeCalculRegime.FORFAIT_JOURS) {
				contientForfait = true;
				if (jourOuvre && jc.statut() != StatutJourPresence.ABSENCE && jc.statut() != StatutJourPresence.FUTUR) {
					hnForfait = hnForfait.add(r.getHeuresJourReference());
				}
			} else {
				contientHebdo = true;
				joursHebdo.add(jc.date());
				if (jourOuvre) {
					int nbJoursOuvres = Math.max(1, r.joursOuvresSet().size());
					plafondHebdoFrac = plafondHebdoFrac.add(Fraction.of(r.getHeuresHebdomadaires(), nbJoursOuvres));
				}
				if (!r.isGenereHeuresSup()) {
					tousGenereHs = false;
				}
				pointeesHebdo = pointeesHebdo.add(jc.heuresPointees());
				totalHebdo = totalHebdo.add(jc.heuresTotales());
			}
		}

		BigDecimal plafondHebdo = plafondHebdoFrac.toBigDecimal(2);
		BigDecimal hnHebdo;
		BigDecimal hsHebdo;
		if (tousGenereHs && pointeesHebdo.compareTo(BigDecimal.ZERO) > 0) {
			hnHebdo = totalHebdo.min(plafondHebdo);
			hsHebdo = totalHebdo.subtract(plafondHebdo).max(BigDecimal.ZERO);
		} else {
			hnHebdo = totalHebdo.min(plafondHebdo);
			hsHebdo = BigDecimal.ZERO;
		}

		BigDecimal hnForfaitArrondi = hnForfait.setScale(2, RoundingMode.HALF_UP);
		return new TrancheHebdo(
				debut,
				fin,
				plafondHebdo,
				hnHebdo.add(hnForfait).setScale(2, RoundingMode.HALF_UP),
				hsHebdo.setScale(2, RoundingMode.HALF_UP),
				contientForfait,
				contientHebdo,
				hnForfaitArrondi,
				List.copyOf(joursHebdo));
	}

	/** Retourne {@code true} uniquement pour un cycle mensuel complet {@code 27/(M-1) -> 26/M}. */
	public static boolean estCycleMensuelComplet(LocalDate du, LocalDate au) {
		return du != null && au != null
				&& du.getDayOfMonth() == 27
				&& au.getDayOfMonth() == 26
				&& YearMonth.from(du).plusMonths(1).equals(YearMonth.from(au));
	}

	private static PresenceRegimeTravail regimeAuJour(
			LocalDate d,
			List<PresenceCollaborateurRegime> affsTriees,
			Map<UUID, PresenceRegimeTravail> regimesParId,
			PresenceRegimeTravail regimeDefaut) {
		for (PresenceCollaborateurRegime aff : affsTriees) {
			if (!aff.getDateDebut().isAfter(d) && (aff.getDateFin() == null || !aff.getDateFin().isBefore(d))) {
				PresenceRegimeTravail r = regimesParId.get(aff.getRegimeId());
				if (r != null) {
					return r;
				}
			}
		}
		return regimeDefaut;
	}

	private static PresenceRegimeTravail determinerRegimeMajoritaire(
			Map<UUID, Integer> joursParRegime,
			Map<UUID, PresenceRegimeTravail> regimesParId,
			PresenceRegimeTravail regimeDefaut) {
		UUID bestId = null;
		int bestCount = -1;
		for (Map.Entry<UUID, Integer> e : joursParRegime.entrySet()) {
			if (e.getValue() > bestCount) {
				bestCount = e.getValue();
				bestId = e.getKey();
			}
		}
		if (bestId != null && regimesParId.containsKey(bestId)) {
			return regimesParId.get(bestId);
		}
		return regimeDefaut;
	}

	private static String construireObservation(List<SegmentRegime> segments) {
		if (segments.isEmpty()) {
			return "";
		}
		if (segments.size() == 1) {
			PresenceRegimeTravail r = segments.get(0).regime();
			return r.isEstDefaut() ? "" : r.getLibelle();
		}
		return "Régimes: " + segments.stream()
				.map(s -> s.regime().getCode() + " (" + s.debut().format(FORMAT_COURT) + "-" + s.fin().format(FORMAT_COURT) + ")")
				.collect(Collectors.joining(", "));
	}

	private static boolean estEnConge(LocalDate date, List<CongeApprouve> conges) {
		if (conges == null || conges.isEmpty()) {
			return false;
		}
		for (CongeApprouve c : conges) {
			if (c.dateDebut() != null && c.dateFin() != null
					&& !date.isBefore(c.dateDebut()) && !date.isAfter(c.dateFin())) {
				return true;
			}
		}
		return false;
	}

	private static PresenceRegimeTravail regimeFallback() {
		PresenceRegimeTravail r = new PresenceRegimeTravail();
		r.setId(new UUID(0L, 72L));
		r.setCode("REGIME_48H");
		r.setLibelle("Régime 48 h / semaine");
		r.setModeCalcul(ModeCalculRegime.HEBDOMADAIRE);
		r.setHeuresHebdomadaires(new BigDecimal("48.00"));
		r.setHeuresJourReference(new BigDecimal("8.00"));
		r.setPlafondMensuelHeures(new BigDecimal("208.00"));
		r.setSeuilJourTravailleHeures(new BigDecimal("6.00"));
		r.setJoursOuvres("LUN,MAR,MER,JEU,VEN,SAM");
		r.setGenereHeuresSup(true);
		r.setEstDefaut(true);
		r.setActif(true);
		return r;
	}

	private record SegmentRegime(PresenceRegimeTravail regime, LocalDate debut, LocalDate fin) {
	}
}
