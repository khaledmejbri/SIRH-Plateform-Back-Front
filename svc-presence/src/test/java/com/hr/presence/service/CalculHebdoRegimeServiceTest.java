package com.hr.presence.service;

import com.hr.presence.client.ReferentielClient.CongeApprouve;
import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.entity.PresenceCollaborateurRegime;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.service.CalculHebdoRegimeService.ResultatPeriodeCollaborateur;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CalculHebdoRegimeServiceTest {

	private final CalculHebdoRegimeService service = new CalculHebdoRegimeService(null, null);

	private static PresenceRegimeTravail regimeHebdo(String code, String heures, String joursOuvres, String hJour, String plafond) {
		PresenceRegimeTravail r = new PresenceRegimeTravail();
		r.setId(UUID.nameUUIDFromBytes(code.getBytes()));
		r.setCode(code);
		r.setLibelle(code);
		r.setModeCalcul(ModeCalculRegime.HEBDOMADAIRE);
		r.setHeuresHebdomadaires(new BigDecimal(heures));
		r.setHeuresJourReference(new BigDecimal(hJour));
		r.setPlafondMensuelHeures(new BigDecimal(plafond));
		r.setSeuilJourTravailleHeures(new BigDecimal("6.00"));
		r.setJoursOuvres(joursOuvres);
		r.setGenereHeuresSup(true);
		r.setEstDefaut("REGIME_48H".equals(code));
		r.setActif(true);
		return r;
	}

	private static PresenceRegimeTravail regimeForfait(String code, int jours, String hJour) {
		PresenceRegimeTravail r = new PresenceRegimeTravail();
		r.setId(UUID.nameUUIDFromBytes(code.getBytes()));
		r.setCode(code);
		r.setLibelle(code);
		r.setModeCalcul(ModeCalculRegime.FORFAIT_JOURS);
		r.setForfaitJoursMensuel(jours);
		r.setHeuresJourReference(new BigDecimal(hJour));
		r.setPlafondMensuelHeures(new BigDecimal("208.00"));
		r.setSeuilJourTravailleHeures(new BigDecimal("6.00"));
		r.setJoursOuvres("LUN,MAR,MER,JEU,VEN,SAM");
		r.setGenereHeuresSup(false);
		r.setEstDefaut(false);
		r.setActif(true);
		return r;
	}

	private static PresenceCollaborateurRegime aff(UUID collabId, PresenceRegimeTravail r, LocalDate debut, LocalDate fin) {
		PresenceCollaborateurRegime a = new PresenceCollaborateurRegime();
		a.setId(UUID.randomUUID());
		a.setCollaborateurId(collabId);
		a.setRegimeId(r.getId());
		a.setDateDebut(debut);
		a.setDateFin(fin);
		return a;
	}

	@Test
	void exemplesClient1a1b1c_5x10h_sur40h48h60h() {
		LocalDate lun = LocalDate.of(2026, 11, 2);
		LocalDate dim = LocalDate.of(2026, 11, 8);
		Map<LocalDate, Long> minutes = new HashMap<>();
		for (int i = 0; i < 5; i++) {
			minutes.put(lun.plusDays(i), 600L); // 10h
		}

		PresenceRegimeTravail r40 = regimeHebdo("REGIME_40H", "40.00", "LUN,MAR,MER,JEU,VEN", "8.00", "173.33");
		PresenceRegimeTravail r48 = regimeHebdo("REGIME_48H", "48.00", "LUN,MAR,MER,JEU,VEN,SAM", "8.00", "208.00");
		PresenceRegimeTravail r60 = regimeHebdo("REGIME_60H", "60.00", "LUN,MAR,MER,JEU,VEN,SAM", "10.00", "208.00");

		ResultatPeriodeCollaborateur res1a = service.calculerCollaborateur(
				lun, dim, minutes, Set.of(), List.of(), List.of(), Map.of(r40.getId(), r40), r40, dim);
		assertThat(res1a.heuresNormales()).isEqualByComparingTo("40.00");
		assertThat(res1a.heuresSup()).isEqualByComparingTo("10.00");

		ResultatPeriodeCollaborateur res1b = service.calculerCollaborateur(
				lun, dim, minutes, Set.of(), List.of(), List.of(), Map.of(r48.getId(), r48), r48, dim);
		assertThat(res1b.heuresNormales()).isEqualByComparingTo("48.00");
		assertThat(res1b.heuresSup()).isEqualByComparingTo("2.00");

		ResultatPeriodeCollaborateur res1c = service.calculerCollaborateur(
				lun, dim, minutes, Set.of(), List.of(), List.of(), Map.of(r60.getId(), r60), r60, dim);
		assertThat(res1c.heuresNormales()).isEqualByComparingTo("50.00");
		assertThat(res1c.heuresSup()).isEqualByComparingTo("0.00");
	}

	@Test
	void exempleClient2_4x10hPlus1Absence_regime40h_zeroHs() {
		LocalDate lun = LocalDate.of(2026, 11, 2);
		LocalDate dim = LocalDate.of(2026, 11, 8);
		Map<LocalDate, Long> minutes = new HashMap<>();
		for (int i = 0; i < 4; i++) {
			minutes.put(lun.plusDays(i), 600L);
		}
		PresenceRegimeTravail r40 = regimeHebdo("REGIME_40H", "40.00", "LUN,MAR,MER,JEU,VEN", "8.00", "173.33");
		ResultatPeriodeCollaborateur res = service.calculerCollaborateur(
				lun, dim, minutes, Set.of(), List.of(), List.of(), Map.of(r40.getId(), r40), r40, dim);

		assertThat(res.heuresNormales()).isEqualByComparingTo("40.00");
		assertThat(res.heuresSup()).isEqualByComparingTo("0.00");
		assertThat(res.joursAbsence()).isEqualTo(1);
	}

	@Test
	void cycleNovembre2026_31jours_plafondsPartielsEtHeure100() {
		LocalDate du = LocalDate.of(2026, 10, 27);
		LocalDate au = LocalDate.of(2026, 11, 26);

		PresenceRegimeTravail r48 = regimeHebdo("REGIME_48H", "48.00", "LUN,MAR,MER,JEU,VEN,SAM", "8.00", "208.00");
		PresenceRegimeTravail r60 = regimeHebdo("REGIME_60H", "60.00", "LUN,MAR,MER,JEU,VEN,SAM", "10.00", "208.00");

		Map<LocalDate, Long> min8h = new HashMap<>();
		Map<LocalDate, Long> min10h = new HashMap<>();
		for (LocalDate d = du; !d.isAfter(au); d = d.plusDays(1)) {
			if (d.getDayOfWeek() != java.time.DayOfWeek.SUNDAY) {
				min8h.put(d, 480L);
				min10h.put(d, 600L);
			}
		}

		ResultatPeriodeCollaborateur res48 = service.calculerCollaborateur(
				du, au, min8h, Set.of(), List.of(), List.of(), Map.of(r48.getId(), r48), r48, au);
		assertThat(res48.tranches()).extracting(t -> t.plafondHebdo().intValue())
				.containsExactly(40, 48, 48, 48, 32);
		assertThat(res48.heuresNormales()).isEqualByComparingTo("216.00");
		assertThat(res48.heuresSup()).isEqualByComparingTo("0.00");
		assertThat(res48.heures100()).isEqualByComparingTo("8.00");

		ResultatPeriodeCollaborateur res60 = service.calculerCollaborateur(
				du, au, min10h, Set.of(), List.of(), List.of(), Map.of(r60.getId(), r60), r60, au);
		assertThat(res60.tranches()).extracting(t -> t.plafondHebdo().intValue())
				.containsExactly(50, 60, 60, 60, 40);
		assertThat(res60.heuresNormales()).isEqualByComparingTo("270.00");
		assertThat(res60.heuresSup()).isEqualByComparingTo("0.00");
		assertThat(res60.heures100()).isEqualByComparingTo("62.00");
	}

	@Test
	void changementMiSemaine_48hLunMer_60hJeuSam_etProrata55hExact() {
		UUID collabId = UUID.randomUUID();
		LocalDate lun = LocalDate.of(2026, 11, 2);
		LocalDate dim = LocalDate.of(2026, 11, 8);

		PresenceRegimeTravail r48 = regimeHebdo("REGIME_48H", "48.00", "LUN,MAR,MER,JEU,VEN,SAM", "8.00", "208.00");
		PresenceRegimeTravail r60 = regimeHebdo("REGIME_60H", "60.00", "LUN,MAR,MER,JEU,VEN,SAM", "10.00", "208.00");
		PresenceRegimeTravail r55 = regimeHebdo("REGIME_55H", "55.00", "LUN,MAR,MER,JEU,VEN,SAM", "9.17", "208.00");

		Map<LocalDate, Long> minutes = new HashMap<>();
		for (int i = 0; i < 6; i++) {
			minutes.put(lun.plusDays(i), i < 3 ? 480L : 680L); // 3*8 + 3*11.33... -> total 58h? Let's do exact: 3*8=24 + 2*10 + 1*14 = 58h
		}
		minutes.put(lun.plusDays(3), 600L);
		minutes.put(lun.plusDays(4), 600L);
		minutes.put(lun.plusDays(5), 840L); // 14h -> 24 + 34 = 58h

		List<PresenceCollaborateurRegime> affs = List.of(
				aff(collabId, r48, lun, lun.plusDays(2)),
				aff(collabId, r60, lun.plusDays(3), dim));
		ResultatPeriodeCollaborateur resMixte = service.calculerCollaborateur(
				lun, dim, minutes, Set.of(), List.of(), affs,
				Map.of(r48.getId(), r48, r60.getId(), r60), r48, dim);

		assertThat(resMixte.tranches().get(0).plafondHebdo()).isEqualByComparingTo("54.00");
		assertThat(resMixte.heuresNormales()).isEqualByComparingTo("54.00");
		assertThat(resMixte.heuresSup()).isEqualByComparingTo("4.00");
		assertThat(resMixte.regimeCodePrincipal()).isEqualTo("Multiple");

		// Prorata exact 55h / 6j sur semaine complète = 55.00
		Map<LocalDate, Long> min56 = new HashMap<>();
		for (int i = 0; i < 6; i++) {
			min56.put(lun.plusDays(i), i == 0 ? 660L : 540L); // 11 + 5*9 = 56h
		}
		ResultatPeriodeCollaborateur res55 = service.calculerCollaborateur(
				lun, dim, min56, Set.of(), List.of(), List.of(), Map.of(r55.getId(), r55), r55, dim);
		assertThat(res55.tranches().get(0).plafondHebdo()).isEqualByComparingTo("55.00");
		assertThat(res55.heuresNormales()).isEqualByComparingTo("55.00");
		assertThat(res55.heuresSup()).isEqualByComparingTo("1.00");
	}

	@Test
	void forfaitJours26j_zeroHs_etMinorationAbsenceQ3A() {
		LocalDate du = LocalDate.of(2026, 10, 27);
		LocalDate au = LocalDate.of(2026, 11, 26);
		PresenceRegimeTravail cadre = regimeForfait("CADRE_26J", 26, "8.00");

		// 27 jours ouvrés travaillés à 10h = 270h -> toujours 208 HN, 0 HS, 0 Heure 100%
		Map<LocalDate, Long> min270 = new HashMap<>();
		for (LocalDate d = du; !d.isAfter(au); d = d.plusDays(1)) {
			if (d.getDayOfWeek() != java.time.DayOfWeek.SUNDAY) {
				min270.put(d, 600L);
			}
		}
		ResultatPeriodeCollaborateur resPlein = service.calculerCollaborateur(
				du, au, min270, Set.of(), List.of(), List.of(), Map.of(cadre.getId(), cadre), cadre, au);
		assertThat(resPlein.purForfaitJours()).isTrue();
		assertThat(resPlein.heuresNormales()).isEqualByComparingTo("208.00");
		assertThat(resPlein.heuresSup()).isEqualByComparingTo("0.00");
		assertThat(resPlein.heures100()).isEqualByComparingTo("0.00");
		assertThat(resPlein.absenceHeures()).isEqualByComparingTo("0.00");

		// Avec 2 jours d'absence non justifiée -> Absence = 16h, HN = 192h, HS = 0
		min270.remove(LocalDate.of(2026, 11, 2));
		min270.remove(LocalDate.of(2026, 11, 3));
		ResultatPeriodeCollaborateur resAbs = service.calculerCollaborateur(
				du, au, min270, Set.of(), List.of(), List.of(), Map.of(cadre.getId(), cadre), cadre, au);
		assertThat(resAbs.joursAbsence()).isEqualTo(2);
		assertThat(resAbs.absenceHeures()).isEqualByComparingTo("16.00");
		assertThat(resAbs.heuresNormales()).isEqualByComparingTo("192.00");
		assertThat(resAbs.heuresSup()).isEqualByComparingTo("0.00");
	}

	@Test
	void congesEtJoursFeriesQ2A_creditentHeuresNormalesSansGenererHs_etSeuilJourTravaille() {
		UUID collabId = UUID.randomUUID();
		LocalDate lun = LocalDate.of(2026, 11, 2);
		LocalDate dim = LocalDate.of(2026, 11, 8);
		PresenceRegimeTravail r40 = regimeHebdo("REGIME_40H", "40.00", "LUN,MAR,MER,JEU,VEN", "8.00", "173.33");

		// Lun = 10h, Mar = 10h, Mer = 10h, Jeu = Congé C (8h), Ven = JF (8h) -> 30 + 16 = 46h -> 40 HN + 6 HS
		Map<LocalDate, Long> minutes = new HashMap<>();
		minutes.put(lun, 600L);
		minutes.put(lun.plusDays(1), 600L);
		minutes.put(lun.plusDays(2), 360L); // 6h pile -> ne compte PAS dans JOUR TRAVAILLE (> 6)
		minutes.put(lun.plusDays(5), 361L); // 6h01 (samedi) -> compte dans JOUR TRAVAILLE

		List<CongeApprouve> conges = List.of(new CongeApprouve(
				collabId, lun.plusDays(3), lun.plusDays(3), "ANNUEL", "JOURNEE_ENTIERE", "JOURNEE_ENTIERE"));
		Set<LocalDate> feries = Set.of(lun.plusDays(4));

		ResultatPeriodeCollaborateur res = service.calculerCollaborateur(
				lun, dim, minutes, feries, conges, List.of(), Map.of(r40.getId(), r40), r40, dim);

		assertThat(res.joursTravailles()).isEqualTo(3); // lun, mar, sam (pas mer 6h00)
		assertThat(res.joursFeries()).isEqualTo(1);
		assertThat(res.heuresNormales()).isEqualByComparingTo("40.00");
		assertThat(res.heuresSup()).isEqualByComparingTo("8.02");
	}

	@Test
	void forfaitJours26j_sousPeriode1JourEt7Jours_vsCycleMensuelComplet() {
		PresenceRegimeTravail cadre = regimeForfait("CADRE_26J", 26, "8.00");
		Map<UUID, PresenceRegimeTravail> regimes = Map.of(cadre.getId(), cadre);

		// 1 jour ouvré pointé 8h -> 8.00 HN (jamais 208.00), 0 HS, 0 Heure 100%
		LocalDate jour1 = LocalDate.of(2026, 11, 2);
		ResultatPeriodeCollaborateur res1j = service.calculerCollaborateur(
				jour1, jour1, Map.of(jour1, 480L), Set.of(), List.of(), List.of(), regimes, cadre, jour1);
		assertThat(res1j.heuresNormales()).isEqualByComparingTo("8.00");
		assertThat(res1j.heuresSup()).isEqualByComparingTo("0.00");
		assertThat(res1j.heures100()).isEqualByComparingTo("0.00");

		// 7 jours (Lun 02/11 -> Dim 08/11) : 6 jours ouvrés -> 48.00 HN, 0 HS
		LocalDate fin7j = LocalDate.of(2026, 11, 8);
		Map<LocalDate, Long> min7j = new HashMap<>();
		for (int i = 0; i < 6; i++) {
			min7j.put(jour1.plusDays(i), 600L);
		}
		ResultatPeriodeCollaborateur res7j = service.calculerCollaborateur(
				jour1, fin7j, min7j, Set.of(), List.of(), List.of(), regimes, cadre, fin7j);
		assertThat(res7j.heuresNormales()).isEqualByComparingTo("48.00");
		assertThat(res7j.heuresSup()).isEqualByComparingTo("0.00");
		assertThat(res7j.heures100()).isEqualByComparingTo("0.00");

		// Cycle mensuel complet 27/10 -> 26/11 : 208.00 HN sans absence
		LocalDate du = LocalDate.of(2026, 10, 27);
		LocalDate au = LocalDate.of(2026, 11, 26);
		Map<LocalDate, Long> minCycle = new HashMap<>();
		for (LocalDate d = du; !d.isAfter(au); d = d.plusDays(1)) {
			if (d.getDayOfWeek() != java.time.DayOfWeek.SUNDAY) {
				minCycle.put(d, 480L);
			}
		}
		ResultatPeriodeCollaborateur resCycle = service.calculerCollaborateur(
				du, au, minCycle, Set.of(), List.of(), List.of(), regimes, cadre, au);
		assertThat(resCycle.heuresNormales()).isEqualByComparingTo("208.00");
		assertThat(resCycle.heuresSup()).isEqualByComparingTo("0.00");
	}
}
