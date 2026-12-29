package com.hr.evaluation.service;

import com.hr.commun.societe.SocieteContexte;
import com.hr.evaluation.client.CollaborateurEvaluationSnapshot;
import com.hr.evaluation.client.EvaluationWorkflowMoteurClient;
import com.hr.evaluation.client.EvaluationWorkflowMoteurClient.ContexteRegle;
import com.hr.evaluation.client.EvaluationWorkflowMoteurClient.EvaluerLotReglesResponse;
import com.hr.evaluation.client.EvaluationWorkflowMoteurClient.ResultatContexteRegle;
import com.hr.evaluation.client.FicheEvaluation;
import com.hr.evaluation.client.ReferentielCollaborateurClient;
import com.hr.evaluation.client.ReferentielFicheClient;
import com.hr.evaluation.client.RestReferentielFicheClient;
import com.hr.evaluation.domain.EvaluationCampaignStatus;
import com.hr.evaluation.domain.EvaluationCampaignType;
import com.hr.evaluation.domain.TemplateStatus;
import com.hr.evaluation.domain.TemplateType;
import com.hr.evaluation.dto.CampaignActivationResult;
import com.hr.evaluation.entity.AlerteEcart;
import com.hr.evaluation.entity.Evaluation;
import com.hr.evaluation.entity.EvaluationAnswer;
import com.hr.evaluation.entity.EvaluationCampaign;
import com.hr.evaluation.entity.EvaluationQuestion;
import com.hr.evaluation.entity.EvaluationTemplate;
import com.hr.evaluation.kafka.EvaluationEventPublisher;
import com.hr.evaluation.kafka.ReglesModifieesEvaluationKafkaListener;
import com.hr.evaluation.repository.AlerteEcartRepository;
import com.hr.evaluation.repository.EvaluationAnswerRepository;
import com.hr.evaluation.repository.EvaluationCampaignRepository;
import com.hr.evaluation.repository.EvaluationQuestionRepository;
import com.hr.evaluation.repository.EvaluationRepository;
import com.hr.evaluation.repository.EvaluationTemplateRepository;
import com.hr.evaluation.repository.SkillAnswerRepository;
import com.hr.evaluation.repository.TechnicalQuestionRepository;
import com.hr.evaluation.repository.TechnicalTemplateRepository;
import com.hr.evaluation.security.IdentiteAppelant;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Tests du Lot R3 — Branchement BRMS {@code REGLES_EVALUATIONS} dans {@code svc-evaluation} (D-P45).
 */
class ReglesEvaluationsLotR3Test {

	@AfterEach
	void nettoyerSociete() {
		SocieteContexte.effacer();
	}

	// ------------------------------------------------------------------ PolitiqueEvaluations

	@Test
	void politiqueDepuisActions_valeursParDefautSiNullOuVide() {
		assertThat(PolitiqueEvaluations.depuisActions(null)).isEqualTo(PolitiqueEvaluations.STANDARD);
		assertThat(PolitiqueEvaluations.depuisActions(Map.of())).isEqualTo(PolitiqueEvaluations.STANDARD);
		assertThat(PolitiqueEvaluations.STANDARD.eligibleCampagne()).isTrue();
		assertThat(PolitiqueEvaluations.STANDARD.ancienneteMinMois()).isZero();
		assertThat(PolitiqueEvaluations.STANDARD.seuilAlerteOrange()).isNull();
		assertThat(PolitiqueEvaluations.STANDARD.seuilAlerteRouge()).isNull();
		assertThat(PolitiqueEvaluations.STANDARD.alerteUrgenteActivee()).isTrue();
	}

	@Test
	void politiqueDepuisActions_appliqueBornesEtConversions() {
		Map<String, Object> actions = new HashMap<>();
		actions.put("eligible_campagne", "false");
		actions.put("anciennete_min_mois", 99);
		actions.put("seuil_alerte_orange", 1);
		actions.put("seuil_alerte_rouge", "2");
		actions.put("alerte_urgente_activee", false);

		PolitiqueEvaluations pol = PolitiqueEvaluations.depuisActions(actions);
		assertThat(pol.eligibleCampagne()).isFalse();
		assertThat(pol.ancienneteMinMois()).isEqualTo(60);
		assertThat(pol.seuilAlerteOrange()).isEqualTo(1);
		assertThat(pol.seuilAlerteRouge()).isEqualTo(2);
		assertThat(pol.alerteUrgenteActivee()).isFalse();

		Map<String, Object> horsBornes = Map.of(
				"anciennete_min_mois", -5,
				"seuil_alerte_orange", 0,
				"seuil_alerte_rouge", 5
		);
		PolitiqueEvaluations borne = PolitiqueEvaluations.depuisActions(horsBornes);
		assertThat(borne.ancienneteMinMois()).isZero();
		assertThat(borne.seuilAlerteOrange()).isNull();
		assertThat(borne.seuilAlerteRouge()).isNull();
	}

	@Test
	void politiqueDepuisActions_ignoreNanInfinityEtChaineInvalide() {
		assertThat(PolitiqueEvaluations.depuisActions(Map.of(
				"anciennete_min_mois", "NaN",
				"seuil_alerte_orange", "Infinity",
				"seuil_alerte_rouge", "-Infinity"
		))).isEqualTo(PolitiqueEvaluations.STANDARD);

		assertThat(PolitiqueEvaluations.depuisActions(Map.of(
				"anciennete_min_mois", "abc",
				"seuil_alerte_orange", "2.0",
				"seuil_alerte_rouge", "3"
		))).isEqualTo(new PolitiqueEvaluations(true, 0, 2, 3, true));
	}

	// ------------------------------------------------------------------ B5 / M2 : FicheEvaluation & 10 variables BRMS

	@Test
	void restReferentielFicheClient_lit9AttributsBrmsEtPropageSocieteId() {
		UUID societeId = UUID.randomUUID();
		UUID ficheId = UUID.randomUUID();
		SocieteContexte.definir(societeId);
		RestClient.Builder builder = RestClient.builder().baseUrl("http://ref-test");
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		RestReferentielFicheClient client = new RestReferentielFicheClient(builder.build(), "tok-ref");

		server.expect(requestTo("http://ref-test/internal/referentiel/collaborateurs/" + ficheId + "/fiche-evaluation"))
				.andExpect(method(HttpMethod.GET))
				.andExpect(header("X-Internal-Token", "tok-ref"))
				.andExpect(header("X-Societe-Id", societeId.toString()))
				.andRespond(withSuccess("""
						{
						  "identifiant": "%s",
						  "matricule": "M-777",
						  "nom_complet": "Leila Ben Ali",
						  "statut": "ACTIF",
						  "famille_metier": "DEV_LOGICIEL",
						  "niveau_seniorite": "SENIOR",
						  "direction": "DSI",
						  "departement": "Ingénierie",
						  "service": "Backend",
						  "profil_acces": "RO",
						  "type_noeud": "DEPARTEMENT",
						  "anciennete_mois": 18,
						  "est_manager": true
						}
						""".formatted(ficheId), MediaType.APPLICATION_JSON));

		FicheEvaluation fiche = client.ficheEvaluation(ficheId).orElseThrow();
		assertThat(fiche.familleMetier()).isEqualTo("DEV_LOGICIEL");
		assertThat(fiche.niveauSeniorite()).isEqualTo("SENIOR");
		assertThat(fiche.direction()).isEqualTo("DSI");
		assertThat(fiche.departement()).isEqualTo("Ingénierie");
		assertThat(fiche.service()).isEqualTo("Backend");
		assertThat(fiche.profilAcces()).isEqualTo("RO");
		assertThat(fiche.typeNoeud()).isEqualTo("DEPARTEMENT");
		assertThat(fiche.ancienneteMois()).isEqualTo(18);
		assertThat(fiche.estManager()).isTrue();
		server.verify();
	}

	@Test
	void resoudrePourEvaluation_transmetLes10VariablesNonNullsDepuisFiche() {
		EvaluationWorkflowMoteurClient client = mock(EvaluationWorkflowMoteurClient.class);
		ReglesMetierCacheEvaluation cache = new ReglesMetierCacheEvaluation();
		ReglesEvaluationsService service = new ReglesEvaluationsService(client, cache);

		UUID ficheId = UUID.randomUUID();
		FicheEvaluation fiche = new FicheEvaluation(
				ficheId, UUID.randomUUID(), "M-777", "Leila Ben Ali", UUID.randomUUID(), "Backend", "ACTIF",
				"DEV_LOGICIEL", "SENIOR", "DSI", "Ingénierie", "Backend", "RO", "DEPARTEMENT", 18, Boolean.TRUE);

		when(client.evaluerLotReglesEvaluations(anyList())).thenReturn(Optional.of(
				new EvaluerLotReglesResponse(true, "MOTEUR", "RE", 1, "PREMIERE_CORRESPONDANCE",
						Map.of(ficheId.toString(), new ResultatContexteRegle(List.of("R1"), List.of("R1"), false,
								Map.of("seuil_alerte_orange", 1))))));

		PolitiqueEvaluations pol = service.resoudrePourEvaluation("SEMESTRIELLE", fiche);
		assertThat(pol.seuilAlerteOrange()).isEqualTo(1);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<ContexteRegle>> captor = ArgumentCaptor.forClass(List.class);
		verify(client).evaluerLotReglesEvaluations(captor.capture());
		Map<String, Object> vars = captor.getValue().get(0).variables();
		assertThat(vars)
				.hasSize(10)
				.containsEntry("type_campagne", "SEMESTRIELLE")
				.containsEntry("famille_metier", "DEV_LOGICIEL")
				.containsEntry("niveau_seniorite", "SENIOR")
				.containsEntry("direction", "DSI")
				.containsEntry("departement", "Ingénierie")
				.containsEntry("service", "Backend")
				.containsEntry("demandeur_profil_acces", "RO")
				.containsEntry("demandeur_type_noeud", "DEPARTEMENT")
				.containsEntry("demandeur_anciennete_mois", 18)
				.containsEntry("demandeur_est_manager", Boolean.TRUE);
	}

	// ------------------------------------------------------------------ Client HTTP BRMS

	@Test
	void clientWorkflow_envoieJetonEtSocieteEtGerePanne() {
		UUID societeId = UUID.randomUUID();
		SocieteContexte.definir(societeId);
		RestClient.Builder builder = RestClient.builder().baseUrl("http://workflow-test");
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		EvaluationWorkflowMoteurClient client = new EvaluationWorkflowMoteurClient(builder.build(), "secret-tok");

		server.expect(requestTo("http://workflow-test/internal/workflow/v1/regles-metier/REGLES_EVALUATIONS/evaluer-lot"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("X-Internal-Token", "secret-tok"))
				.andExpect(header("X-Societe-Id", societeId.toString()))
				.andRespond(withSuccess("""
						{
						  "actif_effectif": true,
						  "mode": "MOTEUR",
						  "resultats": {
						    "c1": {
						      "utilise_defaut": false,
						      "actions": { "eligible_campagne": false, "anciennete_min_mois": 6 }
						    }
						  }
						}
						""", MediaType.APPLICATION_JSON));

		Optional<EvaluerLotReglesResponse> rep = client.evaluerLotReglesEvaluations(
				List.of(new ContexteRegle("c1", Map.of("type_campagne", "ANNUELLE"))));

		assertThat(rep).isPresent();
		assertThat(rep.get().actifEffectif()).isTrue();
		assertThat(rep.get().resultats().get("c1").actions())
				.containsEntry("eligible_campagne", false)
				.containsEntry("anciennete_min_mois", 6);
		server.verify();

		// Sans société (SocieteContexte.AUCUNE) : en-tête X-Societe-Id omis, panne HTTP -> Optional.empty()
		server.reset();
		SocieteContexte.definir(SocieteContexte.AUCUNE);
		server.expect(requestTo("http://workflow-test/internal/workflow/v1/regles-metier/REGLES_EVALUATIONS/evaluer-lot"))
				.andExpect(header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE))
				.andExpect(headerDoesNotExist("X-Societe-Id"))
				.andRespond(withServerError());

		assertThat(client.evaluerLotReglesEvaluations(List.of(new ContexteRegle("c1", Map.of())))).isEmpty();
		server.verify();
	}

	// ------------------------------------------------------------------ Cache & invalidation Kafka

	@Test
	void cacheNormaliseAucuneEtListenerKafkaInvalideUniquementReglesEvaluations() {
		ReglesMetierCacheEvaluation cache = new ReglesMetierCacheEvaluation();
		cache.stockerResultat("AUCUNE", "REGLES_EVALUATIONS", "emp1", Map.of("eligible_campagne", false));
		assertThat(cache.lireResultat(SocieteContexte.AUCUNE.toString(), "REGLES_EVALUATIONS", "emp1")).isPresent();
		assertThat(cache.lireResultat(null, "REGLES_EVALUATIONS", "emp1")).isPresent();

		ReglesModifieesEvaluationKafkaListener listener = new ReglesModifieesEvaluationKafkaListener(cache);
		// Autre objet_type -> n'invalide pas REGLES_EVALUATIONS
		listener.onReglesModifiees(new ConsumerRecord<>("rh.workflow.regles.modifiees", 0, 0L, "k",
				"{\"objet_type\":\"TEMPS_TRAVAIL\",\"societe_id\":null}"));
		assertThat(cache.lireResultat(null, "REGLES_EVALUATIONS", "emp1")).isPresent();

		// JSON invalide -> ignoré sans exception
		listener.onReglesModifiees(new ConsumerRecord<>("rh.workflow.regles.modifiees", 0, 1L, "k", "{oops"));
		assertThat(cache.lireResultat(null, "REGLES_EVALUATIONS", "emp1")).isPresent();

		// REGLES_EVALUATIONS -> invalide le cache
		listener.onReglesModifiees(new ConsumerRecord<>("rh.workflow.regles.modifiees", 0, 2L, "k",
				"{\"objet_type\":\"REGLES_EVALUATIONS\",\"societe_id\":\"" + UUID.randomUUID() + "\"}"));
		assertThat(cache.lireResultat(null, "REGLES_EVALUATIONS", "emp1")).isEmpty();
	}

	// ------------------------------------------------------------------ ReglesEvaluationsService

	@Test
	void serviceRegles_cacheHitMissDeduplicationEtInvalidationKafka() {
		EvaluationWorkflowMoteurClient client = mock(EvaluationWorkflowMoteurClient.class);
		ReglesMetierCacheEvaluation cache = new ReglesMetierCacheEvaluation();
		ReglesEvaluationsService service = new ReglesEvaluationsService(client, cache);

		UUID id1 = UUID.randomUUID();
		UUID id2 = UUID.randomUUID();
		UUID id3 = UUID.randomUUID();
		// id1 et id2 partagent exactement le même profil -> 1 seul contexte envoyé dans le batch
		CollaborateurEvaluationSnapshot c1 = snapshot(id1, UUID.randomUUID(), "DEV", "SENIOR", "COLLABORATEUR", 12, "Tech");
		CollaborateurEvaluationSnapshot c2 = snapshot(id2, UUID.randomUUID(), "DEV", "SENIOR", "COLLABORATEUR", 12, "Tech");
		CollaborateurEvaluationSnapshot c3 = snapshot(id3, UUID.randomUUID(), "RH", "JUNIOR", "COLLABORATEUR", 2, "RH");

		when(client.evaluerLotReglesEvaluations(anyList())).thenAnswer(inv -> {
			List<ContexteRegle> ctxs = inv.getArgument(0);
			Map<String, ResultatContexteRegle> map = new HashMap<>();
			for (ContexteRegle ctx : ctxs) {
				if ("DEV".equals(ctx.variables().get("famille_metier"))) {
					map.put(ctx.cle(), new ResultatContexteRegle(List.of("R1"), List.of("R1"), false,
							Map.of("eligible_campagne", true, "anciennete_min_mois", 6)));
				} else {
					map.put(ctx.cle(), new ResultatContexteRegle(List.of("R2"), List.of("R2"), false,
							Map.of("eligible_campagne", false)));
				}
			}
			return Optional.of(new EvaluerLotReglesResponse(true, "MOTEUR", "RE", 1, "PREMIERE_CORRESPONDANCE", map));
		});

		Map<UUID, PolitiqueEvaluations> res1 = service.resoudreLot("ANNUELLE", List.of(c1, c2, c3));
		assertThat(res1.get(id1).eligibleCampagne()).isTrue();
		assertThat(res1.get(id1).ancienneteMinMois()).isEqualTo(6);
		assertThat(res1.get(id2).ancienneteMinMois()).isEqualTo(6);
		assertThat(res1.get(id3).eligibleCampagne()).isFalse();

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<ContexteRegle>> captor = ArgumentCaptor.forClass(List.class);
		verify(client, times(1)).evaluerLotReglesEvaluations(captor.capture());
		assertThat(captor.getValue()).hasSize(2);

		// 2e appel : cache hit complet -> 0 nouvel appel HTTP
		Map<UUID, PolitiqueEvaluations> res2 = service.resoudreLot("ANNUELLE", List.of(c1, c2, c3));
		assertThat(res2.get(id3).eligibleCampagne()).isFalse();
		verify(client, times(1)).evaluerLotReglesEvaluations(anyList());

		// Invalidation Kafka -> nouvel appel HTTP au 3e appel
		new ReglesModifieesEvaluationKafkaListener(cache).onReglesModifiees(
				new ConsumerRecord<>("rh.workflow.regles.modifiees", 0, 0L, "k",
						"{\"objet_type\":\"REGLES_EVALUATIONS\"}"));
		service.resoudreLot("ANNUELLE", List.of(c1));
		verify(client, times(2)).evaluerLotReglesEvaluations(anyList());
	}

	@Test
	void serviceRegles_repliStandardSurPanneEtModeHerite() {
		EvaluationWorkflowMoteurClient client = mock(EvaluationWorkflowMoteurClient.class);
		ReglesMetierCacheEvaluation cache = new ReglesMetierCacheEvaluation();
		ReglesEvaluationsService service = new ReglesEvaluationsService(client, cache);

		UUID id1 = UUID.randomUUID();
		CollaborateurEvaluationSnapshot c1 = snapshot(id1, UUID.randomUUID(), "DEV", "SENIOR", "COLLABORATEUR", 1, "Tech");

		// Panne svc-workflow -> repli STANDARD, cache non empoisonné
		when(client.evaluerLotReglesEvaluations(anyList())).thenReturn(Optional.empty());
		assertThat(service.resoudreLot("ANNUELLE", List.of(c1)).get(id1)).isEqualTo(PolitiqueEvaluations.STANDARD);
		assertThat(cache.estModeInactifConnu(null, ReglesEvaluationsService.OBJET_TYPE)).isFalse();

		// Mode HERITE -> repli STANDARD + cache mode inactif (évite les appels suivants)
		when(client.evaluerLotReglesEvaluations(anyList())).thenReturn(
				Optional.of(new EvaluerLotReglesResponse(false, "HERITE", null, null, null, Map.of())));
		assertThat(service.resoudreLot("ANNUELLE", List.of(c1)).get(id1)).isEqualTo(PolitiqueEvaluations.STANDARD);
		assertThat(cache.estModeInactifConnu(null, ReglesEvaluationsService.OBJET_TYPE)).isTrue();
		assertThat(service.resoudrePourEvaluation("ANNUELLE", null)).isEqualTo(PolitiqueEvaluations.STANDARD);
		verify(client, times(2)).evaluerLotReglesEvaluations(anyList());
	}

	// ------------------------------------------------------------------ EvaluationCampaignService

	@Test
	void activerCampagne_filtreNonEligiblesEtAncienneteInsuffisanteEnUnSeulBatch() {
		EvaluationCampaignRepository campaignRepository = mock(EvaluationCampaignRepository.class);
		EvaluationTemplateRepository templateRepository = mock(EvaluationTemplateRepository.class);
		TechnicalTemplateRepository technicalTemplateRepository = mock(TechnicalTemplateRepository.class);
		EvaluationRepository evaluationRepository = mock(EvaluationRepository.class);
		EvaluationWorkflowService workflowService = mock(EvaluationWorkflowService.class);
		ReferentielCollaborateurClient referentielClient = mock(ReferentielCollaborateurClient.class);
		EvaluationEventPublisher eventPublisher = mock(EvaluationEventPublisher.class);
		EvaluationParametresService parametresService = mock(EvaluationParametresService.class);
		ReglesEvaluationsService reglesService = mock(ReglesEvaluationsService.class);

		EvaluationCampaignService service = new EvaluationCampaignService(
				campaignRepository, templateRepository, technicalTemplateRepository,
				evaluationRepository, workflowService, referentielClient,
				eventPublisher, parametresService);
		service.setReglesEvaluationsService(reglesService);

		UUID campaignId = UUID.randomUUID();
		EvaluationTemplate generic = new EvaluationTemplate();
		generic.setId(UUID.randomUUID());
		generic.setType(TemplateType.GENERIC);
		generic.setStatut(TemplateStatus.PUBLISHED);
		generic.setActif(true);

		EvaluationCampaign campaign = new EvaluationCampaign();
		campaign.setId(campaignId);
		campaign.setNom("Campagne R3");
		campaign.setType(EvaluationCampaignType.ANNUELLE);
		campaign.setStatut(EvaluationCampaignStatus.PLANIFIEE);
		campaign.setTemplateGeneral(generic);

		UUID manager = UUID.randomUUID();
		UUID idEligible = UUID.randomUUID();
		UUID idExcluFlag = UUID.randomUUID();
		UUID idExcluAnciennete = UUID.randomUUID();
		UUID idAncienneteInconnue = UUID.randomUUID();

		CollaborateurEvaluationSnapshot cEligible = snapshot(idEligible, manager, "DEV", "SENIOR", "COLLABORATEUR", 12, "Tech");
		CollaborateurEvaluationSnapshot cExcluFlag = snapshot(idExcluFlag, manager, "STAGE", "JUNIOR", "COLLABORATEUR", 24, "Tech");
		CollaborateurEvaluationSnapshot cExcluAnc = snapshot(idExcluAnciennete, manager, "DEV", "JUNIOR", "COLLABORATEUR", 2, "Tech");
		CollaborateurEvaluationSnapshot cAncNull = snapshot(idAncienneteInconnue, manager, "DEV", "MID", "COLLABORATEUR", null, "Tech");

		when(campaignRepository.findById(campaignId)).thenReturn(Optional.of(campaign));
		when(campaignRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
		when(referentielClient.listerActifsPourEvaluation())
				.thenReturn(List.of(cEligible, cExcluFlag, cExcluAnc, cAncNull));
		when(evaluationRepository.findByCampaignIdAndCollaborateurIdentifiant(eq(campaignId), any()))
				.thenReturn(Optional.empty());
		when(reglesService.resoudreLot(eq("ANNUELLE"), any())).thenReturn(Map.of(
				idEligible, new PolitiqueEvaluations(true, 6, null, null, true),
				idExcluFlag, new PolitiqueEvaluations(false, 0, null, null, true),
				idExcluAnciennete, new PolitiqueEvaluations(true, 6, null, null, true),
				idAncienneteInconnue, new PolitiqueEvaluations(true, 6, null, null, true)
		));
		when(workflowService.creerEvaluationDepuisSnapshot(any(), any(), any(), any(), any())).thenAnswer(inv -> {
			Evaluation ev = new Evaluation();
			ev.setId(UUID.randomUUID());
			ev.setCampaign(campaign);
			ev.setCollaborateurIdentifiant(inv.getArgument(1));
			return ev;
		});

		CampaignActivationResult res = service.activerCampagne(campaignId);

		assertThat(res.evaluationsCreees()).isEqualTo(2);
		verify(reglesService, times(1)).resoudreLot(eq("ANNUELLE"), any());
		verify(workflowService).creerEvaluationDepuisSnapshot(any(), eq(idEligible), eq(manager), eq("DEV"), eq("SENIOR"));
		verify(workflowService).creerEvaluationDepuisSnapshot(any(), eq(idAncienneteInconnue), eq(manager), eq("DEV"), eq("MID"));
		verify(workflowService, never()).creerEvaluationDepuisSnapshot(any(), eq(idExcluFlag), any(), any(), any());
		verify(workflowService, never()).creerEvaluationDepuisSnapshot(any(), eq(idExcluAnciennete), any(), any(), any());
	}

	// ------------------------------------------------------------------ AlerteEcartService

	@Test
	void alerteEcartService_surchargeSeuilsEtDesactivationUrgente() {
		AlerteEcartRepository alerteRepository = mock(AlerteEcartRepository.class);
		EvaluationAnswerRepository answerRepository = mock(EvaluationAnswerRepository.class);
		TemplateTechniqueEvaluation templateTechnique = mock(TemplateTechniqueEvaluation.class);
		ReferentielFicheClient ficheClient = mock(ReferentielFicheClient.class);
		ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
		ReglesEvaluationsService reglesService = mock(ReglesEvaluationsService.class);

		AlerteEcartService service = new AlerteEcartService(
				alerteRepository, answerRepository, templateTechnique, ficheClient, publisher,
				ParametresTestes.parDefaut());
		service.setReglesEvaluationsService(reglesService);

		// Tests unitaires purs de niveauSelonPolitique
		PolitiqueEvaluations polSeuils = new PolitiqueEvaluations(true, 0, 1, 2, true);
		assertThat(service.niveauSelonPolitique(0, 3, 3, polSeuils)).isEqualTo("ALIGNE");
		assertThat(service.niveauSelonPolitique(1, 3, 2, polSeuils)).isEqualTo("ORANGE");
		assertThat(service.niveauSelonPolitique(2, 4, 2, polSeuils)).isEqualTo("ROUGE");
		assertThat(service.niveauSelonPolitique(4, 5, 1, polSeuils)).isEqualTo("URGENTE");

		PolitiqueEvaluations polSansUrgence = new PolitiqueEvaluations(true, 0, 1, 2, false);
		assertThat(service.niveauSelonPolitique(4, 5, 1, polSansUrgence)).isEqualTo("ROUGE");
		assertThat(service.niveauSelonPolitique(4, 1, 5, polSansUrgence)).isEqualTo("ROUGE");

		PolitiqueEvaluations polUrgenceSeule = new PolitiqueEvaluations(true, 0, null, null, false);
		assertThat(service.niveauSelonPolitique(4, 5, 1, polUrgenceSeule)).isEqualTo("ROUGE");

		// Garde orange <= rouge
		PolitiqueEvaluations polInverse = new PolitiqueEvaluations(true, 0, 3, 2, true);
		assertThat(service.niveauSelonPolitique(1, 3, 2, polInverse)).isEqualTo("ALIGNE");
		assertThat(service.niveauSelonPolitique(2, 4, 2, polInverse)).isEqualTo("ROUGE");

		// Détection de bout en bout avec seuil_alerte_orange=1, seuil_alerte_rouge=2, alerte_urgente_activee=false
		EvaluationCampaign campagne = new EvaluationCampaign();
		campagne.setId(UUID.randomUUID());
		campagne.setNom("Campagne R3");
		campagne.setType(EvaluationCampaignType.SEMESTRIELLE);

		UUID collabFiche = UUID.randomUUID();
		Evaluation evaluation = new Evaluation();
		evaluation.setId(UUID.randomUUID());
		evaluation.setCampaign(campagne);
		evaluation.setCollaborateurIdentifiant(collabFiche);
		evaluation.setCollaborateurCompteId(UUID.randomUUID());
		evaluation.setCollaborateurNom("Amine Trabelsi");
		evaluation.setSuperieurIdentifiant(UUID.randomUUID());
		evaluation.setSuperieurCompteId(UUID.randomUUID());
		evaluation.setSuperieurNom("Nadia Ben Salem");

		EvaluationQuestion q1 = new EvaluationQuestion();
		q1.setId(UUID.randomUUID());
		q1.setLibelle("Architecture");
		q1.setOrdre(1);
		EvaluationQuestion q2 = new EvaluationQuestion();
		q2.setId(UUID.randomUUID());
		q2.setLibelle("Qualité");
		q2.setOrdre(2);

		EvaluationAnswer a1 = new EvaluationAnswer();
		a1.setQuestion(q1);
		a1.setNoteCollaborateur(3);
		a1.setNoteManager(2); // écart 1 -> ORANGE avec seuil_alerte_orange = 1
		EvaluationAnswer a2 = new EvaluationAnswer();
		a2.setQuestion(q2);
		a2.setNoteCollaborateur(5);
		a2.setNoteManager(1); // écart 4 (5 vs 1) -> ROUGE car alerte_urgente_activee = false

		List<EvaluationQuestion> questions = List.of(q1, q2);
		List<EvaluationAnswer> reponses = new ArrayList<>(List.of(a1, a2));

		when(templateTechnique.questions(evaluation)).thenReturn(questions);
		when(answerRepository.findWithQuestionByEvaluationId(evaluation.getId())).thenReturn(reponses);
		when(alerteRepository.findByEvaluationId(evaluation.getId())).thenReturn(Optional.empty());
		when(alerteRepository.save(any(AlerteEcart.class))).thenAnswer(inv -> {
			AlerteEcart al = inv.getArgument(0);
			if (al.getId() == null) {
				al.setId(UUID.randomUUID());
			}
			return al;
		});
		when(ficheClient.ficheEvaluation(collabFiche)).thenReturn(Optional.of(new FicheEvaluation(
				collabFiche, evaluation.getCollaborateurCompteId(), "M-101", "Amine Trabelsi",
				UUID.randomUUID(), "Tech", "ACTIF")));
		when(reglesService.resoudrePourEvaluation(eq("SEMESTRIELLE"), any())).thenReturn(polSansUrgence);

		AlerteEcart alerte = service.detecter(evaluation).orElseThrow();
		assertThat(alerte.getNiveauCourant()).isEqualTo("ROUGE");
		assertThat(alerte.getLignes()).hasSize(2);
		assertThat(alerte.getLignes())
				.filteredOn(l -> l.getQuestionIdentifiant().equals(q1.getId()))
				.singleElement()
				.satisfies(l -> assertThat(l.getNiveauActuel()).isEqualTo("ORANGE"));
		assertThat(alerte.getLignes())
				.filteredOn(l -> l.getQuestionIdentifiant().equals(q2.getId()))
				.singleElement()
				.satisfies(l -> assertThat(l.getNiveauActuel()).isEqualTo("ROUGE"));
		// Vérifie que ficheClient n'est appelé qu'une seule fois grâce au préchargement
		verify(ficheClient, times(1)).ficheEvaluation(collabFiche);
	}

	// ------------------------------------------------------------------ B7 : 0 appel HTTP dans transaction / FOR UPDATE

	@Test
	void activerCampagne_executeReferentielEtBrmsHorsTransaction() {
		EvaluationCampaignRepository campaignRepository = mock(EvaluationCampaignRepository.class);
		EvaluationTemplateRepository templateRepository = mock(EvaluationTemplateRepository.class);
		TechnicalTemplateRepository technicalTemplateRepository = mock(TechnicalTemplateRepository.class);
		EvaluationRepository evaluationRepository = mock(EvaluationRepository.class);
		EvaluationWorkflowService workflowService = mock(EvaluationWorkflowService.class);
		ReferentielCollaborateurClient referentielClient = mock(ReferentielCollaborateurClient.class);
		EvaluationEventPublisher eventPublisher = mock(EvaluationEventPublisher.class);
		EvaluationParametresService parametresService = mock(EvaluationParametresService.class);
		ReglesEvaluationsService reglesService = mock(ReglesEvaluationsService.class);

		AtomicBoolean dansTransaction = new AtomicBoolean(false);
		PlatformTransactionManager txManager = new PlatformTransactionManager() {
			@Override
			public TransactionStatus getTransaction(TransactionDefinition definition) {
				dansTransaction.set(true);
				return new SimpleTransactionStatus();
			}

			@Override
			public void commit(TransactionStatus status) {
				dansTransaction.set(false);
			}

			@Override
			public void rollback(TransactionStatus status) {
				dansTransaction.set(false);
			}
		};

		EvaluationCampaignService service = new EvaluationCampaignService(
				campaignRepository, templateRepository, technicalTemplateRepository,
				evaluationRepository, workflowService, referentielClient,
				eventPublisher, parametresService);
		service.setReglesEvaluationsService(reglesService);
		service.setTransactionManager(txManager);

		UUID campaignId = UUID.randomUUID();
		EvaluationTemplate generic = new EvaluationTemplate();
		generic.setId(UUID.randomUUID());
		generic.setType(TemplateType.GENERIC);
		generic.setStatut(TemplateStatus.PUBLISHED);
		generic.setActif(true);
		EvaluationCampaign campaign = new EvaluationCampaign();
		campaign.setId(campaignId);
		campaign.setNom("Campagne B7");
		campaign.setType(EvaluationCampaignType.ANNUELLE);
		campaign.setStatut(EvaluationCampaignStatus.PLANIFIEE);
		campaign.setTemplateGeneral(generic);

		when(campaignRepository.findById(campaignId)).thenReturn(Optional.of(campaign));
		when(campaignRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
		when(referentielClient.listerActifsPourEvaluation()).thenAnswer(inv -> {
			assertThat(dansTransaction.get()).as("Appel référentiel hors transaction").isFalse();
			return List.of(snapshot(UUID.randomUUID(), UUID.randomUUID(), "DEV", "SENIOR", "COLLABORATEUR", 12, "Tech"));
		});
		when(reglesService.resoudreLot(eq("ANNUELLE"), any())).thenAnswer(inv -> {
			assertThat(dansTransaction.get()).as("Appel BRMS hors transaction").isFalse();
			return Map.of();
		});
		when(evaluationRepository.findByCampaignIdAndCollaborateurIdentifiant(eq(campaignId), any()))
				.thenReturn(Optional.empty());
		when(workflowService.creerEvaluationDepuisSnapshot(any(), any(), any(), any(), any())).thenAnswer(inv -> {
			assertThat(dansTransaction.get()).as("Écriture évaluation dans transaction").isTrue();
			Evaluation ev = new Evaluation();
			ev.setId(UUID.randomUUID());
			ev.setCampaign(campaign);
			ev.setCollaborateurIdentifiant(inv.getArgument(1));
			return ev;
		});

		CampaignActivationResult res = service.activerCampagne(campaignId);
		assertThat(res.evaluationsCreees()).isEqualTo(1);
	}

	@Test
	void validerParSuperieur_prechargeFicheEtPolitiqueHorsTransaction() {
		EvaluationRepository evaluationRepository = mock(EvaluationRepository.class);
		EvaluationAnswerRepository answerRepository = mock(EvaluationAnswerRepository.class);
		TemplateTechniqueEvaluation templateTechnique = mock(TemplateTechniqueEvaluation.class);
		AlerteEcartService alerteEcartService = mock(AlerteEcartService.class);
		ReferentielFicheClient ficheClient = mock(ReferentielFicheClient.class);
		ReglesEvaluationsService reglesService = mock(ReglesEvaluationsService.class);

		AtomicBoolean dansTransaction = new AtomicBoolean(false);
		PlatformTransactionManager txManager = new PlatformTransactionManager() {
			@Override
			public TransactionStatus getTransaction(TransactionDefinition definition) {
				dansTransaction.set(true);
				return new SimpleTransactionStatus();
			}

			@Override
			public void commit(TransactionStatus status) {
				dansTransaction.set(false);
			}

			@Override
			public void rollback(TransactionStatus status) {
				dansTransaction.set(false);
			}
		};

		EvaluationValidationSuperieurService service = new EvaluationValidationSuperieurService(
				evaluationRepository, answerRepository, templateTechnique, alerteEcartService);
		service.setFicheClient(ficheClient);
		service.setReglesEvaluationsService(reglesService);
		service.setTransactionManager(txManager);

		UUID evalId = UUID.randomUUID();
		UUID collabFiche = UUID.randomUUID();
		UUID roFiche = UUID.randomUUID();
		UUID roCompte = UUID.randomUUID();

		EvaluationCampaign campaign = new EvaluationCampaign();
		campaign.setId(UUID.randomUUID());
		campaign.setType(EvaluationCampaignType.ANNUELLE);

		Evaluation evaluation = new Evaluation();
		evaluation.setId(evalId);
		evaluation.setCampaign(campaign);
		evaluation.setCollaborateurIdentifiant(collabFiche);
		evaluation.setSuperieurIdentifiant(roFiche);
		evaluation.setSuperieurCompteId(roCompte);
		evaluation.setSuperieurNom("Chef");
		evaluation.setValidationCollaborateurLe(Instant.now());

		FicheEvaluation fiche = new FicheEvaluation(
				collabFiche, UUID.randomUUID(), "M-1", "Collab", UUID.randomUUID(), "Tech", "ACTIF",
				"DEV", "SENIOR", "DSI", "Dev", "API", "COLLABORATEUR", "SERVICE", 24, Boolean.FALSE);
		PolitiqueEvaluations pol = new PolitiqueEvaluations(true, 0, 1, 2, false);

		when(evaluationRepository.findByIdWithCampaign(evalId)).thenReturn(Optional.of(evaluation));
		when(evaluationRepository.findByIdForUpdate(evalId)).thenReturn(Optional.of(evaluation));
		when(templateTechnique.questions(evaluation)).thenReturn(List.of());
		when(evaluationRepository.save(evaluation)).thenReturn(evaluation);
		when(ficheClient.ficheEvaluation(collabFiche)).thenAnswer(inv -> {
			assertThat(dansTransaction.get()).as("Fiche lue hors transaction").isFalse();
			return Optional.of(fiche);
		});
		when(reglesService.resoudrePourEvaluation("ANNUELLE", fiche)).thenAnswer(inv -> {
			assertThat(dansTransaction.get()).as("Règles évaluées hors transaction").isFalse();
			return pol;
		});

		IdentiteAppelant appelant = new IdentiteAppelant(roCompte, "chef", false, Optional::empty);
		service.validerParSuperieur(evalId, appelant);

		ArgumentCaptor<AlerteEcartService.ContextePrecharge> ctxCaptor =
				ArgumentCaptor.forClass(AlerteEcartService.ContextePrecharge.class);
		verify(alerteEcartService).detecter(eq(evaluation), ctxCaptor.capture());
		assertThat(ctxCaptor.getValue().ficheCollaborateur()).contains(fiche);
		assertThat(ctxCaptor.getValue().politique()).isEqualTo(pol);
	}

	@Test
	void repondreQuestionManager_prechargeFicheEtPolitiqueHorsTransaction() {
		EvaluationRepository evaluationRepository = mock(EvaluationRepository.class);
		EvaluationCampaignRepository campaignRepository = mock(EvaluationCampaignRepository.class);
		EvaluationAnswerRepository answerRepository = mock(EvaluationAnswerRepository.class);
		SkillAnswerRepository skillAnswerRepository = mock(SkillAnswerRepository.class);
		EvaluationQuestionRepository questionRepository = mock(EvaluationQuestionRepository.class);
		TechnicalQuestionRepository technicalQuestionRepository = mock(TechnicalQuestionRepository.class);
		EvaluationTemplateRepository templateRepository = mock(EvaluationTemplateRepository.class);
		EvaluationScoringService scoringService = mock(EvaluationScoringService.class);
		EvaluationEventPublisher eventPublisher = mock(EvaluationEventPublisher.class);
		AlerteEcartService alerteEcartService = mock(AlerteEcartService.class);
		ReferentielFicheClient ficheClient = mock(ReferentielFicheClient.class);
		ReglesEvaluationsService reglesService = mock(ReglesEvaluationsService.class);

		AtomicBoolean dansTransaction = new AtomicBoolean(false);
		PlatformTransactionManager txManager = new PlatformTransactionManager() {
			@Override
			public TransactionStatus getTransaction(TransactionDefinition definition) {
				dansTransaction.set(true);
				return new SimpleTransactionStatus();
			}

			@Override
			public void commit(TransactionStatus status) {
				dansTransaction.set(false);
			}

			@Override
			public void rollback(TransactionStatus status) {
				dansTransaction.set(false);
			}
		};

		EvaluationWorkflowService service = new EvaluationWorkflowService(
				evaluationRepository, campaignRepository, answerRepository, skillAnswerRepository,
				questionRepository, technicalQuestionRepository, templateRepository,
				scoringService, eventPublisher, alerteEcartService);
		service.setFicheClient(ficheClient);
		service.setReglesEvaluationsService(reglesService);
		service.setTransactionManager(txManager);

		UUID evalId = UUID.randomUUID();
		UUID questionId = UUID.randomUUID();
		UUID collabFiche = UUID.randomUUID();
		UUID roCompte = UUID.randomUUID();

		EvaluationCampaign campaign = new EvaluationCampaign();
		campaign.setId(UUID.randomUUID());
		campaign.setType(EvaluationCampaignType.SEMESTRIELLE);
		campaign.setStatut(EvaluationCampaignStatus.ACTIVE);

		Evaluation evaluation = new Evaluation();
		evaluation.setId(evalId);
		evaluation.setCampaign(campaign);
		evaluation.setCollaborateurIdentifiant(collabFiche);
		evaluation.setSuperieurCompteId(roCompte);
		evaluation.setSuperieurNom("Chef");
		evaluation.setValidationSuperieurPar(roCompte);
		evaluation.setStatut(com.hr.evaluation.domain.StatutEvaluationRh.VALIDEE_COLLABORATEUR);

		EvaluationQuestion question = new EvaluationQuestion();
		question.setId(questionId);
		EvaluationAnswer answer = new EvaluationAnswer();
		answer.setEvaluation(evaluation);
		answer.setQuestion(question);

		FicheEvaluation fiche = new FicheEvaluation(
				collabFiche, UUID.randomUUID(), "M-2", "Collab", UUID.randomUUID(), "Tech", "ACTIF",
				"DEV", "MID", "DSI", "Dev", "Web", "COLLABORATEUR", "SERVICE", 12, Boolean.FALSE);
		PolitiqueEvaluations pol = new PolitiqueEvaluations(true, 0, 1, 3, true);

		when(evaluationRepository.findByIdWithCampaign(evalId)).thenReturn(Optional.of(evaluation));
		when(evaluationRepository.findByIdForUpdate(evalId)).thenReturn(Optional.of(evaluation));
		when(questionRepository.findById(questionId)).thenReturn(Optional.of(question));
		when(answerRepository.findByEvaluationIdAndQuestionId(evalId, questionId)).thenReturn(Optional.of(answer));
		when(answerRepository.findByEvaluationIdOrderByQuestionOrdreAsc(evalId)).thenReturn(List.of(answer));
		when(skillAnswerRepository.findByEvaluationIdOrderByQuestionTechniqueOrdreAsc(evalId)).thenReturn(List.of());
		com.hr.evaluation.dto.EvaluationAnalyticsResponse analytics =
				mock(com.hr.evaluation.dto.EvaluationAnalyticsResponse.class);
		when(scoringService.analyser(anyList(), anyList())).thenReturn(analytics);
		when(ficheClient.ficheEvaluation(collabFiche)).thenAnswer(inv -> {
			assertThat(dansTransaction.get()).as("Fiche lue hors transaction").isFalse();
			return Optional.of(fiche);
		});
		when(reglesService.resoudrePourEvaluation("SEMESTRIELLE", fiche)).thenAnswer(inv -> {
			assertThat(dansTransaction.get()).as("Règles évaluées hors transaction").isFalse();
			return pol;
		});

		service.repondreQuestionManager(evalId, questionId, "OK", "RAS", 4);

		ArgumentCaptor<AlerteEcartService.ContextePrecharge> ctxCaptor =
				ArgumentCaptor.forClass(AlerteEcartService.ContextePrecharge.class);
		verify(alerteEcartService).recalculerSiNecessaire(eq(evaluation), eq(question), ctxCaptor.capture());
		assertThat(ctxCaptor.getValue().ficheCollaborateur()).contains(fiche);
		assertThat(ctxCaptor.getValue().politique()).isEqualTo(pol);
	}

	private static CollaborateurEvaluationSnapshot snapshot(
			UUID id, UUID manager, String famille, String seniorite,
			String profil, Integer ancienneteMois, String direction) {
		return new CollaborateurEvaluationSnapshot(
				id, "ACTIF", famille, seniorite, manager, profil,
				UUID.randomUUID(), "Nom " + id, "Poste",
				UUID.randomUUID(), "Manager", famille, seniorite,
				direction, "Dep", "Srv", "DIRECTION", ancienneteMois, Boolean.FALSE);
	}
}
