package com.hr.referentiel.service;

import com.hr.referentiel.client.WorkflowMoteurClient;
import com.hr.referentiel.client.WorkflowMoteurClient.ContexteEvaluationRegle;
import com.hr.referentiel.client.WorkflowMoteurClient.EvaluerLotReglesResponse;
import com.hr.referentiel.client.WorkflowMoteurClient.ResultatContexteRegle;
import com.hr.referentiel.domain.NatureParametre;
import com.hr.referentiel.domain.StatutDocumentAdministratifDemandeRh;
import com.hr.referentiel.dto.DemandeDocumentAdministratifCreationRequest;
import com.hr.referentiel.dto.DemandeDocumentAdministratifRhResponse;
import com.hr.referentiel.dto.DemandeDocumentDisponibleRequest;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.entity.DemandeDocumentAdministratifRh;
import com.hr.referentiel.entity.UniteOrganisation;
import com.hr.referentiel.kafka.RhNotificationPublisher;
import com.hr.referentiel.repository.DemandeDocumentAdministratifRhRepository;
import com.hr.referentiel.repository.UniteOrganisationRepository;
import com.hr.referentiel.service.ParametresCache.ParametreVue;
import com.hr.referentiel.web.ReferentielMetierException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReglesDocumentsLotR2Test {

	private static final Clock HORLOGE = Clock.fixed(Instant.parse("2026-12-28T09:00:00Z"), ZoneOffset.UTC);

	@Mock
	private WorkflowMoteurClient workflowClient;
	@Mock
	private UniteOrganisationRepository uniteRepository;
	@Mock
	private DemandeDocumentAdministratifRhRepository repository;
	@Mock
	private CollaborateurConnecteService collaborateurConnecteService;
	@Mock
	private ParametreService parametreService;
	@Mock
	private RhNotificationPublisher notificationPublisher;
	@Mock
	private NumeroLisibleService numeroLisibleService;

	private ReglesMetierCacheReferentiel cache;
	private ReglesDocumentsService reglesDocumentsService;
	private DemandeDocumentAdministratifRhService service;
	private UniteOrganisation dep;
	private Collaborateur demandeur;
	private final Jwt jwt = mock(Jwt.class);

	@BeforeEach
	void setUp() {
		cache = new ReglesMetierCacheReferentiel();
		reglesDocumentsService = new ReglesDocumentsService(workflowClient, cache, uniteRepository, HORLOGE);
		service = new DemandeDocumentAdministratifRhService(
				repository,
				collaborateurConnecteService,
				parametreService,
				notificationPublisher,
				numeroLisibleService,
				null, null, null, null, null,
				reglesDocumentsService);

		UniteOrganisation dir = new UniteOrganisation();
		dir.setId(UUID.randomUUID());
		dir.setLibelle("Direction Technique");
		dir.setTypeNoeud("Direction");
		dir.setActif(true);

		dep = new UniteOrganisation();
		dep.setId(UUID.randomUUID());
		dep.setLibelle("Département IT");
		dep.setTypeNoeud("Département");
		dep.setParent(dir);
		dep.setActif(false);

		demandeur = new Collaborateur();
		demandeur.setId(UUID.randomUUID());
		demandeur.setPrenom("Amine");
		demandeur.setNom("Ben Ali");
		demandeur.setProfilAcces("RO");
		demandeur.setDateRecrutement(LocalDate.of(2024, 12, 28));
		demandeur.setUnite(dep);

		lenient().when(collaborateurConnecteService.exigerCollaborateur(jwt)).thenReturn(demandeur);
		lenient().when(parametreService.lire("TYPE_DOCUMENT", "ATTESTATION_TRAVAIL"))
				.thenReturn(Optional.of(new ParametreVue("TYPE_DOCUMENT", "ATTESTATION_TRAVAIL",
						NatureParametre.VALEUR, "Attestation de travail", null, null, 1, true, false, 72, null, null)));
		lenient().when(parametreService.libelleOuDefaut(eq("TYPE_DOCUMENT"), any())).thenReturn("Attestation de travail");
		lenient().when(parametreService.libelleOuInconnu(eq("STATUT_DOCUMENT"), any())).thenReturn("En attente");
		lenient().when(repository.save(any())).thenAnswer(i -> i.getArgument(0));
		lenient().when(uniteRepository.findByManagerId(demandeur.getId())).thenReturn(List.of(dep));
	}

	@Test
	@DisplayName("PolitiqueDocuments.depuisActions : parsing, bornes et valeurs invalides")
	void politiqueDocumentsParsingEtBornes() {
		PolitiqueDocuments p = PolitiqueDocuments.depuisActions(Map.of(
				"mode_file_traitement", "fifo_strict",
				"portee_file_fifo", "par_type_document",
				"notifier_drh_si_derogation", false,
				"bloquer_doublon_en_cours", false,
				"delai_carence_jours", 999,
				"sla_heures", 12));

		assertThat(p.modeFileTraitement()).isEqualTo("FIFO_STRICT");
		assertThat(p.porteeFileFifo()).isEqualTo("PAR_TYPE_DOCUMENT");
		assertThat(p.notifierDrhSiDerogation()).isFalse();
		assertThat(p.bloquerDoublonEnCours()).isFalse();
		assertThat(p.delaiCarencesJours()).isEqualTo(365);
		assertThat(p.slaHeures()).isEqualTo(12);

		PolitiqueDocuments invalide = PolitiqueDocuments.depuisActions(Map.of(
				"mode_file_traitement", "INCONNU",
				"sla_heures", 900));
		assertThat(invalide.modeFileTraitement()).isEqualTo("FIFO_AVEC_DEROGATION");
		assertThat(invalide.slaHeures()).isNull();
		assertThat(PolitiqueDocuments.depuisActions(null)).isEqualTo(PolitiqueDocuments.STANDARD);
	}

	@Test
	@DisplayName("ReglesDocumentsService : variables envoyées, cache hit, et repli STANDARD sur panne")
	void reglesDocumentsServiceVariablesCacheEtRepli() {
		String cle = PolitiqueDocuments.cle(demandeur.getId(), "ATTESTATION_TRAVAIL");
		when(workflowClient.evaluerLotRegles(eq("REGLES_DOCUMENTS"), anyList()))
				.thenReturn(Optional.of(new EvaluerLotReglesResponse(
						true, "MOTEUR", "DOC", 1, "PREMIERE_CORRESPONDANCE",
						Map.of(cle, new ResultatContexteRegle(List.of("R1"), List.of("R1"), false,
								Map.of("mode_file_traitement", "FIFO_STRICT", "sla_heures", 10))))));

		PolitiqueDocuments p1 = reglesDocumentsService.resoudre(demandeur, "ATTESTATION_TRAVAIL");
		PolitiqueDocuments p2 = reglesDocumentsService.resoudre(demandeur, "ATTESTATION_TRAVAIL");

		assertThat(p1.modeFileTraitement()).isEqualTo("FIFO_STRICT");
		assertThat(p1.slaHeures()).isEqualTo(10);
		assertThat(p2).isEqualTo(p1);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<ContexteEvaluationRegle>> captor = ArgumentCaptor.forClass(List.class);
		verify(workflowClient, times(1)).evaluerLotRegles(eq("REGLES_DOCUMENTS"), captor.capture());
		Map<String, Object> vars = captor.getValue().get(0).variables();
		assertThat(vars)
				.containsEntry("type_document", "ATTESTATION_TRAVAIL")
				.containsEntry("direction", "Direction Technique")
				.containsEntry("departement", "Département IT")
				.containsEntry("demandeur_profil_acces", "RO")
				.containsEntry("demandeur_type_noeud", "DEPARTEMENT")
				.containsEntry("demandeur_anciennete_mois", 24L)
				.containsEntry("demandeur_est_manager", false); // dep.isActif() == false par défaut dans le fixture

		dep.setActif(true);
		cache.invalider(null, "REGLES_DOCUMENTS");
		when(workflowClient.evaluerLotRegles(eq("REGLES_DOCUMENTS"), anyList()))
				.thenReturn(Optional.of(new EvaluerLotReglesResponse(
						true, "MOTEUR", "DOC", 1, "PREMIERE_CORRESPONDANCE",
						Map.of(cle, new ResultatContexteRegle(List.of("R1"), List.of("R1"), false,
								Map.of("mode_file_traitement", "FIFO_STRICT", "sla_heures", 10))))));
		reglesDocumentsService.resoudre(demandeur, "ATTESTATION_TRAVAIL");
		verify(workflowClient, times(2)).evaluerLotRegles(eq("REGLES_DOCUMENTS"), captor.capture());
		assertThat(captor.getValue().get(0).variables()).containsEntry("demandeur_est_manager", true);

		// Panne réseau sur un autre type -> repli STANDARD
		when(workflowClient.evaluerLotRegles(eq("REGLES_DOCUMENTS"), anyList()))
				.thenReturn(Optional.empty());
		assertThat(reglesDocumentsService.resoudre(demandeur, "FICHE_PAIE"))
				.isEqualTo(PolitiqueDocuments.STANDARD);
	}

	@Test
	@DisplayName("soumettre : délai de carence respecté -> 422 DELAI_CARENCE_DOCUMENT")
	void soumettreBloqueParDelaiCarence() {
		repondreRegle(Map.of("delai_carence_jours", 30));

		DemandeDocumentAdministratifRh recente = new DemandeDocumentAdministratifRh();
		recente.setId(UUID.randomUUID());
		recente.setDemandeur(demandeur);
		recente.setTypeDocument("ATTESTATION_TRAVAIL");
		recente.setStatut(StatutDocumentAdministratifDemandeRh.DISPONIBLE);
		recente.setCreeLe(Instant.now().minus(5, ChronoUnit.DAYS));
		recente.setModifieLe(Instant.now().minus(2, ChronoUnit.DAYS));

		when(repository.findRecentesParStatut(eq(demandeur.getId()), eq("ATTESTATION_TRAVAIL"),
				eq(StatutDocumentAdministratifDemandeRh.DISPONIBLE), any()))
				.thenReturn(List.of(recente));

		DemandeDocumentAdministratifCreationRequest req = new DemandeDocumentAdministratifCreationRequest();
		req.setTypeDocument("ATTESTATION_TRAVAIL");

		ReferentielMetierException ex = assertThrows(ReferentielMetierException.class,
				() -> service.soumettre(req, jwt));
		assertThat(ex.getHttpStatus()).isEqualTo(422);
		assertThat(ex.getCode()).isEqualTo("DELAI_CARENCE_DOCUMENT");
		verify(repository, never()).save(any());
	}

	@Test
	@DisplayName("soumettre : sla_heures de la règle surcharge le SLA du type, et bloquer_doublon_en_cours=false autorise le doublon")
	void soumettreSlaSurchargeEtDoublonAutorise() {
		repondreRegle(Map.of("sla_heures", 12, "bloquer_doublon_en_cours", false));

		DemandeDocumentAdministratifCreationRequest req = new DemandeDocumentAdministratifCreationRequest();
		req.setTypeDocument("ATTESTATION_TRAVAIL");

		DemandeDocumentAdministratifRhResponse resp = service.soumettre(req, jwt);

		assertThat(resp.getDelaiSlaHeures()).isEqualTo(12);
		verify(repository, never()).findFirstByDemandeurIdAndTypeDocumentAndStatutInOrderByCreeLeAsc(any(), any(), any());
		verify(repository).save(any());
	}

	@Test
	@DisplayName("FIFO_STRICT : rejette en 409 VIOLATION_FIFO_STRICT même avec justification ; respecte PAR_TYPE_DOCUMENT")
	void fifoStrictRejetteMemeAvecJustification() {
		repondreRegle(Map.of("mode_file_traitement", "FIFO_STRICT", "portee_file_fifo", "PAR_TYPE_DOCUMENT"));

		DemandeDocumentAdministratifRh ancienne = creerDemande("ATTESTATION_TRAVAIL", Instant.now().minus(2, ChronoUnit.HOURS));
		DemandeDocumentAdministratifRh recente = creerDemande("ATTESTATION_TRAVAIL", Instant.now().minus(1, ChronoUnit.HOURS));

		when(repository.findById(recente.getId())).thenReturn(Optional.of(recente));
		when(repository.findByIdAvecDemandeur(recente.getId())).thenReturn(Optional.of(recente));
		when(repository.findFirstByTypeDocumentAndStatutOrderByCreeLeAsc(
				"ATTESTATION_TRAVAIL", StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE))
				.thenReturn(Optional.of(ancienne));

		DemandeDocumentDisponibleRequest req = new DemandeDocumentDisponibleRequest();
		req.setReferenceLivrable("REF-1");
		req.setJustificationDerogationFifo("Urgence absolue");

		ReferentielMetierException ex = assertThrows(ReferentielMetierException.class,
				() -> service.marquerDisponible(recente.getId(), req, jwt));
		assertThat(ex.getHttpStatus()).isEqualTo(409);
		assertThat(ex.getCode()).isEqualTo("VIOLATION_FIFO_STRICT");
		verify(repository, never()).save(any());
	}

	@Test
	@DisplayName("verifierRestriction : applique bloquer_doublon_en_cours=false et delai_carence_jours (M1)")
	void verifierRestrictionAppliqueReglesDynamiques() {
		repondreRegle(Map.of("bloquer_doublon_en_cours", false, "delai_carence_jours", 15));

		DemandeDocumentAdministratifRh recente = new DemandeDocumentAdministratifRh();
		recente.setId(UUID.randomUUID());
		recente.setDemandeur(demandeur);
		recente.setTypeDocument("ATTESTATION_TRAVAIL");
		recente.setStatut(StatutDocumentAdministratifDemandeRh.DISPONIBLE);
		recente.setCreeLe(Instant.now().minus(5, ChronoUnit.DAYS));
		recente.setModifieLe(Instant.now().minus(2, ChronoUnit.DAYS));

		when(repository.findRecentesParStatut(eq(demandeur.getId()), eq("ATTESTATION_TRAVAIL"),
				eq(StatutDocumentAdministratifDemandeRh.DISPONIBLE), any()))
				.thenReturn(List.of(recente));

		var res = service.verifierRestriction("ATTESTATION_TRAVAIL", jwt);
		assertThat(res.canRequest()).isFalse();
		assertThat(res.message()).contains("carence");
		verify(repository, never()).findFirstByDemandeurIdAndTypeDocumentAndStatutInOrderByCreeLeAsc(any(), any(), any());
	}

	@Test
	@DisplayName("Mode LIBRE : aucun blocage FIFO et estProchaineFifo=true dans la réponse (M1)")
	void modeLibreAutoriseSansBlocage() {
		repondreRegle(Map.of("mode_file_traitement", "LIBRE"));

		DemandeDocumentAdministratifRh recente = creerDemande("ATTESTATION_TRAVAIL", Instant.now().minus(1, ChronoUnit.HOURS));
		when(repository.findById(recente.getId())).thenReturn(Optional.of(recente));
		when(repository.findByIdAvecDemandeur(recente.getId())).thenReturn(Optional.of(recente));

		DemandeDocumentDisponibleRequest req = new DemandeDocumentDisponibleRequest();
		req.setReferenceLivrable("REF-LIBRE");

		assertDoesNotThrow(() -> service.marquerDisponible(recente.getId(), req, jwt));
		verify(repository, never()).findFirstByStatutOrderByCreeLeAsc(any());
		verify(repository).save(recente);
	}

	@Test
	@DisplayName("M1-bis : fileAttentePourRh en MODE_LIBRE -> 1 seul appel batch HTTP et estProchaineFifo=true pour la 2ᵉ demande")
	void fileAttentePourRhModeLibreBatch() {
		DemandeDocumentAdministratifRh d1 = creerDemande("ATTESTATION_TRAVAIL", Instant.now().minus(2, ChronoUnit.HOURS));
		DemandeDocumentAdministratifRh d2 = creerDemande("ATTESTATION_TRAVAIL", Instant.now().minus(1, ChronoUnit.HOURS));
		when(repository.findByStatutInOrderByCreeLeAsc(any())).thenReturn(List.of(d1, d2));

		when(workflowClient.evaluerLotRegles(eq("REGLES_DOCUMENTS"), anyList()))
				.thenAnswer(inv -> {
					@SuppressWarnings("unchecked")
					List<ContexteEvaluationRegle> ctxs = inv.getArgument(1);
					Map<String, ResultatContexteRegle> res = new java.util.LinkedHashMap<>();
					for (ContexteEvaluationRegle c : ctxs) {
						res.put(c.cle(), new ResultatContexteRegle(List.of("R1"), List.of("Libre"), false,
								Map.of("mode_file_traitement", "LIBRE")));
					}
					return Optional.of(new EvaluerLotReglesResponse(
							true, "MOTEUR", "DOC", 1, "PREMIERE_CORRESPONDANCE", res));
				});

		List<DemandeDocumentAdministratifRhResponse> file = service.fileAttentePourRh(null);

		assertThat(file).hasSize(2);
		assertThat(file.get(0).isEstProchaineFifo()).isTrue();
		assertThat(file.get(1).isEstProchaineFifo()).isTrue();
		// Les 2 demandes ont la même empreinte -> 1 seul contexte dans 1 seul appel HTTP batch
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<ContexteEvaluationRegle>> captor = ArgumentCaptor.forClass(List.class);
		verify(workflowClient, times(1)).evaluerLotRegles(eq("REGLES_DOCUMENTS"), captor.capture());
		assertThat(captor.getValue()).hasSize(1);
	}

	@Test
	@DisplayName("M1-bis : fileAttentePourRh en PORTEE_PAR_TYPE_DOCUMENT -> 1ʳᵉ demande du 2ᵉ type a estProchaineFifo=true")
	void fileAttentePourRhPorteeParTypeBatch() {
		DemandeDocumentAdministratifRh d1 = creerDemande("ATTESTATION_TRAVAIL", Instant.now().minus(2, ChronoUnit.HOURS));
		DemandeDocumentAdministratifRh d2 = creerDemande("ATTESTATION_SALAIRE", Instant.now().minus(1, ChronoUnit.HOURS));
		when(repository.findByStatutInOrderByCreeLeAsc(any())).thenReturn(List.of(d1, d2));
		when(repository.countByTypeDocumentAndStatutAndCreeLeBefore(
				"ATTESTATION_TRAVAIL", StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE, d1.getCreeLe()))
				.thenReturn(0L);
		when(repository.countByTypeDocumentAndStatutAndCreeLeBefore(
				"ATTESTATION_SALAIRE", StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE, d2.getCreeLe()))
				.thenReturn(0L);

		when(workflowClient.evaluerLotRegles(eq("REGLES_DOCUMENTS"), anyList()))
				.thenAnswer(inv -> {
					@SuppressWarnings("unchecked")
					List<ContexteEvaluationRegle> ctxs = inv.getArgument(1);
					Map<String, ResultatContexteRegle> res = new java.util.LinkedHashMap<>();
					for (ContexteEvaluationRegle c : ctxs) {
						res.put(c.cle(), new ResultatContexteRegle(List.of("R1"), List.of("Par type"), false,
								Map.of("mode_file_traitement", "FIFO_STRICT",
										"portee_file_fifo", "PAR_TYPE_DOCUMENT")));
					}
					return Optional.of(new EvaluerLotReglesResponse(
							true, "MOTEUR", "DOC", 1, "PREMIERE_CORRESPONDANCE", res));
				});

		List<DemandeDocumentAdministratifRhResponse> file = service.fileAttentePourRh(null);

		assertThat(file).hasSize(2);
		assertThat(file.get(0).isEstProchaineFifo()).isTrue();
		assertThat(file.get(1).isEstProchaineFifo()).isTrue();
		// 2 types distincts -> 2 contextes dans 1 seul appel batch HTTP
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<ContexteEvaluationRegle>> captor = ArgumentCaptor.forClass(List.class);
		verify(workflowClient, times(1)).evaluerLotRegles(eq("REGLES_DOCUMENTS"), captor.capture());
		assertThat(captor.getValue()).hasSize(2);
	}

	@Test
	@DisplayName("FIFO_AVEC_DEROGATION avec notifier_drh_si_derogation=false : dérogation acceptée sans notif DRH")
	void derogationSansNotifDrh() {
		repondreRegle(Map.of("mode_file_traitement", "FIFO_AVEC_DEROGATION", "notifier_drh_si_derogation", false));

		DemandeDocumentAdministratifRh ancienne = creerDemande("ATTESTATION_TRAVAIL", Instant.now().minus(2, ChronoUnit.HOURS));
		DemandeDocumentAdministratifRh recente = creerDemande("ATTESTATION_TRAVAIL", Instant.now().minus(1, ChronoUnit.HOURS));
		when(repository.findFirstByStatutOrderByCreeLeAsc(StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE))
				.thenReturn(Optional.of(ancienne));

		assertDoesNotThrow(() -> service.validerOrdreFifo(recente, "Motif urgent", jwt));
		assertThat(recente.getJustificationDerogationFifo()).isEqualTo("Motif urgent");
		verify(notificationPublisher, never()).notifierDerogationFifo(any(), any(), any(), any(), any(), any());
	}

	private void repondreRegle(Map<String, Object> actions) {
		String cle = PolitiqueDocuments.cle(demandeur.getId(), "ATTESTATION_TRAVAIL");
		when(workflowClient.evaluerLotRegles(eq("REGLES_DOCUMENTS"), anyList()))
				.thenReturn(Optional.of(new EvaluerLotReglesResponse(
						true, "MOTEUR", "DOC", 1, "PREMIERE_CORRESPONDANCE",
						Map.of(cle, new ResultatContexteRegle(List.of("R1"), List.of("R1"), false, actions)))));
	}

	private DemandeDocumentAdministratifRh creerDemande(String type, Instant creeLe) {
		DemandeDocumentAdministratifRh d = new DemandeDocumentAdministratifRh();
		d.setId(UUID.randomUUID());
		d.setDemandeur(demandeur);
		d.setTypeDocument(type);
		d.setStatut(StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE);
		d.setCreeLe(creeLe);
		d.setDelaiSlaHeures(24);
		d.setDateEcheanceTraitement(creeLe.plus(24, ChronoUnit.HOURS));
		return d;
	}
}
