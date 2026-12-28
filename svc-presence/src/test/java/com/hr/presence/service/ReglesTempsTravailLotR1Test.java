package com.hr.presence.service;

import com.hr.presence.client.PresenceWorkflowMoteurClient;
import com.hr.presence.client.PresenceWorkflowMoteurClient.ContexteRegleTempsTravail;
import com.hr.presence.client.PresenceWorkflowMoteurClient.EvaluerLotReglesResponse;
import com.hr.presence.client.PresenceWorkflowMoteurClient.ResultatContexteRegle;
import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.Affectation;
import com.hr.presence.client.ReferentielClient.CalendrierPresence;
import com.hr.presence.client.ReferentielClient.CongeApprouve;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.domain.EtatJourHeuresSup;
import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.dto.TempsTravailDtos.LigneTempsTravail;
import com.hr.presence.entity.PresenceCollaborateurRegime;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceHeuresSupJourRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import com.hr.presence.service.CalculHebdoRegimeService.JourCalcule;
import com.hr.presence.service.CalculHebdoRegimeService.ResultatPeriodeCollaborateur;
import com.hr.presence.service.CalculHebdoRegimeService.StatutJourPresence;
import com.hr.presence.service.TempsTravailCalcul.JourTravail;
import com.hr.presence.service.TempsTravailService.LigneAvecJour;
import com.hr.presence.service.TempsTravailService.LigneDetaillee;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests Lot R1 (D-P44) sur {@code TEMPS_TRAVAIL} : scénario client 21 + 1 JF = 22,
 * arbitrage Q1 (JF tombant un dimanche reste RH), arrondi journalier, plafond mensuel,
 * inclusion congé et formules Excel Apache POI évaluées.
 */
class ReglesTempsTravailLotR1Test {

	@Test
	void politique_nouveauxChamps_retroCompatibiliteEtArrondis() {
		PolitiqueTempsTravail legacy = new PolitiqueTempsTravail(true, true, "VIDE", null, null, true, "obs");
		assertThat(legacy.inclureJfDansJoursTravailles()).isFalse();
		assertThat(legacy.inclureCongeDansJoursTravailles()).isFalse();
		assertThat(legacy.plafondMensuelHeures()).isNull();
		assertThat(legacy.modeArrondiHeuresJour()).isEqualTo("AUCUN");

		Map<String, Object> actions = new HashMap<>();
		actions.put("inclure_jf_dans_jours_travailles", true);
		actions.put("inclure_conge_dans_jours_travailles", "true");
		actions.put("plafond_mensuel_heures", "180");
		actions.put("mode_arrondi_heures_jour", "quart_heure_proche");
		PolitiqueTempsTravail parsed = PolitiqueTempsTravail.depuisActions(actions);
		assertThat(parsed.inclureJfDansJoursTravailles()).isTrue();
		assertThat(parsed.inclureCongeDansJoursTravailles()).isTrue();
		assertThat(parsed.plafondMensuelHeures()).isEqualByComparingTo("180");
		assertThat(parsed.modeArrondiHeuresJour()).isEqualTo("QUART_HEURE_PROCHE");

		// Bornes plafond 1..350
		assertThat(PolitiqueTempsTravail.depuisActions(Map.of("plafond_mensuel_heures", 0)).plafondMensuelHeures()).isNull();
		assertThat(PolitiqueTempsTravail.depuisActions(Map.of("plafond_mensuel_heures", 351)).plafondMensuelHeures()).isNull();

		// Arrondis
		assertThat(PolitiqueTempsTravail.arrondirHeures(new BigDecimal("8.30"), "AUCUN"))
				.isEqualByComparingTo("8.30");
		assertThat(PolitiqueTempsTravail.arrondirHeures(new BigDecimal("8.30"), "QUART_HEURE_INF"))
				.isEqualByComparingTo("8.25");
		assertThat(PolitiqueTempsTravail.arrondirHeures(new BigDecimal("8.30"), "QUART_HEURE_PROCHE"))
				.isEqualByComparingTo("8.25");
		assertThat(PolitiqueTempsTravail.arrondirHeures(new BigDecimal("8.40"), "QUART_HEURE_PROCHE"))
				.isEqualByComparingTo("8.50");
		assertThat(PolitiqueTempsTravail.arrondirHeures(new BigDecimal("8.375"), "QUART_HEURE_PROCHE"))
				.isEqualByComparingTo("8.50");
		assertThat(PolitiqueTempsTravail.arrondirHeures(new BigDecimal("8.75"), "DEMI_HEURE_INF"))
				.isEqualByComparingTo("8.50");
	}

	@Test
	void scenarioClient_21Plus1JfEgal22_forfait26jVsRegime48h_etQ1DimancheResteRh() throws Exception {
		PresenceRegimeTravailRepository regimeRepo = mock(PresenceRegimeTravailRepository.class);
		PresenceCollaborateurRegimeRepository affRepo = mock(PresenceCollaborateurRegimeRepository.class);
		PresenceWorkflowMoteurClient wfClient = mock(PresenceWorkflowMoteurClient.class);
		TempsTravailService ttService = mock(TempsTravailService.class);
		CalculHeuresSupService hsService = mock(CalculHeuresSupService.class);
		PresenceHeuresSupJourRepository hsRepo = mock(PresenceHeuresSupJourRepository.class);
		ReferentielClient refClient = mock(ReferentielClient.class);

		CalculHebdoRegimeService calcService = new CalculHebdoRegimeService(regimeRepo, affRepo);
		ReglesTempsTravailService reglesService = new ReglesTempsTravailService(wfClient, regimeRepo, affRepo);
		Clock clock = Clock.fixed(Instant.parse("2026-11-02T10:00:00Z"), ClockConfig.ZONE_TUNIS);

		TempsTravailExcelService excelService = new TempsTravailExcelService(
				ttService, hsService, hsRepo, refClient, clock, calcService);
		excelService.setReglesTempsTravailService(reglesService);

		PresenceRegimeTravail r48 = regime("REGIME_48H", ModeCalculRegime.HEBDOMADAIRE, "48.00", null, "8.00", true);
		PresenceRegimeTravail cadre = regime("CADRE_26J", ModeCalculRegime.FORFAIT_JOURS, null, 26, "8.00", false);
		when(regimeRepo.findAll()).thenReturn(List.of(r48, cadre));

		UUID collabCadre = UUID.randomUUID();
		UUID collab48h = UUID.randomUUID();
		UUID collab48hMasque = UUID.randomUUID();
		List<UUID> tous = List.of(collabCadre, collab48h, collab48hMasque);

		when(affRepo.findAffectationsSurPeriode(any(), any(), any())).thenReturn(List.of(
				aff(collabCadre, cadre, LocalDate.of(2026, 1, 1), null)));
		when(refClient.affectations(tous)).thenReturn(List.of(
				new Affectation(collabCadre, UUID.randomUUID(), "M-C", "Cadre", null, null, null),
				new Affectation(collab48h, UUID.randomUUID(), "M-48", "Ouvrier48", null, null, null),
				new Affectation(collab48hMasque, UUID.randomUUID(), "M-M", "Masque", null, null, null)));

		// Octobre 2026 : 15/10 (jeudi ouvré = JF) ET 18/10 (dimanche non ouvré = JF -> Q1 doit rester "RH" !)
		LocalDate jfOuvre = LocalDate.of(2026, 10, 15);
		LocalDate jfDimanche = LocalDate.of(2026, 10, 18);
		when(refClient.calendrierPresence(any(), any(), any())).thenReturn(new CalendrierPresence(
				List.of("LUN", "MAR", "MER", "JEU", "VEN", "SAM"), List.of(jfOuvre, jfDimanche), List.of()));

		// 21 jours ouvrés pointés à 8 h (les 21 premiers jours ouvrés hors 15/10)
		List<LigneAvecJour> lignes = new ArrayList<>();
		int ajoutes = 0;
		for (LocalDate d = LocalDate.of(2026, 10, 1); !d.isAfter(LocalDate.of(2026, 10, 31)) && ajoutes < 21; d = d.plusDays(1)) {
			if (d.getDayOfWeek() != DayOfWeek.SUNDAY && !d.equals(jfOuvre)) {
				lignes.add(ligne(collabCadre, d, 480));
				lignes.add(ligne(collab48h, d, 480));
				lignes.add(ligne(collab48hMasque, d, 480));
				ajoutes++;
			}
		}
		when(ttService.calculerAvecJours(any(), any(), any(), any())).thenReturn(lignes);

		Map<String, ResultatContexteRegle> resultats = new LinkedHashMap<>();
		resultats.put(PolitiqueTempsTravail.cle(collabCadre, "CADRE_26J"),
				resultat(true, true, "VIDE", true, false, null, "AUCUN"));
		resultats.put(PolitiqueTempsTravail.cle(collab48h, "REGIME_48H"),
				resultat(true, true, "VIDE", false, false, null, "AUCUN"));
		resultats.put(PolitiqueTempsTravail.cle(collab48hMasque, "REGIME_48H"),
				resultat(true, false, "VIDE", false, false, null, "AUCUN"));
		when(wfClient.evaluerLotReglesTempsTravail(anyList())).thenReturn(Optional.of(
				new EvaluerLotReglesResponse(true, "MOTEUR", "REGLES_TEMPS_TRAVAIL", 2,
						"PREMIERE_CORRESPONDANCE", resultats)));

		byte[] xlsx = excelService.exporter("2026-10", tous, null, null, null);
		try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
			Sheet sheet = wb.getSheet("Pointage 10-2026");

			// Row 3 : Forfait 26j (21 pointés + 1 JF ouvré = 22 ! Dimanche 18/10 col 23 = "RH")
			Row rowCadre = sheet.getRow(3);
			assertThat(rowCadre.getCell(20).getStringCellValue()).isEqualTo("JF");
			assertThat(rowCadre.getCell(23).getStringCellValue()).isEqualTo("RH");
			assertThat(rowCadre.getCell(37).getCellFormula()).isEqualTo("COUNTIF(G4:AK4, \">6\")+COUNTIF(G4:AK4, \"JF\")");
			assertThat(rowCadre.getCell(37).getNumericCellValue()).isEqualTo(22.0);
			assertThat(rowCadre.getCell(42).getCellFormula()).isEqualTo("COUNTIF(G4:AK4, \"JF\")");
			assertThat(rowCadre.getCell(42).getNumericCellValue()).isEqualTo(1.0);

			// Row 4 : Régime 48h (inclureJf=false) -> JOUR TRAVAILLE = 21, JF = 1
			Row row48 = sheet.getRow(4);
			assertThat(row48.getCell(23).getStringCellValue()).isEqualTo("RH");
			assertThat(row48.getCell(37).getCellFormula()).isEqualTo("COUNTIF(G5:AK5, \">6\")");
			assertThat(row48.getCell(37).getNumericCellValue()).isEqualTo(21.0);
			assertThat(row48.getCell(42).getCellFormula()).isEqualTo("COUNTIF(G5:AK5, \"JF\")");
			assertThat(row48.getCell(42).getNumericCellValue()).isEqualTo(1.0);

			// Row 5 : Régime 48h (exporterJf=false) -> JOUR TRAVAILLE = 21, JF = 0
			Row rowMasque = sheet.getRow(5);
			assertThat(rowMasque.getCell(20).getStringCellValue()).isEmpty();
			assertThat(rowMasque.getCell(37).getNumericCellValue()).isEqualTo(21.0);
			assertThat(rowMasque.getCell(42).getCellFormula()).isEqualTo("COUNTIF(G6:AK6, \"JF\")");
			assertThat(rowMasque.getCell(42).getNumericCellValue()).isEqualTo(0.0);
		}
	}

	@Test
	void jfMasqueMaisCrediteEtInclus_formuleExcelExacte() throws Exception {
		PresenceRegimeTravailRepository regimeRepo = mock(PresenceRegimeTravailRepository.class);
		PresenceCollaborateurRegimeRepository affRepo = mock(PresenceCollaborateurRegimeRepository.class);
		PresenceWorkflowMoteurClient wfClient = mock(PresenceWorkflowMoteurClient.class);
		TempsTravailService ttService = mock(TempsTravailService.class);
		CalculHeuresSupService hsService = mock(CalculHeuresSupService.class);
		PresenceHeuresSupJourRepository hsRepo = mock(PresenceHeuresSupJourRepository.class);
		ReferentielClient refClient = mock(ReferentielClient.class);

		CalculHebdoRegimeService calcService = new CalculHebdoRegimeService(regimeRepo, affRepo);
		ReglesTempsTravailService reglesService = new ReglesTempsTravailService(wfClient, regimeRepo, affRepo);
		Clock clock = Clock.fixed(Instant.parse("2026-11-02T10:00:00Z"), ClockConfig.ZONE_TUNIS);

		TempsTravailExcelService excelService = new TempsTravailExcelService(
				ttService, hsService, hsRepo, refClient, clock, calcService);
		excelService.setReglesTempsTravailService(reglesService);

		PresenceRegimeTravail cadre = regime("CADRE_26J", ModeCalculRegime.FORFAIT_JOURS, null, 26, "8.00", true);
		when(regimeRepo.findAll()).thenReturn(List.of(cadre));
		when(affRepo.findAffectationsSurPeriode(any(), any(), any())).thenReturn(List.of());

		UUID c = UUID.randomUUID();
		when(refClient.affectations(List.of(c))).thenReturn(List.of(
				new Affectation(c, UUID.randomUUID(), "M-1", "MasqueCredite", null, null, null)));
		LocalDate jf = LocalDate.of(2026, 10, 15);
		when(refClient.calendrierPresence(any(), any(), any())).thenReturn(new CalendrierPresence(
				List.of("LUN", "MAR", "MER", "JEU", "VEN", "SAM"), List.of(jf), List.of()));
		when(ttService.calculerAvecJours(any(), any(), any(), any())).thenReturn(List.of(
				ligne(c, LocalDate.of(2026, 10, 1), 480)));
		when(wfClient.evaluerLotReglesTempsTravail(anyList())).thenReturn(Optional.of(
				new EvaluerLotReglesResponse(true, "MOTEUR", "REGLES_TEMPS_TRAVAIL", 1, "PREMIERE_CORRESPONDANCE",
						Map.of(PolitiqueTempsTravail.cle(c, "CADRE_26J"),
								resultat(true, false, "VIDE", true, false, null, "AUCUN")))));

		byte[] xlsx = excelService.exporter("2026-10", List.of(c), null, null, null);
		try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
			Row row = wb.getSheet("Pointage 10-2026").getRow(3);
			assertThat(row.getCell(37).getCellFormula()).isEqualTo("COUNTIF(G4:AK4, \">6\")+COUNTIF(G4:AK4, \"JF\")+1");
			assertThat(row.getCell(37).getNumericCellValue()).isEqualTo(2.0); // 1 pointé + 1 JF masqué crédité
			assertThat(row.getCell(42).getNumericCellValue()).isEqualTo(0.0);
		}
	}

	@Test
	void calcul_arrondiSeuil_plafondMensuel_etInclusionConge() {
		CalculHebdoRegimeService calc = new CalculHebdoRegimeService(null, null);
		PresenceRegimeTravail r48 = regime("REGIME_48H", ModeCalculRegime.HEBDOMADAIRE, "48.00", null, "8.00", true);
		Map<UUID, PresenceRegimeTravail> regimes = Map.of(r48.getId(), r48);

		UUID c = UUID.randomUUID();
		LocalDate du = LocalDate.of(2026, 10, 1);
		LocalDate au = LocalDate.of(2026, 10, 31);

		// 375 min = 6.25 h ; avec DEMI_HEURE_INF -> 6.00 h (NE dépasse plus le seuil strict > 6 h !)
		// 365 min = 6.0833 h ; avec QUART_HEURE_INF -> 6.00 h (NE dépasse plus > 6 h !)
		// 505 min = 8.4167 h ; avec QUART_HEURE_PROCHE -> 8.50 h
		Map<LocalDate, Long> minutes = new HashMap<>();
		minutes.put(LocalDate.of(2026, 10, 1), 375L);
		minutes.put(LocalDate.of(2026, 10, 2), 505L);
		List<CongeApprouve> conges = List.of(new CongeApprouve(
				c, LocalDate.of(2026, 10, 5), LocalDate.of(2026, 10, 6),
				"ANNUEL", "JOURNEE_ENTIERE", "JOURNEE_ENTIERE"));

		PolitiqueTempsTravail pol = new PolitiqueTempsTravail(
				true, true, "VIDE", null, new BigDecimal("6.00"), true, null,
				true, true, new BigDecimal("180.00"), "DEMI_HEURE_INF");
		ResultatPeriodeCollaborateur res = calc.calculerCollaborateur(
				c, du, au, minutes, Set.of(LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 18)),
				conges, List.of(), regimes, r48, au,
				Map.of(PolitiqueTempsTravail.cle(c, "REGIME_48H"), pol));

		// 01/10 (6.25 -> 6.00, non compté), 02/10 (8.42 -> 8.00, compté), 2 congés ouvrés, 1 JF ouvré (18/10 dim = RH)
		JourCalcule j1 = res.jours().stream().filter(j -> j.date().equals(LocalDate.of(2026, 10, 1))).findFirst().orElseThrow();
		JourCalcule j2 = res.jours().stream().filter(j -> j.date().equals(LocalDate.of(2026, 10, 2))).findFirst().orElseThrow();
		JourCalcule jDim = res.jours().stream().filter(j -> j.date().equals(LocalDate.of(2026, 10, 18))).findFirst().orElseThrow();
		assertThat(j1.heuresPointees()).isEqualByComparingTo("6.00");
		assertThat(j1.compteJourTravaille()).isFalse();
		assertThat(j2.heuresPointees()).isEqualByComparingTo("8.00");
		assertThat(j2.compteJourTravaille()).isTrue();
		assertThat(jDim.statut()).isEqualTo(StatutJourPresence.REPOS);
		assertThat(res.joursFeries()).isEqualTo(1);
		assertThat(res.joursTravailles()).isEqualTo(4); // 1 pointé + 2 congés + 1 JF ouvré
		assertThat(res.plafondMensuelRef()).isEqualByComparingTo("180.00");
	}

	private static ResultatContexteRegle resultat(
			boolean comptabiliserJf,
			boolean exporterJf,
			String valeurCellule,
			boolean inclureJf,
			boolean inclureConge,
			BigDecimal plafond,
			String arrondi) {
		Map<String, Object> actions = new HashMap<>();
		actions.put("comptabiliser_jour_ferie", comptabiliserJf);
		actions.put("exporter_jour_ferie_excel", exporterJf);
		actions.put("valeur_cellule_jf_exclu", valeurCellule);
		actions.put("inclure_dans_export_excel", true);
		actions.put("inclure_jf_dans_jours_travailles", inclureJf);
		actions.put("inclure_conge_dans_jours_travailles", inclureConge);
		actions.put("plafond_mensuel_heures", plafond);
		actions.put("mode_arrondi_heures_jour", arrondi);
		return new ResultatContexteRegle(List.of("R"), List.of("R"), false, actions);
	}

	private static PresenceRegimeTravail regime(
			String code, ModeCalculRegime mode, String hHebdo, Integer forfaitJours, String hJour, boolean defaut) {
		PresenceRegimeTravail r = new PresenceRegimeTravail();
		r.setId(UUID.nameUUIDFromBytes(code.getBytes()));
		r.setCode(code);
		r.setLibelle(code);
		r.setModeCalcul(mode);
		r.setHeuresHebdomadaires(hHebdo != null ? new BigDecimal(hHebdo) : null);
		r.setForfaitJoursMensuel(forfaitJours);
		r.setHeuresJourReference(new BigDecimal(hJour));
		r.setPlafondMensuelHeures(new BigDecimal("208.00"));
		r.setSeuilJourTravailleHeures(new BigDecimal("6.00"));
		r.setJoursOuvres("LUN,MAR,MER,JEU,VEN,SAM");
		r.setGenereHeuresSup(mode == ModeCalculRegime.HEBDOMADAIRE);
		r.setEstDefaut(defaut);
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

	private static LigneAvecJour ligne(UUID collabId, LocalDate jour, int minutes) {
		LigneTempsTravail l = new LigneTempsTravail(
				collabId.toString(), "Nom", "MAT", UUID.randomUUID(), "S1", "Site 1",
				jour, "2026-10-01T08:00:00+01:00", "2026-10-01T17:00:00+01:00",
				List.of(), List.of(), minutes, EtatJourHeuresSup.COMPLET,
				"Dir", "Dep", "Svc", null, 0);
		LigneDetaillee d = new LigneDetaillee(l, "Dir", "Dep", "Svc", false);
		JourTravail j = new JourTravail(collabId.toString(), l.siteId(), jour, List.of(), List.of(),
				minutes, Instant.now(), Instant.now(), null, false, 0);
		return new LigneAvecJour(d, j);
	}
}
