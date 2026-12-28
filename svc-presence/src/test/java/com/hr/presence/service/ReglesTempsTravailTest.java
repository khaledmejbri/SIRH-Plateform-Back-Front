package com.hr.presence.service;

import com.hr.commun.societe.SocieteContexte;
import com.hr.presence.client.PresenceWorkflowMoteurClient;
import com.hr.presence.client.PresenceWorkflowMoteurClient.ContexteRegleTempsTravail;
import com.hr.presence.client.PresenceWorkflowMoteurClient.EvaluerLotReglesResponse;
import com.hr.presence.client.PresenceWorkflowMoteurClient.ResultatContexteRegle;
import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.Affectation;
import com.hr.presence.client.ReferentielClient.CalendrierPresence;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.config.PresenceProperties;
import com.hr.presence.domain.EtatJourHeuresSup;
import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.domain.PointageStatut;
import com.hr.presence.domain.PointageType;
import com.hr.presence.dto.TempsTravailDtos.LigneTempsTravail;
import com.hr.presence.dto.TempsTravailDtos.TempsTravailResponse;
import com.hr.presence.entity.PresenceCollaborateurRegime;
import com.hr.presence.entity.PresenceHeuresSupJour;
import com.hr.presence.entity.PresencePointage;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.entity.PresenceSite;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceHeuresSupDemandeRepository;
import com.hr.presence.repository.PresenceHeuresSupJourRepository;
import com.hr.presence.repository.PresencePointageRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import com.hr.presence.repository.PresenceSiteRepository;
import com.hr.presence.service.CalculHebdoRegimeService.JourCalcule;
import com.hr.presence.service.CalculHebdoRegimeService.ResultatPeriodeCollaborateur;
import com.hr.presence.service.CalculHebdoRegimeService.StatutJourPresence;
import com.hr.presence.service.TempsTravailCalcul.JourTravail;
import com.hr.presence.service.TempsTravailService.LigneAvecJour;
import com.hr.presence.service.TempsTravailService.LigneDetaillee;
import com.sun.net.httpserver.HttpServer;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests unitaires et d'intégration (Excel POI + client HTTP) du lot D-P43 :
 * connexion de {@code svc-presence} au moteur de règles dynamiques {@code TEMPS_TRAVAIL}.
 */
class ReglesTempsTravailTest {

	@AfterEach
	void nettoyerContextes() {
		SocieteContexte.effacer();
		SecurityContextHolder.clearContext();
	}

	// ---- PolitiqueTempsTravail ----------------------------------------------------------------------------------

	@Test
	void politique_depuisActions_tolereTypesEtNormalise() {
		assertThat(PolitiqueTempsTravail.depuisActions(null)).isEqualTo(PolitiqueTempsTravail.STANDARD);
		assertThat(PolitiqueTempsTravail.depuisActions(Map.of())).isEqualTo(PolitiqueTempsTravail.STANDARD);

		String obsLongue = "A".repeat(150);
		Map<String, Object> actions = new HashMap<>();
		actions.put("comptabiliser_jour_ferie", "false");
		actions.put("exporter_jour_ferie_excel", false);
		actions.put("valeur_cellule_jf_exclu", "rh");
		actions.put("generer_heures_sup", Boolean.FALSE);
		actions.put("seuil_jour_travaille_heures", "4.5");
		actions.put("inclure_dans_export_excel", "false");
		actions.put("observation_excel", "  " + obsLongue + "  ");

		PolitiqueTempsTravail pol = PolitiqueTempsTravail.depuisActions(actions);
		assertThat(pol.comptabiliserJourFerie()).isFalse();
		assertThat(pol.exporterJourFerieExcel()).isFalse();
		assertThat(pol.valeurCelluleJfExclu()).isEqualTo("RH");
		assertThat(pol.texteCelluleJfExclu()).isEqualTo("RH");
		assertThat(pol.genererHeuresSup()).isFalse();
		assertThat(pol.seuilJourTravailleHeures()).isEqualByComparingTo("4.5");
		assertThat(pol.inclureDansExportExcel()).isFalse();
		assertThat(pol.observationExcel()).hasSize(120);

		// Valeur inconnue -> repli VIDE, nombre entier pour seuil
		PolitiqueTempsTravail polRepli = PolitiqueTempsTravail.depuisActions(Map.of(
				"valeur_cellule_jf_exclu", "INCONNU",
				"seuil_jour_travaille_heures", 5,
				"observation_excel", "   "));
		assertThat(polRepli.valeurCelluleJfExclu()).isEqualTo("VIDE");
		assertThat(polRepli.texteCelluleJfExclu()).isEqualTo("");
		assertThat(polRepli.seuilJourTravailleHeures()).isEqualByComparingTo("5");
		assertThat(polRepli.observationExcel()).isNull();

		UUID id = UUID.randomUUID();
		assertThat(PolitiqueTempsTravail.cle(id, "REGIME_48H")).isEqualTo(id + "|REGIME_48H");
		assertThat(PolitiqueTempsTravail.cle(id, null)).isEqualTo(id + "|");
		assertThat(new PolitiqueTempsTravail(false, false, "ZERO", null, null, true, null).texteCelluleJfExclu())
				.isEqualTo("0");
		assertThat(new PolitiqueTempsTravail(false, false, "A", null, null, true, null).texteCelluleJfExclu())
				.isEqualTo("A");
	}

	// ---- PresenceWorkflowMoteurClient ---------------------------------------------------------------------------

	@Test
	void clientHttp_evaluerLot_envoieEntetesEtParseReponse_etNonBloquantSiErreur() throws Exception {
		AtomicReference<String> jetonRecu = new AtomicReference<>();
		AtomicReference<String> societeRecue = new AtomicReference<>();
		AtomicReference<String> corpsRecu = new AtomicReference<>();
		AtomicReference<String> cheminRecu = new AtomicReference<>();
		AtomicInteger status = new AtomicInteger(200);

		UUID collabId = UUID.randomUUID();
		UUID societeId = UUID.randomUUID();
		String cle = PolitiqueTempsTravail.cle(collabId, "REGIME_48H");

		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/internal/workflow/v1/regles-metier/TEMPS_TRAVAIL/evaluer-lot", ex -> {
			cheminRecu.set(ex.getRequestURI().getPath());
			jetonRecu.set(ex.getRequestHeaders().getFirst("X-Internal-Token"));
			societeRecue.set(ex.getRequestHeaders().getFirst("X-Societe-Id"));
			corpsRecu.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			String json = """
					{
					  "actif_effectif": true,
					  "mode": "MOTEUR",
					  "modele_code": "REGLES_TEMPS_TRAVAIL",
					  "version_numero": 1,
					  "mode_evaluation": "PREMIERE_CORRESPONDANCE",
					  "resultats": {
					    "%s": {
					      "regles_appliquees": ["JF_EXCLU_48H"],
					      "regles_libelles": ["JF exclu 48h"],
					      "utilise_defaut": false,
					      "actions": {
					        "comptabiliser_jour_ferie": false,
					        "exporter_jour_ferie_excel": false,
					        "valeur_cellule_jf_exclu": "VIDE",
					        "generer_heures_sup": null,
					        "seuil_jour_travaille_heures": null,
					        "inclure_dans_export_excel": true,
					        "observation_excel": "Hors JF"
					      }
					    }
					  }
					}
					""".formatted(cle);
			byte[] bytes = status.get() == 200 ? json.getBytes(StandardCharsets.UTF_8) : "ERR".getBytes(StandardCharsets.UTF_8);
			ex.getResponseHeaders().add("Content-Type", "application/json");
			ex.sendResponseHeaders(status.get(), bytes.length);
			try (OutputStream os = ex.getResponseBody()) {
				os.write(bytes);
			}
		});
		server.start();
		try {
			String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
			PresenceWorkflowMoteurClient client = new PresenceWorkflowMoteurClient(baseUrl, "secret-token", 1000, 2000, 2000);

			// Liste vide -> aucun appel
			assertThat(client.evaluerLotReglesTempsTravail(List.of())).isEmpty();
			assertThat(cheminRecu.get()).isNull();

			// Via SocieteContexte
			SocieteContexte.definir(societeId);
			Optional<EvaluerLotReglesResponse> repOpt = client.evaluerLotReglesTempsTravail(List.of(
					new ContexteRegleTempsTravail(cle, Map.of("regime_code", "REGIME_48H", "est_forfait_jours", false))));
			assertThat(repOpt).isPresent();
			assertThat(repOpt.get().actifEffectif()).isTrue();
			assertThat(repOpt.get().resultats()).containsKey(cle);
			assertThat(jetonRecu.get()).isEqualTo("secret-token");
			assertThat(societeRecue.get()).isEqualTo(societeId.toString());
			assertThat(corpsRecu.get()).contains(cle).contains("REGIME_48H");

			// Repli JWT societe_id quand SocieteContexte est vide
			SocieteContexte.effacer();
			UUID societeJwt = UUID.randomUUID();
			Jwt jwt = Jwt.withTokenValue("tok").header("alg", "none").claim("societe_id", societeJwt.toString()).build();
			SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
			assertThat(client.evaluerLotReglesTempsTravail(List.of(
					new ContexteRegleTempsTravail(cle, Map.of("regime_code", "REGIME_48H"))))).isPresent();
			assertThat(societeRecue.get()).isEqualTo(societeJwt.toString());

			// Erreur 500 -> Optional.empty(), jamais d'exception
			status.set(500);
			assertThat(client.evaluerLotReglesTempsTravail(List.of(
					new ContexteRegleTempsTravail(cle, Map.of("regime_code", "REGIME_48H"))))).isEmpty();
		} finally {
			server.stop(0);
		}
	}

	// ---- ReglesTempsTravailService ------------------------------------------------------------------------------

	@Test
	void reglesService_construit11Variables_decoupeLots500_etGereInactifOuPanne() {
		PresenceWorkflowMoteurClient wfClient = mock(PresenceWorkflowMoteurClient.class);
		PresenceRegimeTravailRepository regimeRepo = mock(PresenceRegimeTravailRepository.class);
		PresenceCollaborateurRegimeRepository affRepo = mock(PresenceCollaborateurRegimeRepository.class);
		ReglesTempsTravailService service = new ReglesTempsTravailService(wfClient, regimeRepo, affRepo);

		PresenceRegimeTravail r48 = regime("REGIME_48H", ModeCalculRegime.HEBDOMADAIRE, "48.00", null, "8.00", true);
		PresenceRegimeTravail cadre = regime("CADRE_26J", ModeCalculRegime.FORFAIT_JOURS, null, 26, "8.00", false);
		when(regimeRepo.findAll()).thenReturn(List.of(r48, cadre));

		UUID c1 = UUID.randomUUID();
		UUID c2 = UUID.randomUUID();
		LocalDate du = LocalDate.of(2026, 10, 1);
		LocalDate au = LocalDate.of(2026, 10, 31);

		// c1 change de régime mi-mois -> 2 contextes distincts ; c2 sans affectation -> régime par défaut seul
		PresenceCollaborateurRegime aff1 = aff(c1, r48, du, LocalDate.of(2026, 10, 15));
		PresenceCollaborateurRegime aff2 = aff(c1, cadre, LocalDate.of(2026, 10, 16), au);
		when(affRepo.findAffectationsSurPeriode(any(), any(), any())).thenReturn(List.of(aff1, aff2));

		Affectation a1 = new Affectation(c1, UUID.randomUUID(), "M1", "Collab 1",
				"Direction Technique", "Production", "Atelier", "Ingénieur", "Atelier");
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<ContexteRegleTempsTravail>> captor = ArgumentCaptor.forClass(List.class);
		String cleC1Cadre = PolitiqueTempsTravail.cle(c1, "CADRE_26J");
		when(wfClient.evaluerLotReglesTempsTravail(captor.capture())).thenReturn(Optional.of(
				new EvaluerLotReglesResponse(true, "MOTEUR", "REGLES_TEMPS_TRAVAIL", 1, "PREMIERE_CORRESPONDANCE",
						Map.of(cleC1Cadre, new ResultatContexteRegle(List.of("R1"), List.of("R1"), false,
								Map.of("comptabiliser_jour_ferie", true, "exporter_jour_ferie_excel", true))))));

		Map<String, PolitiqueTempsTravail> res = service.resoudrePolitiques(List.of(c1, c2), du, au, Map.of(c1, a1));
		assertThat(res).containsKey(cleC1Cadre);
		List<ContexteRegleTempsTravail> envoyes = captor.getValue();
		assertThat(envoyes).hasSize(3);
		ContexteRegleTempsTravail ctxCadre = envoyes.stream().filter(c -> c.cle().equals(cleC1Cadre)).findFirst().orElseThrow();
		assertThat(ctxCadre.variables()).containsKeys(
				"regime_code", "regime_mode", "forfait_jours_mensuel", "heures_hebdomadaires",
				"est_forfait_jours", "est_regime_defaut", "direction", "departement", "service",
				"qualification", "affectation");
		assertThat(ctxCadre.variables().get("regime_code")).isEqualTo("CADRE_26J");
		assertThat(ctxCadre.variables().get("est_forfait_jours")).isEqualTo(true);
		assertThat(ctxCadre.variables().get("forfait_jours_mensuel")).isEqualTo(26);
		assertThat(ctxCadre.variables().get("heures_hebdomadaires")).isNull();
		assertThat(ctxCadre.variables().get("direction")).isEqualTo("Direction Technique");
		assertThat(ctxCadre.variables().get("departement")).isEqualTo("Production");
		assertThat(ctxCadre.variables().get("service")).isEqualTo("Atelier");
		assertThat(ctxCadre.variables().get("qualification")).isEqualTo("Ingénieur");
		assertThat(ctxCadre.variables().get("affectation")).isEqualTo("Atelier");

		// actifEffectif = false -> Map.of()
		when(wfClient.evaluerLotReglesTempsTravail(anyList())).thenReturn(Optional.of(
				new EvaluerLotReglesResponse(false, "HERITE", null, null, null, Map.of())));
		assertThat(service.resoudrePolitiques(List.of(c2), du, au, Map.of())).isEmpty();

		// Optional.empty() -> Map.of()
		when(wfClient.evaluerLotReglesTempsTravail(anyList())).thenReturn(Optional.empty());
		assertThat(service.resoudrePolitiques(List.of(c2), du, au, Map.of())).isEmpty();

		// > 500 collaborateurs -> découpe en lots de 500
		org.mockito.Mockito.reset(wfClient);
		List<UUID> nombreux = new ArrayList<>();
		for (int i = 0; i < 505; i++) {
			nombreux.add(UUID.randomUUID());
		}
		when(affRepo.findAffectationsSurPeriode(any(), any(), any())).thenReturn(List.of());
		when(wfClient.evaluerLotReglesTempsTravail(anyList())).thenReturn(Optional.of(
				new EvaluerLotReglesResponse(true, "MOTEUR", "REGLES_TEMPS_TRAVAIL", 1, "PREMIERE_CORRESPONDANCE", Map.of())));
		service.resoudrePolitiques(nombreux, du, au, Map.of());
		verify(wfClient, times(2)).evaluerLotReglesTempsTravail(anyList());
	}

	// ---- CalculHebdoRegimeService : cas A / B / C + surcharges --------------------------------------------------

	@Test
	void calcul_joursFeriesCasABC_etVariantesCelluleEtPointageLeJourFerie() {
		CalculHebdoRegimeService calc = new CalculHebdoRegimeService(null, null);
		PresenceRegimeTravail r48 = regime("REGIME_48H", ModeCalculRegime.HEBDOMADAIRE, "48.00", null, "8.00", true);
		PresenceRegimeTravail cadre = regime("CADRE_26J", ModeCalculRegime.FORFAIT_JOURS, null, 26, "8.00", false);
		Map<UUID, PresenceRegimeTravail> regimes = Map.of(r48.getId(), r48, cadre.getId(), cadre);

		LocalDate du = LocalDate.of(2026, 10, 1);
		LocalDate au = LocalDate.of(2026, 10, 31);
		LocalDate jf = LocalDate.of(2026, 10, 15); // jeudi
		UUID c = UUID.randomUUID();

		// Cas A : comptabiliser=false, VIDE (neutre : 0h créditées, 0 absence, 0 JF)
		Map<String, PolitiqueTempsTravail> polVide = Map.of(
				PolitiqueTempsTravail.cle(c, "REGIME_48H"),
				new PolitiqueTempsTravail(false, false, "VIDE", null, null, true, "Hors JF"));
		ResultatPeriodeCollaborateur resVide = calc.calculerCollaborateur(
				c, du, au, Map.of(), Set.of(jf), List.of(), List.of(), regimes, r48, au, polVide);
		JourCalcule jVide = jour(resVide, jf);
		assertThat(jVide.statut()).isEqualTo(StatutJourPresence.JOUR_FERIE_EXCLU);
		assertThat(jVide.texteCelluleExcel()).isEqualTo("");
		assertThat(jVide.heuresCreditees()).isEqualByComparingTo("0.00");
		assertThat(resVide.joursFeries()).isZero();
		assertThat(resVide.totalHnBrut()).isEqualByComparingTo("0.00");
		assertThat(resVide.observationRegimes()).isEqualTo("Hors JF");

		// Cas A : même politique VIDE mais le collaborateur POINTE 8h ce jour férié -> TRAVAILLE, 8h comptées
		ResultatPeriodeCollaborateur resPointe = calc.calculerCollaborateur(
				c, du, au, Map.of(jf, 480L), Set.of(jf), List.of(), List.of(), regimes, r48, au, polVide);
		JourCalcule jPointe = jour(resPointe, jf);
		assertThat(jPointe.statut()).isEqualTo(StatutJourPresence.TRAVAILLE);
		assertThat(jPointe.heuresPointees()).isEqualByComparingTo("8.00");
		assertThat(resPointe.joursTravailles()).isEqualTo(1);
		assertThat(resPointe.totalHnBrut()).isEqualByComparingTo("8.00");

		// Cas A : valeurCellule = "A" -> ABSENCE, nbJoursAbsence inclut le JF
		Map<String, PolitiqueTempsTravail> polA = Map.of(
				PolitiqueTempsTravail.cle(c, "REGIME_48H"),
				new PolitiqueTempsTravail(false, false, "A", null, null, true, null));
		ResultatPeriodeCollaborateur resA = calc.calculerCollaborateur(
				c, du, au, Map.of(), Set.of(jf), List.of(), List.of(), regimes, r48, au, polA);
		assertThat(jour(resA, jf).statut()).isEqualTo(StatutJourPresence.ABSENCE);
		assertThat(resA.joursFeries()).isZero();
		assertThat(resA.joursAbsence()).isEqualTo(27); // tous les 27 jours ouvrés d'octobre 2026

		// Cas A : valeurCellule = "ZERO" -> JOUR_FERIE_EXCLU, texte "0", pas d'absence
		Map<String, PolitiqueTempsTravail> polZero = Map.of(
				PolitiqueTempsTravail.cle(c, "REGIME_48H"),
				new PolitiqueTempsTravail(false, false, "ZERO", null, null, true, null));
		ResultatPeriodeCollaborateur resZero = calc.calculerCollaborateur(
				c, du, au, Map.of(), Set.of(jf), List.of(), List.of(), regimes, r48, au, polZero);
		assertThat(jour(resZero, jf).statut()).isEqualTo(StatutJourPresence.JOUR_FERIE_EXCLU);
		assertThat(jour(resZero, jf).texteCelluleExcel()).isEqualTo("0");
		assertThat(resZero.joursAbsence()).isEqualTo(26);

		// Cas B : comptabiliser=true, exporter=false, "RH" -> crédité 8h mais pas "JF" ni compté en nbJoursFeries
		Map<String, PolitiqueTempsTravail> polB = Map.of(
				PolitiqueTempsTravail.cle(c, "REGIME_48H"),
				new PolitiqueTempsTravail(true, false, "RH", null, null, true, null));
		ResultatPeriodeCollaborateur resB = calc.calculerCollaborateur(
				c, du, au, Map.of(), Set.of(jf), List.of(), List.of(), regimes, r48, au, polB);
		assertThat(jour(resB, jf).statut()).isEqualTo(StatutJourPresence.JOUR_FERIE_EXCLU);
		assertThat(jour(resB, jf).texteCelluleExcel()).isEqualTo("RH");
		assertThat(jour(resB, jf).heuresCreditees()).isEqualByComparingTo("8.00");
		assertThat(resB.joursFeries()).isZero();
		assertThat(resB.totalHnBrut()).isEqualByComparingTo("8.00");

		// FORFAIT_JOURS mois complet avec JF non crédité VIDE -> base 208 minorée de 8h = 200h, absence=26j (pas 27)
		Map<LocalDate, Long> tousOuvres = new HashMap<>();
		for (LocalDate d = du; !d.isAfter(au); d = d.plusDays(1)) {
			if (d.getDayOfWeek() != DayOfWeek.SUNDAY && !d.equals(jf)) {
				tousOuvres.put(d, 480L);
			}
		}
		Map<String, PolitiqueTempsTravail> polForfaitExclu = Map.of(
				PolitiqueTempsTravail.cle(c, "CADRE_26J"),
				new PolitiqueTempsTravail(false, false, "VIDE", null, null, true, null));
		ResultatPeriodeCollaborateur resForfait = calc.calculerCollaborateur(
				c, du, au, tousOuvres, Set.of(jf), List.of(), List.of(), regimes, cadre, au, polForfaitExclu);
		assertThat(resForfait.joursAbsence()).isZero();
		assertThat(resForfait.joursFeries()).isZero();
		assertThat(resForfait.heuresNormales()).isEqualByComparingTo("200.00");

		// FORFAIT_JOURS tranche partielle avec JF non crédité VIDE -> JF n'ajoute pas 8h
		LocalDate lun = LocalDate.of(2026, 10, 12);
		LocalDate dim = LocalDate.of(2026, 10, 18);
		ResultatPeriodeCollaborateur resForfaitPartiel = calc.calculerCollaborateur(
				c, lun, dim, tousOuvres, Set.of(jf), List.of(), List.of(), regimes, cadre, dim, polForfaitExclu);
		assertThat(resForfaitPartiel.heuresNormales()).isEqualByComparingTo("40.00"); // 5j * 8h, sans le jeudi JF

		// FORFAIT_JOURS mois complet avec JF non crédité "A" -> minoré une seule fois (200h, 1 absence)
		Map<String, PolitiqueTempsTravail> polForfaitA = Map.of(
				PolitiqueTempsTravail.cle(c, "CADRE_26J"),
				new PolitiqueTempsTravail(false, false, "A", null, null, true, null));
		ResultatPeriodeCollaborateur resForfaitA = calc.calculerCollaborateur(
				c, du, au, tousOuvres, Set.of(jf), List.of(), List.of(), regimes, cadre, au, polForfaitA);
		assertThat(resForfaitA.joursAbsence()).isEqualTo(1);
		assertThat(resForfaitA.heuresNormales()).isEqualByComparingTo("200.00");

		// Surcharges genererHeuresSup = false & seuilJourTravailleHeures = 4
		Map<String, PolitiqueTempsTravail> polSurcharges = Map.of(
				PolitiqueTempsTravail.cle(c, "REGIME_48H"),
				new PolitiqueTempsTravail(true, true, "VIDE", false, new BigDecimal("4.00"), true, null));
		Map<LocalDate, Long> minSemaine = new HashMap<>();
		for (int i = 0; i < 6; i++) {
			minSemaine.put(lun.plusDays(i), i == 0 ? 300L : 600L); // lun 5h (>4h), mar..sam 10h -> total 55h > 48h
		}
		ResultatPeriodeCollaborateur resSurcharges = calc.calculerCollaborateur(
				c, lun, dim, minSemaine, Set.of(), List.of(), List.of(), regimes, r48, dim, polSurcharges);
		assertThat(resSurcharges.joursTravailles()).isEqualTo(6); // lundi 5h compte grâce au seuil=4
		assertThat(resSurcharges.heuresNormales()).isEqualByComparingTo("48.00");
		assertThat(resSurcharges.heuresSup()).isEqualByComparingTo("0.00"); // bloqué par la politique
	}

	// ---- TempsTravailExcelService (scénario client complet avec lecture réelle .xlsx POI) -----------------------

	@Test
	void excel_scenarioClient_cadreAvecJf_48hSansJf_pointageJf_seuil4_sansHs_excluExport() throws Exception {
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

		UUID collabA = UUID.randomUUID(); // CADRE_26J avec JF
		UUID collabB = UUID.randomUUID(); // REGIME_48H sans JF (cellule vide)
		UUID collabBPointe = UUID.randomUUID(); // REGIME_48H sans JF mais pointe 8h le JF
		UUID collabSurcharge = UUID.randomUUID(); // seuil=4, genereHs=false, obs="Spécial"
		UUID collabExclu = UUID.randomUUID(); // inclureDansExportExcel=false
		List<UUID> tous = List.of(collabA, collabB, collabBPointe, collabSurcharge, collabExclu);

		when(affRepo.findAffectationsSurPeriode(any(), any(), any())).thenReturn(List.of(
				aff(collabA, cadre, LocalDate.of(2026, 1, 1), null)));
		when(refClient.affectations(tous)).thenReturn(List.of(
				new Affectation(collabA, UUID.randomUUID(), "M-A", "Alice", null, null, null),
				new Affectation(collabB, UUID.randomUUID(), "M-B", "Bob", null, null, null),
				new Affectation(collabBPointe, UUID.randomUUID(), "M-BP", "Bruno", null, null, null),
				new Affectation(collabSurcharge, UUID.randomUUID(), "M-S", "Sonia", null, null, null),
				new Affectation(collabExclu, UUID.randomUUID(), "M-E", "Exclu", null, null, null)));

		LocalDate jf = LocalDate.of(2026, 10, 15); // col 20 (6 + 14)
		when(refClient.calendrierPresence(any(), any(), any())).thenReturn(new CalendrierPresence(
				List.of("LUN", "MAR", "MER", "JEU", "VEN", "SAM"), List.of(jf), List.of()));

		List<LigneAvecJour> lignes = new ArrayList<>();
		// collabB pointe 8h le 01/10 (pas le 15/10 JF)
		lignes.add(ligne(collabB, LocalDate.of(2026, 10, 1), 480));
		// collabBPointe pointe 8h le 15/10 (JF)
		lignes.add(ligne(collabBPointe, jf, 480));
		// collabSurcharge : semaine du 19..24/10 : lun 5h + mar..sam 10h = 55h
		lignes.add(ligne(collabSurcharge, LocalDate.of(2026, 10, 19), 300));
		for (int i = 1; i < 6; i++) {
			lignes.add(ligne(collabSurcharge, LocalDate.of(2026, 10, 19).plusDays(i), 600));
		}
		when(ttService.calculerAvecJours(any(), any(), any(), any())).thenReturn(lignes);

		Map<String, ResultatContexteRegle> resultatsMoteur = new LinkedHashMap<>();
		resultatsMoteur.put(PolitiqueTempsTravail.cle(collabA, "CADRE_26J"),
				resultatRegle(true, true, "VIDE", null, null, true, null));
		resultatsMoteur.put(PolitiqueTempsTravail.cle(collabB, "REGIME_48H"),
				resultatRegle(false, false, "VIDE", null, null, true, "Hors JF"));
		resultatsMoteur.put(PolitiqueTempsTravail.cle(collabBPointe, "REGIME_48H"),
				resultatRegle(false, false, "VIDE", null, null, true, "Hors JF"));
		resultatsMoteur.put(PolitiqueTempsTravail.cle(collabSurcharge, "REGIME_48H"),
				resultatRegle(true, true, "VIDE", false, 4, true, "Spécial"));
		resultatsMoteur.put(PolitiqueTempsTravail.cle(collabExclu, "REGIME_48H"),
				resultatRegle(true, true, "VIDE", null, null, false, null));

		when(wfClient.evaluerLotReglesTempsTravail(anyList())).thenReturn(Optional.of(
				new EvaluerLotReglesResponse(true, "MOTEUR", "REGLES_TEMPS_TRAVAIL", 1,
						"PREMIERE_CORRESPONDANCE", resultatsMoteur)));

		byte[] xlsx = excelService.exporter("2026-10", tous, null, null, null);
		try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
			Sheet sheet = wb.getSheet("Pointage 10-2026");
			assertThat(sheet).isNotNull();
			// Seulement 4 lignes collaborateurs (rows 3..6), collabExclu est exclu
			assertThat(sheet.getLastRowNum()).isEqualTo(6);

			// Row 3 : collabA (CADRE_26J) -> JF = "JF", col JF (42) = 1
			Row rowA = sheet.getRow(3);
			assertThat(rowA.getCell(0).getStringCellValue()).isEqualTo("M-A");
			assertThat(rowA.getCell(20).getStringCellValue()).isEqualTo("JF");
			assertThat(rowA.getCell(42).getNumericCellValue()).isEqualTo(1.0);

			// Row 4 : collabB (REGIME_48H sans JF) -> cellule vide "", JF = 0, TOTAL HN = 8.0 (sans 8h de JF), aucune erreur
			Row rowB = sheet.getRow(4);
			assertThat(rowB.getCell(0).getStringCellValue()).isEqualTo("M-B");
			assertThat(rowB.getCell(20).getStringCellValue()).isEmpty();
			assertThat(rowB.getCell(38).getCellType()).isEqualTo(CellType.FORMULA);
			assertThat(rowB.getCell(38).getCachedFormulaResultType()).isEqualTo(CellType.NUMERIC);
			assertThat(rowB.getCell(38).getNumericCellValue()).isEqualTo(8.0);
			assertThat(rowB.getCell(39).getNumericCellValue()).isEqualTo(8.0);
			assertThat(rowB.getCell(42).getNumericCellValue()).isEqualTo(0.0);
			assertThat(rowB.getCell(43).getStringCellValue()).isEqualTo("Hors JF");

			// Row 5 : collabBPointe -> a pointé 8h le JF -> cellule = 8.0, JOUR TRAVAILLE = 1, TOTAL HN = 8.0
			Row rowBP = sheet.getRow(5);
			assertThat(rowBP.getCell(0).getStringCellValue()).isEqualTo("M-BP");
			assertThat(rowBP.getCell(20).getNumericCellValue()).isEqualTo(8.0);
			assertThat(rowBP.getCell(37).getNumericCellValue()).isEqualTo(1.0);
			assertThat(rowBP.getCell(38).getNumericCellValue()).isEqualTo(8.0);

			// Row 6 : collabSurcharge -> COUNTIF(..., ">4") = 6, HS 175% = 0, Observation contient "Spécial"
			Row rowS = sheet.getRow(6);
			assertThat(rowS.getCell(0).getStringCellValue()).isEqualTo("M-S");
			assertThat(rowS.getCell(37).getCellFormula()).contains("\">4\"");
			assertThat(rowS.getCell(37).getNumericCellValue()).isEqualTo(6.0);
			assertThat(rowS.getCell(41).getNumericCellValue()).isEqualTo(0.0);
			assertThat(rowS.getCell(43).getStringCellValue()).isEqualTo("Spécial");
		}
	}

	@Test
	void resilience_moteurIndisponibleOuInactif_comportementStandardIdentique() throws Exception {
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
		when(regimeRepo.findAll()).thenReturn(List.of(r48));
		when(affRepo.findAffectationsSurPeriode(any(), any(), any())).thenReturn(List.of());

		UUID c = UUID.randomUUID();
		when(refClient.affectations(List.of(c))).thenReturn(List.of(
				new Affectation(c, UUID.randomUUID(), "M-1", "Standard", null, null, null)));
		LocalDate jf = LocalDate.of(2026, 10, 15);
		when(refClient.calendrierPresence(any(), any(), any())).thenReturn(new CalendrierPresence(
				List.of("LUN", "MAR", "MER", "JEU", "VEN", "SAM"), List.of(jf), List.of()));
		when(ttService.calculerAvecJours(any(), any(), any(), any())).thenReturn(List.of());

		when(wfClient.evaluerLotReglesTempsTravail(anyList())).thenReturn(Optional.empty());
		byte[] xlsx = excelService.exporter("2026-10", List.of(c), null, null, null);
		try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
			Row r = wb.getSheet("Pointage 10-2026").getRow(3);
			assertThat(r.getCell(20).getStringCellValue()).isEqualTo("JF");
			assertThat(r.getCell(38).getNumericCellValue()).isEqualTo(8.0);
			assertThat(r.getCell(42).getNumericCellValue()).isEqualTo(1.0);
		}
	}

	@Test
	void tempsTravailService_synthese_appliqueReglesTempsTravail() {
		PresencePointageRepository pointageRepo = mock(PresencePointageRepository.class);
		PresenceSiteRepository siteRepo = mock(PresenceSiteRepository.class);
		PresenceHeuresSupJourRepository hsJourRepo = mock(PresenceHeuresSupJourRepository.class);
		PresenceHeuresSupDemandeRepository hsDemandeRepo = mock(PresenceHeuresSupDemandeRepository.class);
		ReferentielClient ref = mock(ReferentielClient.class);
		PresenceRegimeTravailRepository regimeRepo = mock(PresenceRegimeTravailRepository.class);
		PresenceCollaborateurRegimeRepository affRepo = mock(PresenceCollaborateurRegimeRepository.class);
		PresenceWorkflowMoteurClient wfClient = mock(PresenceWorkflowMoteurClient.class);

		PresenceProperties props = new PresenceProperties();
		Clock clock = Clock.fixed(
				LocalDateTime.of(2026, 10, 20, 10, 0).atZone(ClockConfig.ZONE_TUNIS).toInstant(), ClockConfig.ZONE_TUNIS);
		CalculHebdoRegimeService calcService = new CalculHebdoRegimeService(regimeRepo, affRepo);
		ReglesTempsTravailService reglesService = new ReglesTempsTravailService(wfClient, regimeRepo, affRepo);

		TempsTravailService service = new TempsTravailService(pointageRepo, siteRepo, hsJourRepo, hsDemandeRepo,
				ref, props, ParametresTestSupport.depuis(props), clock, calcService);
		service.setReglesTempsTravailService(reglesService);

		PresenceRegimeTravail r48 = regime("REGIME_48H", ModeCalculRegime.HEBDOMADAIRE, "48.00", null, "8.00", true);
		when(regimeRepo.findAll()).thenReturn(List.of(r48));
		when(affRepo.findAffectationsSurPeriode(any(), any(), any())).thenReturn(List.of());

		UUID collab = UUID.randomUUID();
		UUID siteId = UUID.randomUUID();
		PresenceSite site = new PresenceSite();
		site.setId(siteId);
		site.setCode("S1");
		site.setLibelle("Site 1");

		PresencePointage entree = new PresencePointage();
		entree.setId(UUID.randomUUID());
		entree.setCollaborateurId(collab.toString());
		entree.setSiteId(siteId);
		entree.setType(PointageType.ENTREE);
		entree.setStatut(PointageStatut.VALIDE);
		entree.setServerTs(LocalDateTime.of(2026, 10, 12, 8, 0).atZone(ClockConfig.ZONE_TUNIS).toInstant());

		PresencePointage sortie = new PresencePointage();
		sortie.setId(UUID.randomUUID());
		sortie.setCollaborateurId(collab.toString());
		sortie.setSiteId(siteId);
		sortie.setType(PointageType.SORTIE);
		sortie.setStatut(PointageStatut.VALIDE);
		sortie.setServerTs(LocalDateTime.of(2026, 10, 12, 16, 0).atZone(ClockConfig.ZONE_TUNIS).toInstant());

		when(pointageRepo.findAll(anySpec(), any(Sort.class))).thenReturn(List.of(entree, sortie));
		when(siteRepo.findAllById(any())).thenReturn(List.of(site));
		when(hsJourRepo.findAll(anyJourSpec())).thenReturn(List.of());
		when(ref.affectations(any())).thenReturn(List.of(
				new Affectation(collab, UUID.randomUUID(), "M-1", "Bob",
						"Dir", "Dep", "Svc", "Ingénieur", "Unité A",
						"Bob", "Martin", "Développeur", "CADRE", "Qualification RH", "CHANTIER_NORD")));
		// 15/10 férié, exclu par le moteur -> synthèse = 480 min (8h), PAS 960 min (16h)
		when(ref.calendrierPresence(any(), any(), any())).thenReturn(new CalendrierPresence(
				List.of("LUN", "MAR", "MER", "JEU", "VEN", "SAM"), List.of(LocalDate.of(2026, 10, 15)), List.of()));
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<ContexteRegleTempsTravail>> captor = ArgumentCaptor.forClass(List.class);
		when(wfClient.evaluerLotReglesTempsTravail(captor.capture())).thenReturn(Optional.of(
				new EvaluerLotReglesResponse(true, "MOTEUR", "REGLES_TEMPS_TRAVAIL", 1, "PREMIERE_CORRESPONDANCE",
						Map.of(PolitiqueTempsTravail.cle(collab, "REGIME_48H"),
								resultatRegle(false, false, "VIDE", null, null, true, null)))));

		TempsTravailResponse resp = service.consulter(
				LocalDate.of(2026, 10, 12), LocalDate.of(2026, 10, 18), null, null, null, null, 0, 50);
		assertThat(resp.synthese()).singleElement().satisfies(s -> {
			assertThat(s.minutesNormales()).isEqualTo(480L);
			assertThat(s.minutesHeuresSup()).isZero();
		});
		assertThat(captor.getValue()).singleElement().satisfies(ctx -> {
			assertThat(ctx.variables().get("direction")).isEqualTo("Dir");
			assertThat(ctx.variables().get("departement")).isEqualTo("Dep");
			assertThat(ctx.variables().get("service")).isEqualTo("Svc");
			assertThat(ctx.variables().get("qualification")).isEqualTo("CADRE");
			assertThat(ctx.variables().get("affectation")).isEqualTo("CHANTIER_NORD");
		});
		verify(wfClient, times(1)).evaluerLotReglesTempsTravail(anyList());
		verify(ref, never()).membresDeUnite(any());
	}

	// ---- Helpers ------------------------------------------------------------------------------------------------

	@SuppressWarnings("unchecked")
	private static Specification<PresencePointage> anySpec() {
		return any(Specification.class);
	}

	@SuppressWarnings("unchecked")
	private static Specification<PresenceHeuresSupJour> anyJourSpec() {
		return any(Specification.class);
	}

	private static JourCalcule jour(ResultatPeriodeCollaborateur res, LocalDate d) {
		return res.jours().stream().filter(j -> j.date().equals(d)).findFirst().orElseThrow();
	}

	private static ResultatContexteRegle resultatRegle(
			boolean comptabiliserJf,
			boolean exporterJf,
			String valeurCellule,
			Boolean genererHs,
			Number seuil,
			boolean inclureExport,
			String obs) {
		Map<String, Object> actions = new HashMap<>();
		actions.put("comptabiliser_jour_ferie", comptabiliserJf);
		actions.put("exporter_jour_ferie_excel", exporterJf);
		actions.put("valeur_cellule_jf_exclu", valeurCellule);
		actions.put("generer_heures_sup", genererHs);
		actions.put("seuil_jour_travaille_heures", seuil);
		actions.put("inclure_dans_export_excel", inclureExport);
		actions.put("observation_excel", obs);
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
