package com.hr.referentiel.service;

import com.hr.referentiel.client.WorkflowMoteurClient;
import com.hr.referentiel.client.WorkflowMoteurClient.EvaluerLotReglesResponse;
import com.hr.referentiel.client.WorkflowMoteurClient.ResultatContexteRegle;
import com.hr.referentiel.domain.TypeDemandeAdministrativeRh;
import com.hr.referentiel.dto.DemandeAdministrativeRhCreationRequest;
import com.hr.referentiel.dto.DemandeAdministrativeRhResponse;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.entity.DemandeAdministrativeRh;
import com.hr.referentiel.entity.SoldeConge;
import com.hr.referentiel.entity.UniteOrganisation;
import com.hr.referentiel.kafka.RhNotificationPublisher;
import com.hr.referentiel.repository.CollaborateurRepository;
import com.hr.referentiel.repository.DemandeAdminWorkflowHistoryRepository;
import com.hr.referentiel.repository.DemandeAdministrativeRhRepository;
import com.hr.referentiel.repository.JourFerieRepository;
import com.hr.referentiel.repository.UniteOrganisationRepository;
import com.hr.referentiel.web.ReferentielMetierException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReglesCongesLotR2Test {

	// Lundi 28 décembre 2026
	private static final LocalDate AUJOURDHUI = LocalDate.of(2026, 12, 28);
	private static final Clock HORLOGE = Clock.fixed(Instant.parse("2026-12-28T09:00:00Z"), ZoneOffset.UTC);

	@Mock
	private WorkflowMoteurClient workflowClient;
	@Mock
	private UniteOrganisationRepository uniteRepository;
	@Mock
	private DemandeAdministrativeRhRepository demandeRepo;
	@Mock
	private CollaborateurRepository collaborateurRepository;
	@Mock
	private CollaborateurConnecteService collaborateurConnecteService;
	@Mock
	private DemandeAdministrativeValidationService validationService;
	@Mock
	private RhNotificationPublisher notificationPublisher;
	@Mock
	private DemandeAdminWorkflowHistoryRepository workflowHistoryRepository;
	@Mock
	private NumeroLisibleService numeroLisibleService;
	@Mock
	private ParametreService parametreService;
	@Mock
	private AnnulationCongeService annulationCongeService;
	@Mock
	private ChampsDecideurSolde champsDecideurSolde;
	@Mock
	private AuteurParametreResolver auteurResolver;
	@Mock
	private JourFerieService jourFerieService;
	@Mock
	private SoldeCongeService soldeService;
	@Mock
	private JourFerieRepository jourFerieRepository;
	@Mock
	private SocieteParametresService societeParametresService;

	private ReglesMetierCacheReferentiel cache;
	private ReglesCongesService reglesCongesService;
	private CongeDecompteService congeDecompteService;
	private DemandeAdministrativeRhService service;
	private Collaborateur demandeur;
	private SoldeConge solde;
	private Jwt jwt;

	@BeforeEach
	void setUp() {
		cache = new ReglesMetierCacheReferentiel();
		reglesCongesService = new ReglesCongesService(workflowClient, cache, uniteRepository, HORLOGE);
		congeDecompteService = new CongeDecompteService(
				jourFerieService, soldeService, demandeRepo, jourFerieRepository, societeParametresService);
		service = new DemandeAdministrativeRhService(
				demandeRepo,
				collaborateurRepository,
				collaborateurConnecteService,
				validationService,
				notificationPublisher,
				workflowHistoryRepository,
				numeroLisibleService,
				parametreService,
				congeDecompteService,
				annulationCongeService,
				champsDecideurSolde,
				auteurResolver,
				null, null, null, null, null,
				reglesCongesService,
				HORLOGE);

		jwt = Jwt.withTokenValue("tok")
				.header("alg", "none")
				.subject("M-1")
				.issuedAt(Instant.parse("2026-12-28T08:00:00Z"))
				.expiresAt(Instant.parse("2026-12-28T12:00:00Z"))
				.build();

		UniteOrganisation dep = new UniteOrganisation();
		dep.setId(UUID.randomUUID());
		dep.setLibelle("Département Operations");
		dep.setTypeNoeud("Département");

		demandeur = new Collaborateur();
		demandeur.setId(UUID.randomUUID());
		demandeur.setPrenom("Sami");
		demandeur.setNom("Trabelsi");
		demandeur.setStatut("ACTIF");
		demandeur.setProfilAcces("COLLABORATEUR");
		demandeur.setUnite(dep);

		solde = new SoldeConge();
		solde.setCollaborateurId(demandeur.getId());
		solde.setAcquis(BigDecimal.ZERO);

		lenient().when(collaborateurConnecteService.exigerCollaborateur(jwt)).thenReturn(demandeur);
		lenient().when(collaborateurRepository.findDetailById(demandeur.getId())).thenReturn(Optional.of(demandeur));
		lenient().when(validationService.validerContenu(eq(TypeDemandeAdministrativeRh.CONGE), any()))
				.thenAnswer(i -> String.valueOf(((Map<?, ?>) i.getArgument(1)).get("type_conge")).trim().toUpperCase());
		lenient().when(validationService.validerContenu(eq(TypeDemandeAdministrativeRh.CONGE), any(), any()))
				.thenAnswer(i -> String.valueOf(((Map<?, ?>) i.getArgument(1)).get("type_conge")).trim().toUpperCase());
		lenient().when(numeroLisibleService.attribuer(any(), any())).thenReturn("DEM-202612-0001");
		lenient().when(parametreService.libelleOuDefaut(eq("TYPE_CONGE"), any())).thenReturn("Congé annuel");
		lenient().when(jourFerieService.datesActives()).thenReturn(Set.of());
		lenient().when(societeParametresService.baseDecompteCongeCourante())
				.thenReturn(com.hr.referentiel.domain.BaseDecompteConge.JOURS_TRAVAILLES);
		lenient().when(societeParametresService.joursTravaillesCourants()).thenReturn(Set.of());
		lenient().when(societeParametresService.soldeAcquisMinimum()).thenReturn(BigDecimal.ZERO);
		lenient().when(soldeService.verrouiller(demandeur.getId())).thenReturn(solde);
		lenient().when(soldeService.reserve(demandeur.getId())).thenReturn(BigDecimal.ZERO);
		lenient().when(soldeService.acquis(demandeur.getId())).thenAnswer(i -> solde.getAcquis());
		lenient().when(demandeRepo.findPourChevauchement(any(), any(), any())).thenReturn(List.of());
		lenient().when(demandeRepo.save(any())).thenAnswer(i -> {
			DemandeAdministrativeRh d = i.getArgument(0);
			if (d.getId() == null) {
				d.setId(UUID.randomUUID());
			}
			return d;
		});
	}

	@Test
	@DisplayName("PolitiqueConges.depuisActions : parsing, bornes et soldeMinFige")
	void politiqueCongesParsingEtBornes() {
		PolitiqueConges p = PolitiqueConges.depuisActions(Map.of(
				"delai_prevenance_jours", 250,
				"autoriser_demande_retroactive", false,
				"delai_max_retroactif_jours", 120,
				"piece_jointe_obligatoire", true,
				"duree_max_consecutifs_jours", "10.5",
				"autoriser_solde_negatif", true,
				"plafond_solde_negatif_jours", 45));

		assertThat(p.delaiPrevenanceJours()).isEqualTo(180);
		assertThat(p.autoriserDemandeRetroactive()).isFalse();
		assertThat(p.delaiMaxRetroactifJours()).isEqualTo(90);
		assertThat(p.pieceJointeObligatoire()).isTrue();
		assertThat(p.dureeMaxConsecutifsJours()).isEqualByComparingTo("10.5");
		assertThat(p.plafondSoldeNegatifJours()).isEqualByComparingTo("30");
		assertThat(p.soldeMinFige()).isEqualByComparingTo("-30");

		assertThat(PolitiqueConges.STANDARD.soldeMinFige()).isNull();
	}

	@Test
	@DisplayName("Délai de prévenance insuffisant -> 422 DELAI_PREVENANCE_INSUFFISANT")
	void delaiPrevenanceInsuffisant() {
		repondreRegle("ANNUEL", Map.of("delai_prevenance_jours", 7));

		DemandeAdministrativeRhCreationRequest req = reqConge("ANNUEL", AUJOURDHUI.plusDays(3), AUJOURDHUI.plusDays(4));

		ReferentielMetierException ex = assertThrows(ReferentielMetierException.class, () -> service.creer(req, jwt));
		assertThat(ex.getHttpStatus()).isEqualTo(422);
		assertThat(ex.getCode()).isEqualTo("DELAI_PREVENANCE_INSUFFISANT");
		verify(demandeRepo, never()).save(any());
	}

	@Test
	@DisplayName("Demande rétroactive interdite -> 422 DEMANDE_RETROACTIVE_INTERDITE")
	void demandeRetroactiveInterdite() {
		repondreRegle("ANNUEL", Map.of("autoriser_demande_retroactive", false));

		DemandeAdministrativeRhCreationRequest req = reqConge("ANNUEL", AUJOURDHUI.minusDays(2), AUJOURDHUI.minusDays(1));

		ReferentielMetierException ex = assertThrows(ReferentielMetierException.class, () -> service.creer(req, jwt));
		assertThat(ex.getHttpStatus()).isEqualTo(422);
		assertThat(ex.getCode()).isEqualTo("DEMANDE_RETROACTIVE_INTERDITE");
	}

	@Test
	@DisplayName("Demande rétroactive au-delà du délai max -> 422 DEMANDE_RETROACTIVE_INTERDITE")
	void demandeRetroactiveDepasseDelaiMax() {
		repondreRegle("ANNUEL", Map.of("autoriser_demande_retroactive", true, "delai_max_retroactif_jours", 5));

		DemandeAdministrativeRhCreationRequest req = reqConge("ANNUEL", AUJOURDHUI.minusDays(8), AUJOURDHUI.minusDays(7));

		ReferentielMetierException ex = assertThrows(ReferentielMetierException.class, () -> service.creer(req, jwt));
		assertThat(ex.getHttpStatus()).isEqualTo(422);
		assertThat(ex.getCode()).isEqualTo("DEMANDE_RETROACTIVE_INTERDITE");
	}

	@Test
	@DisplayName("Pièce jointe obligatoire -> 422 PIECE_JOINTE_OBLIGATOIRE")
	void pieceJointeObligatoire() {
		repondreRegle("MALADIE", Map.of("piece_jointe_obligatoire", true));

		DemandeAdministrativeRhCreationRequest req = reqConge("MALADIE", AUJOURDHUI.plusDays(1), AUJOURDHUI.plusDays(2));

		ReferentielMetierException ex = assertThrows(ReferentielMetierException.class, () -> service.creer(req, jwt));
		assertThat(ex.getHttpStatus()).isEqualTo(422);
		assertThat(ex.getCode()).isEqualTo("PIECE_JOINTE_OBLIGATOIRE");
	}

	@Test
	@DisplayName("Durée maximale dépassée -> 422 DUREE_MAX_CONGE_DEPASSEE")
	void dureeMaxConsecutifsDepassee() {
		solde.setAcquis(new BigDecimal("20"));
		repondreRegle("ANNUEL", Map.of("duree_max_consecutifs_jours", 3));

		// Du lundi 28/12 au jeudi 31/12 = 4 jours ouvrés
		DemandeAdministrativeRhCreationRequest req = reqConge("ANNUEL", AUJOURDHUI, AUJOURDHUI.plusDays(3));

		ReferentielMetierException ex = assertThrows(ReferentielMetierException.class, () -> service.creer(req, jwt));
		assertThat(ex.getHttpStatus()).isEqualTo(422);
		assertThat(ex.getCode()).isEqualTo("DUREE_MAX_CONGE_DEPASSEE");
	}

	@Test
	@DisplayName("B1 : ReglesCongesService émet les 14 clés exactes et canonise type_conge en minuscules")
	void quatorzeClesExactesEtCanonisationTypeConge() {
		solde.setAcquis(new BigDecimal("15"));
		when(soldeService.reserve(demandeur.getId())).thenReturn(new BigDecimal("2"));
		repondreRegle("ANNUEL", Map.of("delai_prevenance_jours", 10));

		// type_conge envoyé en minuscules avec espaces -> doit être canonisé en "ANNUEL" et bloqué
		DemandeAdministrativeRhCreationRequest req = reqConge("  annuel  ", AUJOURDHUI.plusDays(2), AUJOURDHUI.plusDays(4));
		ReferentielMetierException ex = assertThrows(ReferentielMetierException.class, () -> service.creer(req, jwt));
		assertThat(ex.getCode()).isEqualTo("DELAI_PREVENANCE_INSUFFISANT");

		@SuppressWarnings("unchecked")
		org.mockito.ArgumentCaptor<List<WorkflowMoteurClient.ContexteEvaluationRegle>> captor =
				org.mockito.ArgumentCaptor.forClass(List.class);
		verify(workflowClient).evaluerLotRegles(eq("REGLES_CONGES"), captor.capture());
		Map<String, Object> vars = captor.getValue().get(0).variables();
		assertThat(vars.keySet()).containsExactlyInAnyOrder(
				"type_conge",
				"jours_decomptes",
				"jours_calendaires",
				"delai_prevenance_jours",
				"est_demande_retroactive",
				"solde_disponible_avant",
				"piece_jointe_fournie",
				"direction",
				"departement",
				"service",
				"demandeur_profil_acces",
				"demandeur_type_noeud",
				"demandeur_anciennete_mois",
				"demandeur_est_manager");
		assertThat(vars)
				.containsEntry("type_conge", "ANNUEL")
				.containsEntry("jours_calendaires", 3L)
				.containsEntry("delai_prevenance_jours", 2L)
				.containsEntry("est_demande_retroactive", false)
				.containsEntry("piece_jointe_fournie", false)
				.containsEntry("demandeur_type_noeud", "DEPARTEMENT");
		assertThat((BigDecimal) vars.get("solde_disponible_avant")).isEqualByComparingTo("13");
		assertThat((BigDecimal) vars.get("jours_decomptes")).isEqualByComparingTo("3");
	}

	@Test
	@DisplayName("B3 : piece_jointe_obligatoire=false dans REGLES_CONGES dispense explicitement de PJ même si TYPE_CONGE l'exige")
	void pieceJointeDispenseeParRegle() {
		repondreRegle("MALADIE", Map.of("piece_jointe_obligatoire", false));
		DemandeAdministrativeRhCreationRequest req = reqConge("MALADIE", AUJOURDHUI.plusDays(1), AUJOURDHUI.plusDays(2));

		DemandeAdministrativeRhResponse resp = service.creer(req, jwt);
		assertThat(resp).isNotNull();
		// 1 fois en txLecture (base 400 sans PJ) + 1 fois en txEcriture avec surcharge explicite FALSE
		verify(validationService, org.mockito.Mockito.times(2))
				.validerContenu(eq(TypeDemandeAdministrativeRh.CONGE), any(), eq(Boolean.FALSE));

		// Vérification directe sur DemandeAdministrativeValidationService réel :
		DemandeAdministrativeValidationService vraiValidateur = new DemandeAdministrativeValidationService(parametreService);
		when(parametreService.lire("TYPE_CONGE", "MALADIE")).thenReturn(Optional.of(
				new com.hr.referentiel.service.ParametresCache.ParametreVue(
						"TYPE_CONGE", "MALADIE", com.hr.referentiel.domain.NatureParametre.VALEUR,
						"Congé maladie", null, null, 2, true, false, null, true, false)));
		// Sans surcharge (null) -> 422 CERTIFICAT_OBLIGATOIRE
		ReferentielMetierException ex = assertThrows(ReferentielMetierException.class,
				() -> vraiValidateur.validerContenu(TypeDemandeAdministrativeRh.CONGE, req.getContenu(), null));
		assertThat(ex.getCode()).isEqualTo("CERTIFICAT_OBLIGATOIRE");
		// Avec surcharge false -> accepté
		assertThat(vraiValidateur.validerContenu(TypeDemandeAdministrativeRh.CONGE, req.getContenu(), Boolean.FALSE))
				.isEqualTo("MALADIE");
		// Avec surcharge true -> 422 PIECE_JOINTE_OBLIGATOIRE
		ReferentielMetierException ex2 = assertThrows(ReferentielMetierException.class,
				() -> vraiValidateur.validerContenu(TypeDemandeAdministrativeRh.CONGE, req.getContenu(), Boolean.TRUE));
		assertThat(ex2.getCode()).isEqualTo("PIECE_JOINTE_OBLIGATOIRE");
	}

	@Test
	@DisplayName("Q3 + m1 : découvert figé (_solde_min_autorise) stocké en entité mais masqué dans la réponse API")
	void q3DecouvertFigeEtAntiUsurpation() {
		solde.setAcquis(BigDecimal.ZERO);
		// Paramètre société interdit le découvert (0), mais la règle autorise -5 jours
		when(societeParametresService.soldeAcquisMinimum()).thenReturn(BigDecimal.ZERO);
		repondreRegle("ANNUEL", Map.of("autoriser_solde_negatif", true, "plafond_solde_negatif_jours", 5));

		// Le client tente d'injecter un _solde_min_autorise frauduleux (-999)
		DemandeAdministrativeRhCreationRequest req = reqConge("ANNUEL", AUJOURDHUI, AUJOURDHUI.plusDays(3)); // 4 jours
		req.getContenu().put(CongeDecompteService.CLE_SOLDE_MIN_AUTORISE, -999);

		org.mockito.ArgumentCaptor<DemandeAdministrativeRh> savedCaptor =
				org.mockito.ArgumentCaptor.forClass(DemandeAdministrativeRh.class);
		DemandeAdministrativeRhResponse resp = service.creer(req, jwt);
		verify(demandeRepo).save(savedCaptor.capture());

		// m1 : aucune clé interne préfixée par '_' exposée dans la réponse API
		assertThat(resp.getContenu()).doesNotContainKey(CongeDecompteService.CLE_SOLDE_MIN_AUTORISE);
		// Q3 : l'entité persistée conserve bien le plancher figé -5 (et pas -999)
		DemandeAdministrativeRh saved = savedCaptor.getValue();
		assertThat(saved.getContenu()).containsKey(CongeDecompteService.CLE_SOLDE_MIN_AUTORISE);
		assertThat(new BigDecimal(String.valueOf(saved.getContenu().get(CongeDecompteService.CLE_SOLDE_MIN_AUTORISE))))
				.isEqualByComparingTo("-5");

		// Même à la revalidation lecture seule avec un paramètre société resté à 0, la demande garde son découvert figé -5
		congeDecompteService.controlerValidationLectureSeule(saved);

		// Et sans valeur figée, le repli reste sur soldeAcquisMinimum() (= 0) -> refus 422 SOLDE_INSUFFISANT
		saved.getContenu().remove(CongeDecompteService.CLE_SOLDE_MIN_AUTORISE);
		ReferentielMetierException ex = assertThrows(ReferentielMetierException.class,
				() -> congeDecompteService.controlerValidationLectureSeule(saved));
		assertThat(ex.getCode()).isEqualTo("SOLDE_INSUFFISANT");
	}

	@Test
	@DisplayName("Résilience : si svc-workflow est injoignable, repli STANDARD sans bloquer la création")
	void resiliencePanneWorkflow() {
		solde.setAcquis(new BigDecimal("10"));
		when(workflowClient.evaluerLotRegles(eq("REGLES_CONGES"), anyList())).thenReturn(Optional.empty());

		DemandeAdministrativeRhCreationRequest req = reqConge("ANNUEL", AUJOURDHUI, AUJOURDHUI.plusDays(1));
		DemandeAdministrativeRhResponse resp = service.creer(req, jwt);

		assertThat(resp).isNotNull();
		assertThat(resp.getContenu()).doesNotContainKey(CongeDecompteService.CLE_SOLDE_MIN_AUTORISE);
		verify(demandeRepo).save(any());
	}

	private void repondreRegle(String typeConge, Map<String, Object> actions) {
		String cle = PolitiqueConges.cle(demandeur.getId(), typeConge);
		when(workflowClient.evaluerLotRegles(eq("REGLES_CONGES"), anyList()))
				.thenReturn(Optional.of(new EvaluerLotReglesResponse(
						true, "MOTEUR", "CONGE", 1, "PREMIERE_CORRESPONDANCE",
						Map.of(cle, new ResultatContexteRegle(List.of("R1"), List.of("R1"), false, actions)))));
	}

	private static DemandeAdministrativeRhCreationRequest reqConge(String type, LocalDate debut, LocalDate fin) {
		DemandeAdministrativeRhCreationRequest req = new DemandeAdministrativeRhCreationRequest();
		req.setTypeDemande(TypeDemandeAdministrativeRh.CONGE);
		Map<String, Object> contenu = new HashMap<>();
		contenu.put("type_conge", type);
		contenu.put("date_debut", debut.toString());
		contenu.put("date_fin", fin.toString());
		req.setContenu(contenu);
		return req;
	}
}
