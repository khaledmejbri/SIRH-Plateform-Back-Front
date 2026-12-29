package com.hr.referentiel.service;

import com.hr.referentiel.client.WorkflowMoteurClient;
import com.hr.referentiel.client.WorkflowMoteurClient.ContexteEvaluationRegle;
import com.hr.referentiel.client.WorkflowMoteurClient.EvaluerLotReglesResponse;
import com.hr.referentiel.client.WorkflowMoteurClient.ResultatContexteRegle;
import com.hr.referentiel.domain.OrigineDemandeFormationRh;
import com.hr.referentiel.domain.StatutDemandeFormationRh;
import com.hr.referentiel.dto.DemandeFormationCreationRequest;
import com.hr.referentiel.dto.DemandeFormationRhResponse;
import com.hr.referentiel.dto.WorkflowInterneDtos.CollaborateurSimulationDto;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.entity.DemandeFormationRh;
import com.hr.referentiel.entity.UniteOrganisation;
import com.hr.referentiel.kafka.RhNotificationPublisher;
import com.hr.referentiel.repository.CollaborateurRepository;
import com.hr.referentiel.repository.DemandeAdministrativeRhRepository;
import com.hr.referentiel.repository.DemandeFormationRhRepository;
import com.hr.referentiel.repository.FonctionAffectationRepository;
import com.hr.referentiel.repository.FonctionRepository;
import com.hr.referentiel.repository.FormationWorkflowHistoryRepository;
import com.hr.referentiel.repository.UniteOrganisationRepository;
import com.hr.referentiel.web.ReferentielMetierException;
import com.hr.referentiel.web.WorkflowReferentielInterneController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReglesFormationsLotR3Test {

	private static final LocalDate AUJOURDHUI = LocalDate.of(2026, 12, 28);
	private static final Clock HORLOGE = Clock.fixed(Instant.parse("2026-12-28T09:00:00Z"), ZoneOffset.UTC);

	@Mock
	private WorkflowMoteurClient workflowClient;
	@Mock
	private UniteOrganisationRepository uniteRepository;
	@Mock
	private DemandeFormationRhRepository formationRepository;
	@Mock
	private CollaborateurRepository collaborateurRepository;
	@Mock
	private CollaborateurConnecteService collaborateurConnecteService;
	@Mock
	private RhNotificationPublisher notificationPublisher;
	@Mock
	private FormationWorkflowHistoryRepository historyRepository;
	@Mock
	private NumeroLisibleService numeroLisibleService;
	@Mock
	private ParametreService parametreService;
	@Mock
	private FonctionRepository fonctionRepository;
	@Mock
	private FonctionAffectationRepository affectationRepository;
	@Mock
	private DemandeAdministrativeRhRepository demandeAdminRepository;
	@Mock
	private SocieteParametresService societeParametresService;
	@Mock
	private JourFerieService jourFerieService;
	@Mock
	private IdentiteSocieteClient identiteSocieteClient;
	@Mock
	private FonctionService fonctionService;

	private ReglesMetierCacheReferentiel cache;
	private ReglesFormationsService reglesFormationsService;
	private DemandeFormationRhService formationService;
	private WorkflowResolutionService resolutionService;
	private WorkflowReferentielInterneController interneController;

	private UniteOrganisation direction;
	private UniteOrganisation departement;
	private UniteOrganisation serviceUnite;
	private Collaborateur demandeurRo;
	private Collaborateur cible;
	private Jwt jwt;

	private static PlatformTransactionManager txManagerAvecFlag() {
		return new PlatformTransactionManager() {
			@Override
			public TransactionStatus getTransaction(TransactionDefinition definition) {
				TransactionSynchronizationManager.setActualTransactionActive(true);
				return new SimpleTransactionStatus();
			}

			@Override
			public void commit(TransactionStatus status) {
				TransactionSynchronizationManager.setActualTransactionActive(false);
			}

			@Override
			public void rollback(TransactionStatus status) {
				TransactionSynchronizationManager.setActualTransactionActive(false);
			}
		};
	}

	@BeforeEach
	void setUp() {
		cache = new ReglesMetierCacheReferentiel();
		reglesFormationsService = new ReglesFormationsService(workflowClient, cache, uniteRepository, HORLOGE);
		formationService = new DemandeFormationRhService(
				formationRepository,
				collaborateurRepository,
				uniteRepository,
				collaborateurConnecteService,
				notificationPublisher,
				historyRepository,
				numeroLisibleService,
				parametreService,
				null, null, null, null,
				txManagerAvecFlag(),
				reglesFormationsService,
				HORLOGE);
		resolutionService = new WorkflowResolutionService(
				collaborateurRepository,
				uniteRepository,
				fonctionRepository,
				affectationRepository,
				demandeAdminRepository,
				societeParametresService,
				jourFerieService,
				identiteSocieteClient,
				HORLOGE);
		interneController = new WorkflowReferentielInterneController(resolutionService, fonctionService);

		direction = new UniteOrganisation();
		direction.setId(UUID.randomUUID());
		direction.setLibelle("Direction Générale Technique");
		direction.setTypeNoeud("Direction");
		direction.setActif(true);

		departement = new UniteOrganisation();
		departement.setId(UUID.randomUUID());
		departement.setLibelle("Département Operations");
		departement.setTypeNoeud("Département");
		departement.setParent(direction);
		departement.setActif(true);

		serviceUnite = new UniteOrganisation();
		serviceUnite.setId(UUID.randomUUID());
		serviceUnite.setLibelle("Service Logistique");
		serviceUnite.setTypeNoeud("Service");
		serviceUnite.setParent(departement);
		serviceUnite.setActif(true);

		demandeurRo = new Collaborateur();
		demandeurRo.setId(UUID.randomUUID());
		demandeurRo.setMatricule("MAT-RO-001");
		demandeurRo.setPrenom("Karim");
		demandeurRo.setNom("Zouari");
		demandeurRo.setStatut("ACTIF");
		demandeurRo.setProfilAcces("RO");
		demandeurRo.setDateRecrutement(AUJOURDHUI.minusMonths(10));
		demandeurRo.setUnite(serviceUnite);
		demandeurRo.setQualite("Chef équipe");
		demandeurRo.setAffectation("Site Nord");
		demandeurRo.setFamilleMetierCode("LOGISTIQUE");
		demandeurRo.setNiveauSeniorite("SENIOR");

		serviceUnite.setManager(demandeurRo);

		cible = new Collaborateur();
		cible.setId(UUID.randomUUID());
		cible.setMatricule("MAT-COL-002");
		cible.setPrenom("Amine");
		cible.setNom("Ben Ali");
		cible.setStatut("ACTIF");
		cible.setProfilAcces("COLLABORATEUR");
		cible.setDateRecrutement(AUJOURDHUI.minusMonths(24));
		cible.setUnite(serviceUnite);

		jwt = Jwt.withTokenValue("tok")
				.header("alg", "none")
				.subject("RO-1")
				.issuedAt(Instant.parse("2026-12-28T08:00:00Z"))
				.expiresAt(Instant.parse("2026-12-28T12:00:00Z"))
				.build();

		lenient().when(collaborateurConnecteService.exigerCollaborateur(jwt)).thenReturn(demandeurRo);
		lenient().when(collaborateurRepository.findDetailById(demandeurRo.getId())).thenReturn(Optional.of(demandeurRo));
		lenient().when(collaborateurRepository.findAllById(any())).thenReturn(List.of(cible));
		lenient().when(uniteRepository.findByManagerId(demandeurRo.getId())).thenReturn(List.of(serviceUnite));
		lenient().when(formationRepository.findByDemandeurIdOrderByCreeLeDesc(demandeurRo.getId())).thenReturn(List.of());
		lenient().when(numeroLisibleService.attribuer(any(), any())).thenReturn("FOR-202612-0001");
		lenient().when(parametreService.libelleOuInconnu(eq("STATUT_FORMATION"), any()))
				.thenAnswer(i -> i.getArgument(1));
		lenient().when(formationRepository.save(any())).thenAnswer(i -> {
			DemandeFormationRh d = i.getArgument(0);
			if (d.getId() == null) {
				d.setId(UUID.randomUUID());
			}
			return d;
		});
	}

	@AfterEach
	void clearTx() {
		TransactionSynchronizationManager.setActualTransactionActive(false);
	}

	@Test
	@DisplayName("PolitiqueFormations.depuisActions : parsing, bornes et valeur STANDARD")
	void politiqueFormationsParsingEtBornes() {
		PolitiqueFormations p = PolitiqueFormations.depuisActions(Map.of(
				"anciennete_min_mois", 200,
				"plafond_cout_formation", "2500000",
				"max_formations_par_an", 80,
				"delai_carence_jours", 500,
				"justification_obligatoire", "true"));

		assertThat(p.ancienneteMinMois()).isEqualTo(120);
		assertThat(p.plafondCoutFormation()).isEqualByComparingTo("1000000");
		assertThat(p.maxFormationsParAn()).isEqualTo(50);
		assertThat(p.delaiCarencesJours()).isEqualTo(365);
		assertThat(p.justificationObligatoire()).isTrue();

		PolitiqueFormations negatives = PolitiqueFormations.depuisActions(Map.of(
				"anciennete_min_mois", -5,
				"plafond_cout_formation", -100,
				"max_formations_par_an", -2,
				"delai_carence_jours", -10));
		assertThat(negatives.ancienneteMinMois()).isZero();
		assertThat(negatives.plafondCoutFormation()).isEqualByComparingTo("0");
		assertThat(negatives.maxFormationsParAn()).isZero();
		assertThat(negatives.delaiCarencesJours()).isZero();

		assertThat(PolitiqueFormations.depuisActions(Map.of())).isEqualTo(PolitiqueFormations.STANDARD);
		assertThat(PolitiqueFormations.STANDARD.plafondCoutFormation()).isNull();
		assertThat(PolitiqueFormations.STANDARD.maxFormationsParAn()).isNull();
		assertThat(PolitiqueFormations.STANDARD.justificationObligatoire()).isFalse();
	}

	@Test
	@DisplayName("ReglesFormationsService émet les 12 clés exactes hors transaction")
	void douzeVariablesExactesEtAppelHorsTx() {
		DemandeFormationRh approuvee = formationExistante(
				StatutDemandeFormationRh.INTEGREE_PLAN, new BigDecimal("1200"), LocalDate.of(2026, 3, 10));
		DemandeFormationRh enCours = formationExistante(
				StatutDemandeFormationRh.EN_COURS, new BigDecimal("800"), LocalDate.of(2026, 8, 1));
		DemandeFormationRh refusee = formationExistante(
				StatutDemandeFormationRh.REFUSEE, new BigDecimal("5000"), LocalDate.of(2026, 9, 1));
		DemandeFormationRh annulee = formationExistante(
				StatutDemandeFormationRh.ANNULEE, new BigDecimal("4000"), LocalDate.of(2026, 10, 1));
		DemandeFormationRh anneePrecedente = formationExistante(
				StatutDemandeFormationRh.INTEGREE_PLAN, new BigDecimal("3000"), LocalDate.of(2025, 11, 15));
		when(formationRepository.findByDemandeurIdOrderByCreeLeDesc(demandeurRo.getId()))
				.thenReturn(List.of(approuvee, enCours, refusee, annulee, anneePrecedente));

		when(workflowClient.evaluerLotRegles(eq("REGLES_FORMATIONS"), anyList())).thenAnswer(inv -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
			return Optional.of(reponseRegle(Map.of()));
		});

		DemandeFormationCreationRequest req = requeteValide();
		req.setDateSouhaiteeDebut(LocalDate.of(2027, 1, 10));
		req.setDateSouhaiteeFin(LocalDate.of(2027, 1, 12)); // 3 jours inclusifs
		req.setCoutEstime(new BigDecimal("1500.00"));

		DemandeFormationRhResponse resp = formationService.creer(req, jwt);
		assertThat(resp).isNotNull();

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<ContexteEvaluationRegle>> captor = ArgumentCaptor.forClass(List.class);
		verify(workflowClient).evaluerLotRegles(eq("REGLES_FORMATIONS"), captor.capture());
		Map<String, Object> vars = captor.getValue().get(0).variables();
		assertThat(vars.keySet()).containsExactlyInAnyOrder(
				"origine",
				"cout_estime",
				"duree_jours",
				"nb_formations_annee",
				"budget_cumule_annee",
				"direction",
				"departement",
				"service",
				"demandeur_profil_acces",
				"demandeur_type_noeud",
				"demandeur_anciennete_mois",
				"demandeur_est_manager");
		assertThat(vars)
				.containsEntry("origine", "RESPONSABLE_OPERATIONNEL")
				.containsEntry("duree_jours", 3)
				.containsEntry("nb_formations_annee", 2)
				.containsEntry("direction", "Direction Générale Technique")
				.containsEntry("departement", "Département Operations")
				.containsEntry("service", "Service Logistique")
				.containsEntry("demandeur_profil_acces", "RO")
				.containsEntry("demandeur_type_noeud", "SERVICE")
				.containsEntry("demandeur_anciennete_mois", 10L)
				.containsEntry("demandeur_est_manager", true);
		assertThat((BigDecimal) vars.get("cout_estime")).isEqualByComparingTo("1500.00");
		assertThat((BigDecimal) vars.get("budget_cumule_annee")).isEqualByComparingTo("2000");

		// Vérification duree_jours sans dates : ceil(10 / 8) = 2
		Map<String, Object> sansDates = reglesFormationsService.materialiserVariables(
				demandeurRo, "RESPONSABLE_OPERATIONNEL", new BigDecimal("500"), 2, 0, BigDecimal.ZERO);
		assertThat(sansDates).containsEntry("duree_jours", 2);
		assertThat(DemandeFormationRhService.calculerDureeJours(requeteSansDates(10))).isEqualTo(2);
	}

	@Test
	@DisplayName("Rejet 422 ANCIENNETE_INSUFFISANTE_FORMATION")
	void rejetAncienneteInsuffisante() {
		repondreRegle(Map.of("anciennete_min_mois", 12));

		ReferentielMetierException ex = assertThrows(
				ReferentielMetierException.class, () -> formationService.creer(requeteValide(), jwt));
		assertThat(ex.getHttpStatus()).isEqualTo(422);
		assertThat(ex.getCode()).isEqualTo("ANCIENNETE_INSUFFISANTE_FORMATION");
		verify(formationRepository, never()).save(any());
	}

	@Test
	@DisplayName("Rejet 422 COUT_FORMATION_DEPASSE")
	void rejetCoutDepasse() {
		repondreRegle(Map.of("plafond_cout_formation", 1000));
		DemandeFormationCreationRequest req = requeteValide();
		req.setCoutEstime(new BigDecimal("1500.00"));

		ReferentielMetierException ex = assertThrows(
				ReferentielMetierException.class, () -> formationService.creer(req, jwt));
		assertThat(ex.getHttpStatus()).isEqualTo(422);
		assertThat(ex.getCode()).isEqualTo("COUT_FORMATION_DEPASSE");
		verify(formationRepository, never()).save(any());
	}

	@Test
	@DisplayName("Rejet 422 QUOTA_FORMATIONS_ATTEINT")
	void rejetQuotaAtteint() {
		when(formationRepository.findByDemandeurIdOrderByCreeLeDesc(demandeurRo.getId()))
				.thenReturn(List.of(
						formationExistante(StatutDemandeFormationRh.INTEGREE_PLAN, BigDecimal.TEN, LocalDate.of(2026, 2, 1)),
						formationExistante(StatutDemandeFormationRh.EN_VALIDATION_RRH, BigDecimal.TEN, LocalDate.of(2026, 6, 1))));
		repondreRegle(Map.of("max_formations_par_an", 2));

		ReferentielMetierException ex = assertThrows(
				ReferentielMetierException.class, () -> formationService.creer(requeteValide(), jwt));
		assertThat(ex.getHttpStatus()).isEqualTo(422);
		assertThat(ex.getCode()).isEqualTo("QUOTA_FORMATIONS_ATTEINT");
		verify(formationRepository, never()).save(any());
	}

	@Test
	@DisplayName("Rejet 422 DELAI_CARENCE_FORMATION basé sur creeLe (Africa/Tunis) pour toute demande non refusée/annulée (M4)")
	void rejetDelaiCarence() {
		repondreRegle(Map.of("delai_carence_jours", 30));

		// Une demande REFUSEE ou ANNULEE récente ne bloque PAS la carence
		DemandeFormationRh refuseeRecente = formationExistante(
				StatutDemandeFormationRh.REFUSEE, BigDecimal.TEN, AUJOURDHUI.minusDays(5));
		refuseeRecente.setCreeLe(Instant.parse("2026-12-23T09:00:00Z"));
		DemandeFormationRh annuleeRecente = formationExistante(
				StatutDemandeFormationRh.ANNULEE, BigDecimal.TEN, AUJOURDHUI.minusDays(2));
		annuleeRecente.setCreeLe(Instant.parse("2026-12-26T09:00:00Z"));
		when(formationRepository.findByDemandeurIdOrderByCreeLeDesc(demandeurRo.getId()))
				.thenReturn(List.of(refuseeRecente, annuleeRecente));
		assertThat(formationService.creer(requeteValide(), jwt)).isNotNull();

		// Une demande EN_VALIDATION_RRH créée il y a 10 jours bloque la carence (même sans modifieLe ni date souhaitée récente)
		DemandeFormationRh enAttenteRecente = formationExistante(
				StatutDemandeFormationRh.EN_VALIDATION_RRH, BigDecimal.TEN, AUJOURDHUI.minusDays(90));
		enAttenteRecente.setCreeLe(Instant.parse("2026-12-18T10:00:00Z"));
		enAttenteRecente.setModifieLe(null);
		when(formationRepository.findByDemandeurIdOrderByCreeLeDesc(demandeurRo.getId()))
				.thenReturn(List.of(enAttenteRecente));

		ReferentielMetierException ex = assertThrows(
				ReferentielMetierException.class, () -> formationService.creer(requeteValide(), jwt));
		assertThat(ex.getHttpStatus()).isEqualTo(422);
		assertThat(ex.getCode()).isEqualTo("DELAI_CARENCE_FORMATION");
		verify(formationRepository, times(1)).save(any());
	}

	@Test
	@DisplayName("Rejet 422 JUSTIFICATION_FORMATION_OBLIGATOIRE si < 10 caractères")
	void rejetJustificationObligatoire() {
		repondreRegle(Map.of("justification_obligatoire", true));
		DemandeFormationCreationRequest req = requeteValide();
		req.setJustification("Trop court"); // 10 chars -> OK, 9 chars -> KO
		assertThat(formationService.creer(req, jwt)).isNotNull();

		req.setJustification("Court !");
		ReferentielMetierException ex = assertThrows(
				ReferentielMetierException.class, () -> formationService.creer(req, jwt));
		assertThat(ex.getHttpStatus()).isEqualTo(422);
		assertThat(ex.getCode()).isEqualTo("JUSTIFICATION_FORMATION_OBLIGATOIRE");
		verify(formationRepository, times(1)).save(any());
	}

	@Test
	@DisplayName("Repli STANDARD en cas de panne svc-workflow ou mode HERITE")
	void repliStandardSurPanneOuHerite() {
		when(workflowClient.evaluerLotRegles(eq("REGLES_FORMATIONS"), anyList())).thenReturn(Optional.empty());
		assertThat(formationService.creer(requeteValide(), jwt)).isNotNull();

		when(workflowClient.evaluerLotRegles(eq("REGLES_FORMATIONS"), anyList()))
				.thenReturn(Optional.of(new EvaluerLotReglesResponse(
						false, "HERITE", "FORMATION", 0, "PREMIERE_CORRESPONDANCE", Map.of())));
		assertThat(formationService.creer(requeteValide(), jwt)).isNotNull();
		verify(formationRepository, times(2)).save(any());
	}

	@Test
	@DisplayName("Endpoint /population-simulation : ACTIF triés, limite bornée, sans matricule, type_noeud canonisé, manager unité active")
	void populationSimulationEndpoint() throws Exception {
		UniteOrganisation uniteInactive = new UniteOrganisation();
		uniteInactive.setId(UUID.randomUUID());
		uniteInactive.setLibelle("Ancienne Unité");
		uniteInactive.setTypeNoeud("Département");
		uniteInactive.setActif(false);
		uniteInactive.setManager(cible); // manager uniquement d'une unité INACTIVE -> est_manager = false

		Collaborateur inactif = new Collaborateur();
		inactif.setId(UUID.randomUUID());
		inactif.setMatricule("MAT-INACTIF");
		inactif.setPrenom("Zied");
		inactif.setNom("AAA");
		inactif.setStatut("INACTIF");
		inactif.setUnite(serviceUnite);

		when(uniteRepository.findAll()).thenReturn(List.of(direction, departement, serviceUnite, uniteInactive));
		when(collaborateurRepository.findAllActifsWithUnite()).thenReturn(List.of(demandeurRo, cible, inactif));

		List<CollaborateurSimulationDto> res = interneController.populationSimulation(999);
		assertThat(res).hasSize(2);
		// Trié par nom + prénom : "Ben Ali" avant "Zouari"
		assertThat(res.get(0).nomComplet()).isEqualTo("Amine Ben Ali");
		assertThat(res.get(0).demandeurEstManager()).isFalse();
		assertThat(res.get(0).demandeurTypeNoeud()).isEqualTo("SERVICE");
		assertThat(res.get(0).direction()).isEqualTo("Direction Générale Technique");
		assertThat(res.get(0).departement()).isEqualTo("Département Operations");
		assertThat(res.get(0).service()).isEqualTo("Service Logistique");
		assertThat(res.get(0).demandeurAncienneteMois()).isEqualTo(24L);

		assertThat(res.get(1).nomComplet()).isEqualTo("Karim Zouari");
		assertThat(res.get(1).demandeurEstManager()).isTrue();
		assertThat(res.get(1).qualification()).isEqualTo("Chef équipe");
		assertThat(res.get(1).affectation()).isEqualTo("Site Nord");
		assertThat(res.get(1).familleMetier()).isEqualTo("LOGISTIQUE");
		assertThat(res.get(1).niveauSeniorite()).isEqualTo("SENIOR");
		assertThat(res.get(1).demandeurProfilAcces()).isEqualTo("RO");

		// Limite bornée à [1..500] : limite <= 0 -> 1 élément retourné
		List<CollaborateurSimulationDto> limiteZero = interneController.populationSimulation(0);
		assertThat(limiteZero).hasSize(1);
		assertThat(limiteZero.get(0).nomComplet()).isEqualTo("Amine Ben Ali");

		// Sérialisation JSON : aucun matricule ni code collaborateur exposé
		String json = JsonMapper.builder().build().writeValueAsString(res);
		assertThat(json)
				.doesNotContain("matricule")
				.doesNotContain("MAT-RO-001")
				.doesNotContain("MAT-COL-002")
				.contains("\"demandeur_type_noeud\":\"SERVICE\"")
				.contains("\"demandeur_est_manager\":true")
				.contains("\"demandeur_est_manager\":false");

		// Préchargement unique des unités (pas de N+1)
		verify(uniteRepository, times(2)).findAll();
		verify(uniteRepository, never()).findByManagerId(any());
	}

	private void repondreRegle(Map<String, Object> actions) {
		when(workflowClient.evaluerLotRegles(eq("REGLES_FORMATIONS"), anyList()))
				.thenReturn(Optional.of(reponseRegle(actions)));
	}

	private EvaluerLotReglesResponse reponseRegle(Map<String, Object> actions) {
		String cle = PolitiqueFormations.cle(demandeurRo.getId(), OrigineDemandeFormationRh.RESPONSABLE_OPERATIONNEL.name());
		return new EvaluerLotReglesResponse(
				true, "MOTEUR", "FORMATION", 1, "PREMIERE_CORRESPONDANCE",
				Map.of(cle, new ResultatContexteRegle(List.of("R1"), List.of("R1"), false, actions)));
	}

	private DemandeFormationCreationRequest requeteValide() {
		DemandeFormationCreationRequest req = new DemandeFormationCreationRequest();
		req.setTypeFormation("Sécurité incendie");
		req.setOrganisme("CNFCPP");
		req.setDureeHeures(16);
		req.setCoutEstime(new BigDecimal("500.00"));
		req.setObjectifsPedagogiques("Habilitation");
		req.setJustification("Renouvellement réglementaire annuel");
		req.setCollaborateursCiblesIdentifiants(Set.of(cible.getId()));
		return req;
	}

	private static DemandeFormationCreationRequest requeteSansDates(int heures) {
		DemandeFormationCreationRequest req = new DemandeFormationCreationRequest();
		req.setDureeHeures(heures);
		return req;
	}

	private DemandeFormationRh formationExistante(StatutDemandeFormationRh statut, BigDecimal cout, LocalDate dateDebut) {
		DemandeFormationRh d = new DemandeFormationRh();
		d.setId(UUID.randomUUID());
		d.setDemandeur(demandeurRo);
		d.setStatut(statut);
		d.setCoutEstime(cout);
		d.setDateSouhaiteeDebut(dateDebut);
		d.setDateSouhaiteeFin(dateDebut);
		return d;
	}
}
