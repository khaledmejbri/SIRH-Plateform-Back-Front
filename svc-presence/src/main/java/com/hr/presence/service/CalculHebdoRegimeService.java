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
		JOUR_FERIE_EXCLU,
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
			boolean compteJourTravaille,
			String texteCelluleExcel,
			Boolean genereHeuresSupEffectif,
			BigDecimal seuilJourTravailleEffectif,
			boolean inclureJfDansJoursTravaillesEffectif,
			boolean inclureCongeDansJoursTravaillesEffectif) {

		/** Constructeur rétro-compatible à 7 arguments (sans surcharge de politique dynamique). */
		public JourCalcule(
				LocalDate date,
				StatutJourPresence statut,
				PresenceRegimeTravail regime,
				BigDecimal heuresPointees,
				BigDecimal heuresCreditees,
				BigDecimal heuresTotales,
				boolean compteJourTravaille) {
			this(date, statut, regime, heuresPointees, heuresCreditees, heuresTotales,
					compteJourTravaille, null, null, null, false, false);
		}

		/** Constructeur rétro-compatible à 10 arguments (D-P43). */
		public JourCalcule(
				LocalDate date,
				StatutJourPresence statut,
				PresenceRegimeTravail regime,
				BigDecimal heuresPointees,
				BigDecimal heuresCreditees,
				BigDecimal heuresTotales,
				boolean compteJourTravaille,
				String texteCelluleExcel,
				Boolean genereHeuresSupEffectif,
				BigDecimal seuilJourTravailleEffectif) {
			this(date, statut, regime, heuresPointees, heuresCreditees, heuresTotales,
					compteJourTravaille, texteCelluleExcel, genereHeuresSupEffectif, seuilJourTravailleEffectif,
					false, false);
		}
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
			boolean purForfaitJours,
			int jfOuvresCreditesNonAffiches) {

		/** Constructeur rétro-compatible à 19 arguments. */
		public ResultatPeriodeCollaborateur(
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
			this(jours, tranches, joursTravailles, joursFeries, joursAbsence,
					totalHeuresPointees, totalHnBrut, heuresNormales, heuresSup, plafondMensuelRef,
					absenceHeures, heures100, minutesNormales, minutesHeuresSup, minutesHeures100,
					regimeCodePrincipal, regimeLibellePrincipal, observationRegimes, purForfaitJours, 0);
		}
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
		return calculerPourCollaborateurs(
				collaborateurIds, du, au, minutesParCollabJour, joursFeries, congesParCollab, aujourdhui, Map.of());
	}

	@Transactional(readOnly = true)
	public Map<UUID, ResultatPeriodeCollaborateur> calculerPourCollaborateurs(
			Collection<UUID> collaborateurIds,
			LocalDate du,
			LocalDate au,
			Map<UUID, Map<LocalDate, Long>> minutesParCollabJour,
			Set<LocalDate> joursFeries,
			Map<UUID, List<CongeApprouve>> congesParCollab,
			LocalDate aujourdhui,
			Map<String, PolitiqueTempsTravail> politiques) {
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
					collabId,
					du,
					au,
					minutesParCollabJour.getOrDefault(collabId, Map.of()),
					joursFeries != null ? joursFeries : Set.of(),
					congesParCollab.getOrDefault(collabId, List.of()),
					affsParCollab.getOrDefault(collabId, List.of()),
					regimesParId,
					regimeDefaut,
					aujourdhui,
					politiques);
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
		return calculerCollaborateur(
				null, du, au, minutesParJour, joursFeries, conges,
				affectationsCollab, regimesParId, regimeDefaut, aujourdhui, Map.of());
	}

	/**
	 * Calcul pur pour un collaborateur sur {@code [du, au]} avec politiques dynamiques {@code TEMPS_TRAVAIL} (D-P43).
	 */
	public ResultatPeriodeCollaborateur calculerCollaborateur(
			UUID collaborateurId,
			LocalDate du,
			LocalDate au,
			Map<LocalDate, Long> minutesParJour,
			Set<LocalDate> joursFeries,
			List<CongeApprouve> conges,
			List<PresenceCollaborateurRegime> affectationsCollab,
			Map<UUID, PresenceRegimeTravail> regimesParId,
			PresenceRegimeTravail regimeDefaut,
			LocalDate aujourdhui,
			Map<String, PolitiqueTempsTravail> politiques) {

		List<PresenceCollaborateurRegime> affsTriees = affectationsCollab == null
				? List.of()
				: affectationsCollab.stream()
						.sorted(Comparator.comparing(PresenceCollaborateurRegime::getDateDebut))
						.toList();

		// Étape 1 & 2 : qualification de chaque jour d dans [du, au]
		List<JourCalcule> jours = new ArrayList<>();
		int nbJoursTravailles = 0;
		int nbJoursFeries = 0;
		int nbJoursFeriesNonCredites = 0;
		int nbJfOuvresCreditesNonAffiches = 0;
		int nbJoursAbsence = 0;
		BigDecimal totalPointees = BigDecimal.ZERO;
		BigDecimal totalHnBrut = BigDecimal.ZERO;

		Map<UUID, Integer> joursParRegime = new LinkedHashMap<>();
		List<SegmentRegime> segments = new ArrayList<>();
		Set<String> observationsPolitiques = new LinkedHashSet<>();

		for (LocalDate d = du; !d.isAfter(au); d = d.plusDays(1)) {
			PresenceRegimeTravail regime = regimeAuJour(d, affsTriees, regimesParId, regimeDefaut);
			PolitiqueTempsTravail pol = politiquePour(politiques, collaborateurId, regime.getCode());
			if (pol.observationExcel() != null && !pol.observationExcel().isBlank()) {
				observationsPolitiques.add(pol.observationExcel());
			}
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
			BigDecimal seuilEffectif = pol.seuilJourTravailleHeures() != null
					? pol.seuilJourTravailleHeures()
					: (regime.getSeuilJourTravailleHeures() != null
							? regime.getSeuilJourTravailleHeures()
							: new BigDecimal("6.00"));
			boolean genereHsEffectif = pol.genererHeuresSup() != null
					? pol.genererHeuresSup()
					: regime.isGenereHeuresSup();
			String texteCelluleExcel = null;
			StatutJourPresence statut;

			if (min > 0) {
				// D-P44 : arrondi journalier avant comparaison au seuil et accumulation
				hPointees = PolitiqueTempsTravail.arrondirHeures(hPointees, pol.modeArrondiHeuresJour());
				statut = StatutJourPresence.TRAVAILLE;
				if (hPointees.compareTo(seuilEffectif) > 0) {
					nbJoursTravailles++;
					compteJourTravaille = true;
				}
			} else if (estEnConge(d, conges)) {
				statut = StatutJourPresence.CONGE;
				if (jourOuvre) {
					hCreditees = regime.getHeuresJourReference();
					if (pol.inclureCongeDansJoursTravailles()) {
						nbJoursTravailles++;
						compteJourTravaille = true;
					}
				}
			} else if (!jourOuvre) {
				// Q1 / D-P44 : un jour férié tombant un jour non ouvré (ex. dimanche) reste REPOS ("RH")
				statut = StatutJourPresence.REPOS;
			} else if (joursFeries != null && joursFeries.contains(d)) {
				if (!pol.comptabiliserJourFerie()) {
					hCreditees = BigDecimal.ZERO;
					if ("A".equals(pol.valeurCelluleJfExclu())) {
						statut = StatutJourPresence.ABSENCE;
						nbJoursAbsence++;
					} else {
						statut = StatutJourPresence.JOUR_FERIE_EXCLU;
						texteCelluleExcel = pol.texteCelluleJfExclu();
						nbJoursFeriesNonCredites++;
					}
				} else if (!pol.exporterJourFerieExcel()) {
					hCreditees = regime.getHeuresJourReference();
					statut = StatutJourPresence.JOUR_FERIE_EXCLU;
					texteCelluleExcel = pol.texteCelluleJfExclu();
					if (pol.inclureJfDansJoursTravailles()) {
						nbJoursTravailles++;
						compteJourTravaille = true;
						nbJfOuvresCreditesNonAffiches++;
					}
				} else {
					statut = StatutJourPresence.JOUR_FERIE;
					nbJoursFeries++;
					hCreditees = regime.getHeuresJourReference();
					if (pol.inclureJfDansJoursTravailles()) {
						nbJoursTravailles++;
						compteJourTravaille = true;
					}
				}
			} else if (aujourdhui != null && d.isAfter(aujourdhui)) {
				statut = StatutJourPresence.FUTUR;
			} else {
				statut = StatutJourPresence.ABSENCE;
				nbJoursAbsence++;
			}

			BigDecimal hTotales = hPointees.add(hCreditees);
			totalPointees = totalPointees.add(hPointees);
			totalHnBrut = totalHnBrut.add(hTotales);
			jours.add(new JourCalcule(
					d, statut, regime, hPointees, hCreditees, hTotales,
					compteJourTravaille, texteCelluleExcel, genereHsEffectif, seuilEffectif,
					pol.inclureJfDansJoursTravailles(), pol.inclureCongeDansJoursTravailles()));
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
		PolitiqueTempsTravail polMajoritaire = politiquePour(politiques, collaborateurId, regimeMajoritaire.getCode());
		BigDecimal plafondMensuelRef = polMajoritaire.plafondMensuelHeures() != null
				? polMajoritaire.plafondMensuelHeures()
				: (regimeMajoritaire.getPlafondMensuelHeures() != null
						? regimeMajoritaire.getPlafondMensuelHeures()
						: PLAFOND_DEFAUT);

		BigDecimal hnFinal;
		BigDecimal hsFinal;
		BigDecimal absenceHeures;
		BigDecimal heures100;

		if (purForfaitJours && cycleMensuelComplet) {
			PresenceRegimeTravail rf = regimeMajoritaire;
			int forfaitJours = rf.getForfaitJoursMensuel() != null ? rf.getForfaitJoursMensuel() : 26;
			BigDecimal baseForfaitaire = polMajoritaire.plafondMensuelHeures() != null
					? polMajoritaire.plafondMensuelHeures()
					: BigDecimal.valueOf(forfaitJours).multiply(rf.getHeuresJourReference());
			absenceHeures = BigDecimal.valueOf(nbJoursAbsence).multiply(rf.getHeuresJourReference());
			BigDecimal minorationJfNonCredites = BigDecimal.valueOf(nbJoursFeriesNonCredites)
					.multiply(rf.getHeuresJourReference());
			hnFinal = baseForfaitaire.subtract(absenceHeures).subtract(minorationJfNonCredites)
					.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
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
		String observation = construireObservation(segments, observationsPolitiques);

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
				purForfaitJours,
				nbJfOuvresCreditesNonAffiches);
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
				boolean jfExcluNonCredite = jc.statut() == StatutJourPresence.JOUR_FERIE_EXCLU
						&& jc.heuresCreditees().compareTo(BigDecimal.ZERO) == 0
						&& jc.heuresPointees().compareTo(BigDecimal.ZERO) == 0;
				if (jourOuvre && jc.statut() != StatutJourPresence.ABSENCE
						&& jc.statut() != StatutJourPresence.FUTUR
						&& !jfExcluNonCredite) {
					hnForfait = hnForfait.add(r.getHeuresJourReference());
				}
			} else {
				contientHebdo = true;
				joursHebdo.add(jc.date());
				if (jourOuvre) {
					int nbJoursOuvres = Math.max(1, r.joursOuvresSet().size());
					plafondHebdoFrac = plafondHebdoFrac.add(Fraction.of(r.getHeuresHebdomadaires(), nbJoursOuvres));
				}
				boolean genereHs = jc.genereHeuresSupEffectif() != null
						? jc.genereHeuresSupEffectif()
						: r.isGenereHeuresSup();
				if (!genereHs) {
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

	/** Retourne {@code true} uniquement pour un mois civil complet {@code 1er/M -> dernier/M}. */
	public static boolean estCycleMensuelComplet(LocalDate du, LocalDate au) {
		return du != null && au != null
				&& du.getDayOfMonth() == 1
				&& au.equals(YearMonth.from(du).atEndOfMonth());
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

	private static PolitiqueTempsTravail politiquePour(
			Map<String, PolitiqueTempsTravail> politiques, UUID collabId, String regimeCode) {
		if (politiques == null || politiques.isEmpty() || collabId == null) {
			return PolitiqueTempsTravail.STANDARD;
		}
		PolitiqueTempsTravail pol = politiques.get(PolitiqueTempsTravail.cle(collabId, regimeCode));
		return pol != null ? pol : PolitiqueTempsTravail.STANDARD;
	}

	private static String construireObservation(List<SegmentRegime> segments, Set<String> observationsPolitiques) {
		Set<String> parties = new LinkedHashSet<>();
		if (!segments.isEmpty()) {
			if (segments.size() == 1) {
				PresenceRegimeTravail r = segments.get(0).regime();
				if (!r.isEstDefaut() && r.getLibelle() != null && !r.getLibelle().isBlank()) {
					parties.add(r.getLibelle().trim());
				}
			} else {
				parties.add("Régimes: " + segments.stream()
						.map(s -> s.regime().getCode() + " (" + s.debut().format(FORMAT_COURT) + "-" + s.fin().format(FORMAT_COURT) + ")")
						.collect(Collectors.joining(", ")));
			}
		}
		if (observationsPolitiques != null) {
			for (String obs : observationsPolitiques) {
				if (obs != null && !obs.isBlank()) {
					parties.add(obs.trim());
				}
			}
		}
		return parties.isEmpty() ? "" : String.join(" · ", parties);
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
