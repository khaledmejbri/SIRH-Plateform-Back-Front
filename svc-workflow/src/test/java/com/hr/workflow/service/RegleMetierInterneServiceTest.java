package com.hr.workflow.service;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.hr.workflow.catalogue.CatalogueReglesMetier;
import com.hr.workflow.catalogue.CatalogueTypesObjet;
import com.hr.workflow.config.CacheConfig;
import com.hr.workflow.definition.Condition.ConditionFeuille;
import com.hr.workflow.definition.DefinitionCodec;
import com.hr.workflow.definition.DefinitionValidateur;
import com.hr.workflow.definition.DefinitionWorkflow;
import com.hr.workflow.definition.DefinitionWorkflow.OptionsWorkflow;
import com.hr.workflow.definition.NotificationsDynamiquesDefinition;
import com.hr.workflow.definition.ReglesMetierDefinition;
import com.hr.workflow.definition.ReglesMetierDefinition.RegleMetierItem;
import com.hr.workflow.domain.ModeActivation;
import com.hr.workflow.domain.StatutVersion;
import com.hr.workflow.dto.AdminWorkflowDtos.SimulationReglesResponse;
import com.hr.workflow.dto.AdminWorkflowDtos.SimulerReglesRequest;
import com.hr.workflow.dto.WorkflowMoteurDtos.ContexteEvaluationDto;
import com.hr.workflow.dto.WorkflowMoteurDtos.EvaluerLotReglesRequest;
import com.hr.workflow.dto.WorkflowMoteurDtos.EvaluerLotReglesResponse;
import com.hr.workflow.entity.WfActivation;
import com.hr.workflow.entity.WfModele;
import com.hr.workflow.entity.WfModeleVersion;
import com.hr.workflow.repository.WfActivationRepository;
import com.hr.workflow.repository.WfModeleRepository;
import com.hr.workflow.repository.WfModeleVersionRepository;
import com.hr.workflow.web.WorkflowMetierException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.NullNode;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RegleMetierInterneServiceTest {

	@Mock private WfActivationRepository activationRepository;
	@Mock private WfModeleRepository modeleRepository;
	@Mock private WfModeleVersionRepository versionRepository;
	@Mock private ModeleVersionService modeleVersionService;

	private final CatalogueTypesObjet catalogue = new CatalogueTypesObjet();
	private final DefinitionCodec codec = new DefinitionCodec();
	private final DefinitionValidateur validateur = new DefinitionValidateur(catalogue, codec);
	private final JsonMapper jsonMapper = JsonMapper.builder().build();

	private SimpleCacheManager cacheManager;
	private RegleMetierInterneService service;

	@BeforeEach
	void setUp() {
		cacheManager = new SimpleCacheManager();
		cacheManager.setCaches(List.of(new CaffeineCache(
				CacheConfig.CACHE_REGLES_PUBLIEES, Caffeine.newBuilder().maximumSize(200).build())));
		cacheManager.initializeCaches();

		service = new RegleMetierInterneService(
				activationRepository, modeleRepository, versionRepository, modeleVersionService,
				catalogue, codec, validateur, cacheManager);
	}

	private DefinitionWorkflow defTempsTravail() {
		ReglesMetierDefinition rm = new ReglesMetierDefinition(
				"PREMIERE_CORRESPONDANCE",
				List.of(new RegleMetierItem(
						"JF_CADRE", "JF Cadre 26j", null, true,
						new ConditionFeuille("regime_code", "dans", List.of("CADRE_26J")),
						Map.of("comptabiliser_jour_ferie", true, "exporter_jour_ferie_excel", true)
				)),
				Map.of(
						"comptabiliser_jour_ferie", false,
						"exporter_jour_ferie_excel", false,
						"valeur_cellule_jf_exclu", "VIDE"
				)
		);
		return new DefinitionWorkflow(1, "TEMPS_TRAVAIL", new OptionsWorkflow(false), List.of(), null, rm);
	}

	@Test
	void evaluerLot_modeHerite_retourneInactive() {
		WfActivation act = new WfActivation();
		act.setObjetType("TEMPS_TRAVAIL");
		act.setMode(ModeActivation.HERITE);
		when(activationRepository.findByObjetType("TEMPS_TRAVAIL")).thenReturn(Optional.of(act));

		EvaluerLotReglesResponse res = service.evaluerLot("TEMPS_TRAVAIL",
				new EvaluerLotReglesRequest(List.of(new ContexteEvaluationDto("c1", Map.of("regime_code", "CADRE_26J")))));

		assertThat(res.actifEffectif()).isFalse();
		assertThat(res.mode()).isEqualTo(ModeActivation.HERITE);
		assertThat(res.resultats()).isEmpty();
	}

	@Test
	void evaluerLot_modeMoteur_evalueDeuxCollaborateurs() {
		WfActivation act = new WfActivation();
		act.setObjetType("TEMPS_TRAVAIL");
		act.setMode(ModeActivation.MOTEUR);
		when(activationRepository.findByObjetType("TEMPS_TRAVAIL")).thenReturn(Optional.of(act));

		UUID modeleId = UUID.randomUUID();
		WfModele modele = new WfModele();
		modele.setId(modeleId);
		modele.setCode("WF_TEMPS_TRAVAIL");
		when(modeleRepository.findActifParObjetTypeEtSousType("TEMPS_TRAVAIL", null)).thenReturn(Optional.of(modele));

		UUID versionId = UUID.randomUUID();
		WfModeleVersion version = new WfModeleVersion();
		version.setId(versionId);
		version.setNumero(3);
		when(versionRepository.findByModeleIdAndStatut(modeleId, StatutVersion.PUBLIEE)).thenReturn(Optional.of(version));
		when(modeleVersionService.chargerDefinition(versionId)).thenReturn(defTempsTravail());

		EvaluerLotReglesResponse res = service.evaluerLot("TEMPS_TRAVAIL", new EvaluerLotReglesRequest(List.of(
				new ContexteEvaluationDto("cadre-1", Map.of("regime_code", "CADRE_26J")),
				new ContexteEvaluationDto("ouvrier-1", Map.of("regime_code", "REGIME_48H"))
		)));

		assertThat(res.actifEffectif()).isTrue();
		assertThat(res.mode()).isEqualTo(ModeActivation.MOTEUR);
		assertThat(res.modeleCode()).isEqualTo("WF_TEMPS_TRAVAIL");
		assertThat(res.versionNumero()).isEqualTo(3);
		assertThat(res.modeEvaluation()).isEqualTo("PREMIERE_CORRESPONDANCE");
		assertThat(res.resultats()).hasSize(2).containsKeys("cadre-1", "ouvrier-1");

		assertThat(res.resultats().get("cadre-1").cle()).isEqualTo("cadre-1");
		assertThat(res.resultats().get("cadre-1").utiliseDefaut()).isFalse();
		assertThat(res.resultats().get("cadre-1").reglesAppliquees()).containsExactly("JF_CADRE");
		assertThat(res.resultats().get("cadre-1").actions()).containsEntry("comptabiliser_jour_ferie", true);

		assertThat(res.resultats().get("ouvrier-1").cle()).isEqualTo("ouvrier-1");
		assertThat(res.resultats().get("ouvrier-1").utiliseDefaut()).isTrue();
		assertThat(res.resultats().get("ouvrier-1").reglesAppliquees()).isEmpty();
		assertThat(res.resultats().get("ouvrier-1").actions())
				.containsEntry("comptabiliser_jour_ferie", false)
				.containsEntry("valeur_cellule_jf_exclu", "VIDE");

		var json = jsonMapper.readTree(jsonMapper.writeValueAsString(res));
		assertThat(json.get("resultats").isObject()).isTrue();
		assertThat(json.get("resultats").has("cadre-1")).isTrue();
		assertThat(json.get("resultats").has("ouvrier-1")).isTrue();
	}

	@Test
	void evaluerLot_refuseTypeInvalide() {
		assertThatThrownBy(() -> service.evaluerLot("CONGE", new EvaluerLotReglesRequest(List.of())))
				.isInstanceOf(WorkflowMetierException.class)
				.hasFieldOrPropertyWithValue("httpStatus", 400)
				.hasFieldOrPropertyWithValue("code", "TYPE_OBJET_NON_REGLES_METIER");
	}

	@Test
	void simuler_avecDefinitionBrouillonFournie_etSansDefinition() {
		UUID versionId = UUID.randomUUID();
		WfModele modele = new WfModele();
		modele.setObjetType("TEMPS_TRAVAIL");
		WfModeleVersion version = new WfModeleVersion();
		version.setId(versionId);
		version.setModele(modele);
		version.setDefinition(codec.serialiser(defTempsTravail()));
		when(versionRepository.findByIdAvecModele(versionId)).thenReturn(Optional.of(version));

		// Simulation sans définition en ligne -> utilise la version sauvegardée
		SimulationReglesResponse saved = service.simuler(versionId,
				new SimulerReglesRequest(Map.of("regime_code", "CADRE_26J"), null));
		assertThat(saved.reglesAppliquees()).containsExactly("JF_CADRE");
		assertThat(saved.reglesEvaluees()).hasSize(1);
		assertThat(saved.actionsFinales()).containsEntry("comptabiliser_jour_ferie", true);
		var simJson = jsonMapper.readTree(jsonMapper.writeValueAsString(saved));
		assertThat(simJson.has("regles_evaluees")).isTrue();
		assertThat(simJson.has("regles")).isFalse();

		// Simulation avec définition JSON explicite null (et NullNode) -> retombe sur la version sauvegardée
		SimulerReglesRequest reqJsonNull = jsonMapper.readValue(
				"{\"variables\":{\"regime_code\":\"CADRE_26J\"},\"definition\":null}",
				SimulerReglesRequest.class);
		SimulationReglesResponse savedJsonNull = service.simuler(versionId, reqJsonNull);
		assertThat(savedJsonNull.reglesAppliquees()).containsExactly("JF_CADRE");
		assertThat(savedJsonNull.actionsFinales()).containsEntry("comptabiliser_jour_ferie", true);

		SimulationReglesResponse savedNullNode = service.simuler(versionId,
				new SimulerReglesRequest(Map.of("regime_code", "CADRE_26J"), NullNode.getInstance()));
		assertThat(savedNullNode.reglesAppliquees()).containsExactly("JF_CADRE");
		assertThat(savedNullNode.actionsFinales()).containsEntry("comptabiliser_jour_ferie", true);

		// Simulation avec une définition fournie en ligne qui exclut aussi CADRE_26J
		DefinitionWorkflow inline = new DefinitionWorkflow(
				1, "TEMPS_TRAVAIL", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition(
						"PREMIERE_CORRESPONDANCE",
						List.of(new RegleMetierItem("TOUS_EXCL", "Exclusion totale", null, true, null,
								Map.of("comptabiliser_jour_ferie", false, "valeur_cellule_jf_exclu", "RH"))),
						Map.of()
				)
		);
		SimulationReglesResponse simInline = service.simuler(versionId,
				new SimulerReglesRequest(Map.of("regime_code", "CADRE_26J"), jsonMapper.readTree(codec.serialiser(inline))));
		assertThat(simInline.reglesAppliquees()).containsExactly("TOUS_EXCL");
		assertThat(simInline.actionsFinales())
				.containsEntry("comptabiliser_jour_ferie", false)
				.containsEntry("valeur_cellule_jf_exclu", "RH");

		// Définition invalide fournie en ligne -> 400 DEFINITION_INVALIDE
		DefinitionWorkflow invalide = new DefinitionWorkflow(
				1, "TEMPS_TRAVAIL", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition("INCONNU", List.of(), Map.of())
		);
		assertThatThrownBy(() -> service.simuler(versionId,
				new SimulerReglesRequest(Map.of(), jsonMapper.readTree(codec.serialiser(invalide)))))
				.isInstanceOf(WorkflowMetierException.class)
				.hasFieldOrPropertyWithValue("httpStatus", 400)
				.hasFieldOrPropertyWithValue("code", "DEFINITION_INVALIDE");
	}

	@Test
	void evaluerLot_utiliseCacheReglesPubliees_sansReinterrogerLaBase() {
		WfActivation act = new WfActivation();
		act.setObjetType("TEMPS_TRAVAIL");
		act.setMode(ModeActivation.MOTEUR);
		when(activationRepository.findByObjetType("TEMPS_TRAVAIL")).thenReturn(Optional.of(act));

		UUID modeleId = UUID.randomUUID();
		WfModele modele = new WfModele();
		modele.setId(modeleId);
		modele.setCode("WF_TT");
		when(modeleRepository.findActifParObjetTypeEtSousType("TEMPS_TRAVAIL", null)).thenReturn(Optional.of(modele));

		UUID versionId = UUID.randomUUID();
		WfModeleVersion version = new WfModeleVersion();
		version.setId(versionId);
		version.setNumero(1);
		when(versionRepository.findByModeleIdAndStatut(modeleId, StatutVersion.PUBLIEE)).thenReturn(Optional.of(version));
		when(modeleVersionService.chargerDefinition(versionId)).thenReturn(defTempsTravail());

		EvaluerLotReglesRequest req = new EvaluerLotReglesRequest(
				List.of(new ContexteEvaluationDto("c1", Map.of("regime_code", "CADRE_26J"))));

		service.evaluerLot("TEMPS_TRAVAIL", req);
		service.evaluerLot("TEMPS_TRAVAIL", req);

		verify(activationRepository, times(1)).findByObjetType("TEMPS_TRAVAIL");
		verify(modeleRepository, times(1)).findActifParObjetTypeEtSousType("TEMPS_TRAVAIL", null);
		verify(versionRepository, times(1)).findByModeleIdAndStatut(modeleId, StatutVersion.PUBLIEE);
		verify(modeleVersionService, times(1)).chargerDefinition(versionId);
	}

	@Test
	void evaluerLot_pointageLegacyDP27_traduitALaVolee() {
		WfActivation act = new WfActivation();
		act.setObjetType("POINTAGE");
		act.setMode(ModeActivation.MOTEUR);
		when(activationRepository.findByObjetType("POINTAGE")).thenReturn(Optional.of(act));

		UUID modeleId = UUID.randomUUID();
		WfModele modele = new WfModele();
		modele.setId(modeleId);
		modele.setCode("WF_PTG_LEGACY");
		when(modeleRepository.findActifParObjetTypeEtSousType("POINTAGE", null)).thenReturn(Optional.of(modele));

		UUID versionId = UUID.randomUUID();
		WfModeleVersion version = new WfModeleVersion();
		version.setId(versionId);
		version.setNumero(2);
		when(versionRepository.findByModeleIdAndStatut(modeleId, StatutVersion.PUBLIEE)).thenReturn(Optional.of(version));

		UUID site1 = UUID.randomUUID();
		UUID site2 = UUID.randomUUID();
		DefinitionWorkflow legacy = new DefinitionWorkflow(
				1, "POINTAGE", new OptionsWorkflow(false), List.of(),
				new NotificationsDynamiquesDefinition(
						true, "SITES_SELECTIONNES", List.of(site1.toString()), List.of("ENTREE"), "BOTH"));
		when(modeleVersionService.chargerDefinition(versionId)).thenReturn(legacy);

		EvaluerLotReglesResponse res = service.evaluerLot("POINTAGE", new EvaluerLotReglesRequest(List.of(
				new ContexteEvaluationDto("match", Map.of("type_pointage", "ENTREE", "site_id", site1.toString())),
				new ContexteEvaluationDto("autre-site", Map.of("type_pointage", "ENTREE", "site_id", site2.toString()))
		)));

		assertThat(res.actifEffectif()).isTrue();
		assertThat(res.resultats().get("match").reglesAppliquees()).containsExactly("LEGACY_NOTIF_RO");
		assertThat(res.resultats().get("match").actions())
				.containsEntry("notifier_ro", true)
				.containsEntry("canal_notification", "BOTH")
				.containsEntry("notifier_types_pointage", List.of("ENTREE"));
		assertThat(res.resultats().get("autre-site").utiliseDefaut()).isTrue();
		assertThat(res.resultats().get("autre-site").actions())
				.containsEntry("notifier_ro", false)
				.containsEntry("canal_notification", "BOTH");
	}

	@Test
	void evaluerLot_pointageNouveauFormatReglesMetier() {
		WfActivation act = new WfActivation();
		act.setObjetType("POINTAGE");
		act.setMode(ModeActivation.MOTEUR);
		when(activationRepository.findByObjetType("POINTAGE")).thenReturn(Optional.of(act));

		UUID modeleId = UUID.randomUUID();
		WfModele modele = new WfModele();
		modele.setId(modeleId);
		modele.setCode("WF_PTG_BRMS");
		when(modeleRepository.findActifParObjetTypeEtSousType("POINTAGE", null)).thenReturn(Optional.of(modele));

		UUID versionId = UUID.randomUUID();
		WfModeleVersion version = new WfModeleVersion();
		version.setId(versionId);
		version.setNumero(1);
		when(versionRepository.findByModeleIdAndStatut(modeleId, StatutVersion.PUBLIEE)).thenReturn(Optional.of(version));

		DefinitionWorkflow brms = new DefinitionWorkflow(
				1, "POINTAGE", new OptionsWorkflow(false), List.of(), null,
				CatalogueReglesMetier.PRESETS_POINTAGE.get(3).definition());
		when(modeleVersionService.chargerDefinition(versionId)).thenReturn(brms);

		EvaluerLotReglesResponse res = service.evaluerLot("POINTAGE", new EvaluerLotReglesRequest(List.of(
				new ContexteEvaluationDto("en-retard", Map.of("en_retard", true)),
				new ContexteEvaluationDto("a-l-heure", Map.of("en_retard", false))
		)));

		assertThat(res.actifEffectif()).isTrue();
		assertThat(res.resultats().get("en-retard").actions())
				.containsEntry("notifier_ro", true)
				.containsEntry("notifier_rh", true)
				.containsEntry("notifier_uniquement_si_retard", true)
				.containsEntry("notifier_types_pointage", List.of("ENTREE"));
		assertThat(res.resultats().get("a-l-heure").utiliseDefaut()).isTrue();
		assertThat(res.resultats().get("a-l-heure").actions())
				.containsEntry("notifier_ro", false)
				.containsEntry("notifier_rh", false);
	}
}
