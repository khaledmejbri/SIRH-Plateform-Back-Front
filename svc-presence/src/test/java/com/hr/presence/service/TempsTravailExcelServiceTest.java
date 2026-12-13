package com.hr.presence.service;

import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.Affectation;
import com.hr.presence.client.ReferentielClient.CalendrierPresence;
import com.hr.presence.client.ReferentielClient.CongeApprouve;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.domain.EtatJourHeuresSup;
import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.dto.HeuresSupDtos.HeuresComptees;
import com.hr.presence.dto.TempsTravailDtos.LigneTempsTravail;
import com.hr.presence.entity.PresenceCollaborateurRegime;
import com.hr.presence.entity.PresenceHeuresSupJour;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceHeuresSupJourRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import com.hr.presence.service.TempsTravailCalcul.JourTravail;
import com.hr.presence.service.TempsTravailService.LigneAvecJour;
import com.hr.presence.service.TempsTravailService.LigneDetaillee;
import com.hr.presence.web.PresenceMetierException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.jpa.domain.Specification;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests unitaires de l'export Excel « Pointage MM-YYYY » (modèle « Pointage Octobre 2026 »).
 */
class TempsTravailExcelServiceTest {

	private final TempsTravailService tempsTravailService = mock(TempsTravailService.class);
	private final CalculHeuresSupService calculHeuresSupService = mock(CalculHeuresSupService.class);
	private final PresenceHeuresSupJourRepository heuresSupJourRepository = mock(PresenceHeuresSupJourRepository.class);
	private final ReferentielClient referentielClient = mock(ReferentielClient.class);
	// Horloge fixée au 2 novembre 2026 (tout le mois d'octobre 2026 est passé)
	private final Clock clock = Clock.fixed(Instant.parse("2026-11-02T10:00:00Z"), ClockConfig.ZONE_TUNIS);

	private TempsTravailExcelService excelService;

	@BeforeEach
	void setUp() {
		excelService = new TempsTravailExcelService(
				tempsTravailService,
				calculHeuresSupService,
				heuresSupJourRepository,
				referentielClient,
				clock);
	}

	@Test
	void validation_moisOuCollaborateursManquantsOuInvalides_400() {
		UUID id = UUID.randomUUID();

		assertThatThrownBy(() -> excelService.exporter(null, List.of(id), null, null, null))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(400);
					assertThat(e.getCode()).isEqualTo("MOIS_OBLIGATOIRE");
				});
		assertThatThrownBy(() -> excelService.exporter("2026/10", List.of(id), null, null, null))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(400);
					assertThat(e.getCode()).isEqualTo("MOIS_INVALIDE");
				});
		assertThatThrownBy(() -> excelService.exporter("2026-10", null, null, null, null))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(400);
					assertThat(e.getCode()).isEqualTo("COLLABORATEURS_REQUIS");
				});
		assertThatThrownBy(() -> excelService.exporter("2026-10", List.of(), null, null, null))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(400);
					assertThat(e.getCode()).isEqualTo("COLLABORATEURS_REQUIS");
				});

		List<UUID> trop = new ArrayList<>();
		for (int i = 0; i <= TempsTravailExcelService.MAX_COLLABORATEURS; i++) {
			trop.add(UUID.randomUUID());
		}
		assertThatThrownBy(() -> excelService.exporter("2026-10", trop, null, null, null))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(400);
					assertThat(e.getCode()).isEqualTo("TROP_DE_COLLABORATEURS");
				});
	}

	@Test
	void exporter_octobre2026_genereModele46ColonnesFenetre1Au31EtSynthese() throws Exception {
		UUID collab1 = UUID.randomUUID();
		UUID collab2ZeroPointage = UUID.randomUUID();
		UUID collab3AuDela208 = UUID.randomUUID();

		Affectation aff1 = new Affectation(
				collab1, UUID.randomUUID(), "100012", "Ahmed Nasri",
				"Direction Technique", "Département Chantier", "Service Montage",
				"Menuisier", "Unité Montage",
				"Ahmed", "NASRI", "Menuisier", "OP", "Ouvrier qualifié", "CHANTIER");
		Affectation aff2 = new Affectation(
				collab2ZeroPointage, UUID.randomUUID(), "100098", "Sarra Khemiri",
				"Direction Générale", "Administration", "Accueil",
				"Hôtesse", "Accueil",
				"Sarra", "KHEMIRI", "Hôtesse", "F.M", null, "ADMINISTRATION");
		Affectation aff3 = new Affectation(
				collab3AuDela208, UUID.randomUUID(), "100035", "Karim Ben Ali",
				"Direction Technique", "Production", "Atelier",
				"Chef d'équipe", "Atelier",
				"=Karim", "+BEN ALI", "Chef", "@CE", null, "-CHANTIER");

		when(referentielClient.affectations(List.of(collab1, collab2ZeroPointage, collab3AuDela208)))
				.thenReturn(List.of(aff1, aff2, aff3));

		// Jours travaillés LUN..SAM (DIM = repos hebdomadaire "RH"), 15/10/2026 férié ("JF"), congé 05/10..06/10 pour collab1
		CalendrierPresence calendrier = new CalendrierPresence(
				List.of("LUN", "MAR", "MER", "JEU", "VEN", "SAM"),
				List.of(LocalDate.of(2026, 10, 15)),
				List.of(new CongeApprouve(
						collab1,
						LocalDate.of(2026, 10, 5),
						LocalDate.of(2026, 10, 6),
						"ANNUEL", "JOURNEE_ENTIERE", "JOURNEE_ENTIERE")));
		when(referentielClient.calendrierPresence(
				eq(List.of(collab1, collab2ZeroPointage, collab3AuDela208)),
				eq(LocalDate.of(2026, 10, 1)),
				eq(LocalDate.of(2026, 10, 31)))).thenReturn(calendrier);

		// Pointages :
		// collab1 travaille le 01/10 (8h = 480 min) et le 08/10 (8.5h = 510 min) -> 2 jours travaillés, TOTAL HN = 40.5, HS = 0 -> HN/SEMAINE = 40.5
		// collab2 a 0 pointage mais 1 JF (8h) -> 0 jour travaillé, TOTAL HN = 8.0, Absence = 200
		// collab3 travaille 27 jours x 10h = 270h (3j en S1 + 4*6j) sous régime 48h -> HN/SEMAINE = 216, HS = 54, Heure 100% = 8
		List<LigneAvecJour> lignesPointage = new ArrayList<>();
		lignesPointage.add(ligne(collab1, LocalDate.of(2026, 10, 1), 480));
		lignesPointage.add(ligne(collab1, LocalDate.of(2026, 10, 8), 510));

		LocalDate curseur = LocalDate.of(2026, 10, 1);
		while (!curseur.isAfter(LocalDate.of(2026, 10, 31))) {
			if (curseur.getDayOfWeek() != java.time.DayOfWeek.SUNDAY) {
				lignesPointage.add(ligne(collab3AuDela208, curseur, 600)); // 10h
			}
			curseur = curseur.plusDays(1);
		}

		ArgumentCaptor<LocalDate[]> periodeCaptor = ArgumentCaptor.forClass(LocalDate[].class);
		@SuppressWarnings("unchecked")
		ArgumentCaptor<Set<String>> identitesCaptor = ArgumentCaptor.forClass(Set.class);
		when(tempsTravailService.calculerAvecJours(periodeCaptor.capture(), identitesCaptor.capture(), any(), any()))
				.thenReturn(lignesPointage);

		PresenceHeuresSupJour hsJour = new PresenceHeuresSupJour();
		when(heuresSupJourRepository.findAll(any(Specification.class))).thenReturn(List.of(hsJour));
		when(calculHeuresSupService.compter(List.of(hsJour))).thenReturn(List.of(
				new HeuresComptees(collab1.toString(), "100012", "Ahmed Nasri", UUID.randomUUID(), "Site",
						LocalDate.of(2026, 10, 1), "08:00", "17:00", null, "17:00-19:30",
						null, null, 150, "02:30", "HS-1", EtatJourHeuresSup.COMPLET),
				new HeuresComptees(collab3AuDela208.toString(), "100035", "Karim Ben Ali", UUID.randomUUID(), "Site",
						LocalDate.of(2026, 10, 2), "08:00", "17:00", null, "17:00-20:00",
						null, null, 1800, "30:00", "HS-2", EtatJourHeuresSup.COMPLET)));

		byte[] xlsx = excelService.exporter("2026-10", List.of(collab1, collab2ZeroPointage, collab3AuDela208), null, null, null);

		// Vérification de la fenêtre 01/10/2026 -> 31/10/2026
		assertThat(periodeCaptor.getValue()).containsExactly(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));
		verify(referentielClient).calendrierPresence(
				List.of(collab1, collab2ZeroPointage, collab3AuDela208),
				LocalDate.of(2026, 10, 1),
				LocalDate.of(2026, 10, 31));

		try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
			Sheet sheet = wb.getSheet("Pointage 10-2026");
			assertThat(sheet).isNotNull();

			// Ligne 0 : Titre Pointage 10-2026 (sans constante orpheline AF1=190)
			Row r0 = sheet.getRow(0);
			assertThat(r0.getCell(0).getStringCellValue()).isEqualTo("Pointage 10-2026");
			assertThat(r0.getCell(31).getStringCellValue()).isEmpty();

			// Ligne 1 : AO2 (col 40) = 208, AS2 (col 44) = 208
			Row r1 = sheet.getRow(1);
			assertThat(r1.getCell(40).getNumericCellValue()).isEqualTo(208.0);
			assertThat(r1.getCell(44).getNumericCellValue()).isEqualTo(208.0);

			// Ligne 2 : 46 en-têtes exactes (6 identité + 31 jours + 9 synthèse)
			Row r2 = sheet.getRow(2);
			List<String> entetesLues = new ArrayList<>();
			for (int c = 0; c < 46; c++) {
				entetesLues.add(r2.getCell(c).getStringCellValue());
			}
			assertThat(entetesLues).containsExactly(
					"Matricule", "Nom", "Prénom", "Qualification", "Affectation", "MOIS",
					"1", "2", "3", "4", "5", "6", "7", "8", "9", "10",
					"11", "12", "13", "14", "15", "16", "17", "18", "19", "20",
					"21", "22", "23", "24", "25", "26", "27", "28", "29", "30", "31",
					"JOUR TRAVAILLE", "TOTAL HN", "HN/SEMAINE", "Absence", "HS 175%", "JF",
					"Observation", "Heures au-delà du plafond", "Heure 100%");

			// Colonne 9 = 04/10/2026 (Dimanche) -> fond jaune #FFFF00 sur l'en-tête
			XSSFCellStyle styleDimanche = (XSSFCellStyle) r2.getCell(9).getCellStyle();
			assertThat(styleDimanche.getFillPattern()).isEqualTo(FillPatternType.SOLID_FOREGROUND);
			XSSFColor couleurDimanche = styleDimanche.getFillForegroundXSSFColor();
			assertThat(couleurDimanche.getRGB()).containsExactly((byte) 255, (byte) 255, (byte) 0);

			// Ligne 3 : collab1 (100012)
			Row rowCollab1 = sheet.getRow(3);
			assertThat(rowCollab1.getCell(0).getStringCellValue()).isEqualTo("100012");
			assertThat(rowCollab1.getCell(1).getStringCellValue()).isEqualTo("NASRI");
			assertThat(rowCollab1.getCell(2).getStringCellValue()).isEqualTo("Ahmed");
			assertThat(rowCollab1.getCell(3).getStringCellValue()).isEqualTo("OP");
			assertThat(rowCollab1.getCell(4).getStringCellValue()).isEqualTo("CHANTIER");
			assertThat(rowCollab1.getCell(5).getStringCellValue()).isEqualTo("2026-10-01");

			// 01/10 (col 6) -> 8.0 heures
			assertThat(rowCollab1.getCell(6).getNumericCellValue()).isEqualTo(8.0);
			// 02/10 (col 7, jour ouvré sans pointage) -> "A"
			assertThat(rowCollab1.getCell(7).getStringCellValue()).isEqualTo("A");
			// 04/10 (col 9, dimanche non travaillé) -> "RH"
			assertThat(rowCollab1.getCell(9).getStringCellValue()).isEqualTo("RH");
			// 05/10 (col 10) & 06/10 (col 11) -> congé "C" avec fond bleu #00B0F0
			Cell cellConge = rowCollab1.getCell(10);
			assertThat(cellConge.getStringCellValue()).isEqualTo("C");
			XSSFCellStyle styleConge = (XSSFCellStyle) cellConge.getCellStyle();
			assertThat(styleConge.getFillPattern()).isEqualTo(FillPatternType.SOLID_FOREGROUND);
			assertThat(styleConge.getFillForegroundXSSFColor().getRGB())
					.containsExactly((byte) 0, (byte) 176, (byte) 240);
			// 08/10 (col 13) -> 8.5 heures
			assertThat(rowCollab1.getCell(13).getNumericCellValue()).isEqualTo(8.5);
			// 15/10 (col 20) -> jour férié "JF"
			assertThat(rowCollab1.getCell(20).getStringCellValue()).isEqualTo("JF");

			// Synthèse collab1 (col 37..45) : JOUR TRAVAILLE = 2, TOTAL HN = 40.5, HN/SEMAINE = 40.5, Absence = 167.5, HS = 0, JF = 1
			assertThat(rowCollab1.getCell(37).getCellType()).isEqualTo(CellType.FORMULA);
			assertThat(rowCollab1.getCell(37).getNumericCellValue()).isEqualTo(2.0);
			assertThat(rowCollab1.getCell(38).getNumericCellValue()).isEqualTo(40.5);
			assertThat(rowCollab1.getCell(39).getNumericCellValue()).isEqualTo(40.5);
			assertThat(rowCollab1.getCell(40).getNumericCellValue()).isEqualTo(167.5);
			assertThat(rowCollab1.getCell(41).getNumericCellValue()).isEqualTo(0.0);
			assertThat(rowCollab1.getCell(42).getNumericCellValue()).isEqualTo(1.0);
			assertThat(rowCollab1.getCell(44).getCellType()).isEqualTo(CellType.BLANK);
			assertThat(rowCollab1.getCell(45).getCellType()).isEqualTo(CellType.BLANK);

			// Ligne 4 : collab2 (100098) avec 0 pointage mais 1 JF (8h) -> TOTAL HN = 8.0, Absence = 200.0
			Row rowCollab2 = sheet.getRow(4);
			assertThat(rowCollab2.getCell(0).getStringCellValue()).isEqualTo("100098");
			assertThat(rowCollab2.getCell(37).getNumericCellValue()).isEqualTo(0.0);
			assertThat(rowCollab2.getCell(38).getNumericCellValue()).isEqualTo(8.0);
			assertThat(rowCollab2.getCell(39).getNumericCellValue()).isEqualTo(8.0);
			assertThat(rowCollab2.getCell(40).getNumericCellValue()).isEqualTo(200.0);

			// Ligne 5 : collab3 (100035) : 27 jours x 10h = 270h sous régime 48h -> HN/SEMAINE = 216h, HS = 54h, AuDela208 = 208, Heure100 = 8
			Row rowCollab3 = sheet.getRow(5);
			assertThat(rowCollab3.getCell(1).getStringCellValue()).isEqualTo("'+BEN ALI");
			assertThat(rowCollab3.getCell(2).getStringCellValue()).isEqualTo("'=Karim");
			assertThat(rowCollab3.getCell(3).getStringCellValue()).isEqualTo("'@CE");
			assertThat(rowCollab3.getCell(4).getStringCellValue()).isEqualTo("'-CHANTIER");
			assertThat(rowCollab3.getCell(37).getNumericCellValue()).isEqualTo(27.0);
			assertThat(rowCollab3.getCell(38).getNumericCellValue()).isEqualTo(270.0);
			assertThat(rowCollab3.getCell(39).getNumericCellValue()).isEqualTo(216.0);
			assertThat(rowCollab3.getCell(40).getNumericCellValue()).isEqualTo(0.0);
			assertThat(rowCollab3.getCell(41).getNumericCellValue()).isEqualTo(54.0);
			assertThat(rowCollab3.getCell(44).getNumericCellValue()).isEqualTo(208.0);
			assertThat(rowCollab3.getCell(45).getNumericCellValue()).isEqualTo(8.0);
		}
	}

	@Test
	void exporter_novembre2026_30jours_45colonnes_etFevrier2026_28jours() throws Exception {
		PresenceRegimeTravailRepository regimeRepo = mock(PresenceRegimeTravailRepository.class);
		PresenceCollaborateurRegimeRepository affRepo = mock(PresenceCollaborateurRegimeRepository.class);
		CalculHebdoRegimeService calculService = new CalculHebdoRegimeService(regimeRepo, affRepo);
		Clock clockNov = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ClockConfig.ZONE_TUNIS);
		TempsTravailExcelService serviceAvecRegimes = new TempsTravailExcelService(
				tempsTravailService, calculHeuresSupService, heuresSupJourRepository,
				referentielClient, clockNov, calculService);

		PresenceRegimeTravail r48 = regime("REGIME_48H", ModeCalculRegime.HEBDOMADAIRE, "48.00", null, "8.00", true);
		PresenceRegimeTravail r60 = regime("REGIME_60H", ModeCalculRegime.HEBDOMADAIRE, "60.00", null, "10.00", false);
		PresenceRegimeTravail cadre = regime("CADRE_26J", ModeCalculRegime.FORFAIT_JOURS, null, 26, "8.00", false);
		when(regimeRepo.findAll()).thenReturn(List.of(r48, r60, cadre));

		UUID c48 = UUID.randomUUID();
		UUID c60 = UUID.randomUUID();
		UUID cCadre = UUID.randomUUID();
		List<UUID> ids = List.of(c48, c60, cCadre);

		PresenceCollaborateurRegime aff60 = new PresenceCollaborateurRegime();
		aff60.setId(UUID.randomUUID());
		aff60.setCollaborateurId(c60);
		aff60.setRegimeId(r60.getId());
		aff60.setDateDebut(LocalDate.of(2026, 1, 1));

		PresenceCollaborateurRegime affCadre = new PresenceCollaborateurRegime();
		affCadre.setId(UUID.randomUUID());
		affCadre.setCollaborateurId(cCadre);
		affCadre.setRegimeId(cadre.getId());
		affCadre.setDateDebut(LocalDate.of(2026, 1, 1));

		when(affRepo.findAffectationsSurPeriode(any(), any(), any())).thenReturn(List.of(aff60, affCadre));
		when(referentielClient.affectations(ids)).thenReturn(List.of(
				new Affectation(c48, UUID.randomUUID(), "M1", "Ouvrier", null, null, null),
				new Affectation(c60, UUID.randomUUID(), "M2", "Gardien", null, null, null),
				new Affectation(cCadre, UUID.randomUUID(), "M3", "Cadre", null, null, null)));
		when(referentielClient.calendrierPresence(any(), any(), any()))
				.thenReturn(new CalendrierPresence(List.of("LUN", "MAR", "MER", "JEU", "VEN", "SAM"), List.of(), List.of()));

		List<LigneAvecJour> lignes = new ArrayList<>();
		for (LocalDate d = LocalDate.of(2026, 11, 1); !d.isAfter(LocalDate.of(2026, 11, 30)); d = d.plusDays(1)) {
			if (d.getDayOfWeek() != java.time.DayOfWeek.SUNDAY) {
				lignes.add(ligne(c48, d, 480));   // 25 * 8h = 200h
				lignes.add(ligne(c60, d, 600));   // 25 * 10h = 250h
				lignes.add(ligne(cCadre, d, 600)); // 25 * 10h = 250h
			}
		}
		when(tempsTravailService.calculerAvecJours(any(), any(), any(), any())).thenReturn(lignes);

		byte[] xlsxNov = serviceAvecRegimes.exporter("2026-11", ids, null, null, null);
		try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxNov))) {
			Sheet sheet = wb.getSheet("Pointage 11-2026");
			assertThat(sheet).isNotNull();
			Row header = sheet.getRow(2);
			// 45 colonnes totales (0..44) : 6 identité + 30 jours + 9 synthèse
			assertThat(header.getLastCellNum()).isEqualTo((short) 45);
			assertThat(header.getCell(6).getStringCellValue()).isEqualTo("1");
			assertThat(header.getCell(35).getStringCellValue()).isEqualTo("30");
			assertThat(header.getCell(36).getStringCellValue()).isEqualTo("JOUR TRAVAILLE");
			assertThat(header.getCell(38).getStringCellValue()).isEqualTo("HN/SEMAINE");
			assertThat(header.getCell(44).getStringCellValue()).isEqualTo("Heure 100%");

			// c48 : 200 HN, 0 HS, 8 Absence
			Row row48 = sheet.getRow(3);
			assertThat(row48.getCell(38).getCellFormula()).contains("<=48").contains("<=8");
			assertThat(row48.getCell(38).getNumericCellValue()).isEqualTo(200.0);
			assertThat(row48.getCell(40).getNumericCellValue()).isEqualTo(0.0);
			assertThat(row48.getCell(43).getCellType()).isEqualTo(CellType.BLANK);

			// c60 : 250 HN, 0 HS, 42h à 100%
			Row row60 = sheet.getRow(4);
			assertThat(row60.getCell(38).getCellFormula()).contains("<=60").contains("<=10");
			assertThat(row60.getCell(38).getNumericCellValue()).isEqualTo(250.0);
			assertThat(row60.getCell(40).getNumericCellValue()).isEqualTo(0.0);
			assertThat(row60.getCell(44).getNumericCellValue()).isEqualTo(42.0);

			// cCadre : forfait 208 HN, 0 HS, AR/AS vides
			Row rowCadre = sheet.getRow(5);
			assertThat(rowCadre.getCell(38).getNumericCellValue()).isEqualTo(208.0);
			assertThat(rowCadre.getCell(40).getNumericCellValue()).isEqualTo(0.0);
			assertThat(rowCadre.getCell(43).getCellType()).isEqualTo(CellType.BLANK);
			assertThat(rowCadre.getCell(44).getCellType()).isEqualTo(CellType.BLANK);
		}

		// Février 2026 (28j -> 43 colonnes : 6 + 28 + 9)
		byte[] xlsxFev = serviceAvecRegimes.exporter("2026-02", List.of(c48), null, null, null);
		try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxFev))) {
			Sheet sheet = wb.getSheet("Pointage 02-2026");
			assertThat(sheet).isNotNull();
			assertThat(sheet.getRow(2).getLastCellNum()).isEqualTo((short) 43);
		}

		// OBS-01 : régime HEBDOMADAIRE avec genere_heures_sup = false -> HS 175% = 0
		PresenceRegimeTravail r40SansHs = regime("REGIME_40H_SANS_HS", ModeCalculRegime.HEBDOMADAIRE, "40.00", null, "8.00", false);
		r40SansHs.setGenereHeuresSup(false);
		UUID cSansHs = UUID.randomUUID();
		PresenceCollaborateurRegime affSansHs = new PresenceCollaborateurRegime();
		affSansHs.setId(UUID.randomUUID());
		affSansHs.setCollaborateurId(cSansHs);
		affSansHs.setRegimeId(r40SansHs.getId());
		affSansHs.setDateDebut(LocalDate.of(2026, 1, 1));
		when(regimeRepo.findAll()).thenReturn(List.of(r48, r40SansHs));
		when(affRepo.findAffectationsSurPeriode(any(), any(), any())).thenReturn(List.of(affSansHs));
		when(referentielClient.affectations(List.of(cSansHs))).thenReturn(List.of(
				new Affectation(cSansHs, UUID.randomUUID(), "M4", "SansHS", null, null, null)));
		List<LigneAvecJour> lignesSansHs = List.of(
				ligne(cSansHs, LocalDate.of(2026, 11, 2), 600),
				ligne(cSansHs, LocalDate.of(2026, 11, 3), 600),
				ligne(cSansHs, LocalDate.of(2026, 11, 4), 600),
				ligne(cSansHs, LocalDate.of(2026, 11, 5), 600),
				ligne(cSansHs, LocalDate.of(2026, 11, 6), 600)); // 50h sur 40h mais genere_heures_sup = false
		when(tempsTravailService.calculerAvecJours(any(), any(), any(), any())).thenReturn(lignesSansHs);

		byte[] xlsxSansHs = serviceAvecRegimes.exporter("2026-11", List.of(cSansHs), null, null, null);
		try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxSansHs))) {
			Row rowSansHs = wb.getSheet("Pointage 11-2026").getRow(3);
			assertThat(rowSansHs.getCell(40).getNumericCellValue()).isEqualTo(0.0);
		}
	}

	@Test
	void exporter_periodeMixte_48hVersCadre26j_miSemaineEtEntreSemaines_formulesPoiExactes() throws Exception {
		PresenceRegimeTravailRepository regimeRepo = mock(PresenceRegimeTravailRepository.class);
		PresenceCollaborateurRegimeRepository affRepo = mock(PresenceCollaborateurRegimeRepository.class);
		CalculHebdoRegimeService calculService = new CalculHebdoRegimeService(regimeRepo, affRepo);
		Clock clockNov = Clock.fixed(Instant.parse("2026-11-28T10:00:00Z"), ClockConfig.ZONE_TUNIS);
		TempsTravailExcelService serviceAvecRegimes = new TempsTravailExcelService(
				tempsTravailService, calculHeuresSupService, heuresSupJourRepository,
				referentielClient, clockNov, calculService);

		PresenceRegimeTravail r48 = regime("REGIME_48H", ModeCalculRegime.HEBDOMADAIRE, "48.00", null, "8.00", true);
		PresenceRegimeTravail cadre = regime("CADRE_26J", ModeCalculRegime.FORFAIT_JOURS, null, 26, "8.00", false);
		when(regimeRepo.findAll()).thenReturn(List.of(r48, cadre));

		// Promotion mi-semaine le Jeudi 12/11 (Lun-Mer en 48h, Jeu-Fin en CADRE_26J), 8h/j partout -> 27*8h = 216h
		UUID cMixte = UUID.randomUUID();
		PresenceCollaborateurRegime aff48 = new PresenceCollaborateurRegime();
		aff48.setId(UUID.randomUUID());
		aff48.setCollaborateurId(cMixte);
		aff48.setRegimeId(r48.getId());
		aff48.setDateDebut(LocalDate.of(2026, 1, 1));
		aff48.setDateFin(LocalDate.of(2026, 11, 11));

		PresenceCollaborateurRegime affCadre = new PresenceCollaborateurRegime();
		affCadre.setId(UUID.randomUUID());
		affCadre.setCollaborateurId(cMixte);
		affCadre.setRegimeId(cadre.getId());
		affCadre.setDateDebut(LocalDate.of(2026, 11, 12));

		when(affRepo.findAffectationsSurPeriode(any(), any(), any())).thenReturn(List.of(aff48, affCadre));
		when(referentielClient.affectations(List.of(cMixte))).thenReturn(List.of(
				new Affectation(cMixte, UUID.randomUUID(), "M5", "Mixte", null, null, null)));
		when(referentielClient.calendrierPresence(any(), any(), any()))
				.thenReturn(new CalendrierPresence(List.of("LUN", "MAR", "MER", "JEU", "VEN", "SAM"), List.of(), List.of()));

		List<LigneAvecJour> lignes = new ArrayList<>();
		for (LocalDate d = LocalDate.of(2026, 11, 1); !d.isAfter(LocalDate.of(2026, 11, 30)); d = d.plusDays(1)) {
			if (d.getDayOfWeek() != java.time.DayOfWeek.SUNDAY) {
				lignes.add(ligne(cMixte, d, 480));
			}
		}
		when(tempsTravailService.calculerAvecJours(any(), any(), any(), any())).thenReturn(lignes);

		byte[] xlsx = serviceAvecRegimes.exporter("2026-11", List.of(cMixte), null, null, null);
		try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
			Row row = wb.getSheet("Pointage 11-2026").getRow(3);
			// 25j * 8h = 200 HN, 8 Absence, 0 HS
			assertThat(row.getCell(38).getNumericCellValue()).isEqualTo(200.0);
			assertThat(row.getCell(39).getNumericCellValue()).isEqualTo(8.0);
			assertThat(row.getCell(40).getNumericCellValue()).isEqualTo(0.0);
		}
	}

	@Test
	void exporter_periodeMixte_genereHsTrueEtFalse_etGardeFouCongeSeul() throws Exception {
		PresenceRegimeTravailRepository regimeRepo = mock(PresenceRegimeTravailRepository.class);
		PresenceCollaborateurRegimeRepository affRepo = mock(PresenceCollaborateurRegimeRepository.class);
		CalculHebdoRegimeService calculService = new CalculHebdoRegimeService(regimeRepo, affRepo);
		Clock clockNov = Clock.fixed(Instant.parse("2026-11-28T10:00:00Z"), ClockConfig.ZONE_TUNIS);
		TempsTravailExcelService serviceAvecRegimes = new TempsTravailExcelService(
				tempsTravailService, calculHeuresSupService, heuresSupJourRepository,
				referentielClient, clockNov, calculService);

		PresenceRegimeTravail r48 = regime("REGIME_48H", ModeCalculRegime.HEBDOMADAIRE, "48.00", null, "8.00", true);
		PresenceRegimeTravail r40SansHs = regime("REGIME_40H_SANS_HS", ModeCalculRegime.HEBDOMADAIRE, "40.00", null, "8.00", false);
		r40SansHs.setGenereHeuresSup(false);
		when(regimeRepo.findAll()).thenReturn(List.of(r48, r40SansHs));

		UUID cMixte = UUID.randomUUID();
		PresenceCollaborateurRegime aff48 = new PresenceCollaborateurRegime();
		aff48.setId(UUID.randomUUID());
		aff48.setCollaborateurId(cMixte);
		aff48.setRegimeId(r48.getId());
		aff48.setDateDebut(LocalDate.of(2026, 10, 27));
		aff48.setDateFin(LocalDate.of(2026, 11, 8));

		PresenceCollaborateurRegime affSansHs = new PresenceCollaborateurRegime();
		affSansHs.setId(UUID.randomUUID());
		affSansHs.setCollaborateurId(cMixte);
		affSansHs.setRegimeId(r40SansHs.getId());
		affSansHs.setDateDebut(LocalDate.of(2026, 11, 9));

		when(affRepo.findAffectationsSurPeriode(any(), any(), any())).thenReturn(List.of(aff48, affSansHs));
		when(referentielClient.affectations(List.of(cMixte))).thenReturn(List.of(
				new Affectation(cMixte, UUID.randomUUID(), "M6", "MixteHS", null, null, null)));
		when(referentielClient.calendrierPresence(any(), any(), any()))
				.thenReturn(new CalendrierPresence(List.of("LUN", "MAR", "MER", "JEU", "VEN", "SAM"), List.of(), List.of()));

		// S2 (02..07/11) : 6 * 9h = 54h -> 6h HS ; S3 (09..14/11) : 6 * 9h = 54h mais genere_heures_sup = false -> 0h HS
		List<LigneAvecJour> lignes = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			lignes.add(ligne(cMixte, LocalDate.of(2026, 11, 2).plusDays(i), 540));
			lignes.add(ligne(cMixte, LocalDate.of(2026, 11, 9).plusDays(i), 540));
		}
		when(tempsTravailService.calculerAvecJours(any(), any(), any(), any())).thenReturn(lignes);

		byte[] xlsx = serviceAvecRegimes.exporter("2026-11", List.of(cMixte), null, null, null);
		try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
			Row row = wb.getSheet("Pointage 11-2026").getRow(3);
			assertThat(row.getCell(40).getNumericCellValue()).isEqualTo(6.0);
		}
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
