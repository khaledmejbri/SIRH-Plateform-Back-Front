package com.hr.workflow.service;

import com.hr.workflow.catalogue.CatalogueReglesMetier;
import com.hr.workflow.catalogue.CatalogueTypesObjet;
import com.hr.workflow.client.WorkflowReferentielClient;
import com.hr.workflow.client.WorkflowReferentielClient.CollaborateurSimulation;
import com.hr.workflow.definition.Condition.ConditionFeuille;
import com.hr.workflow.definition.DefinitionCodec;
import com.hr.workflow.definition.DefinitionValidateur;
import com.hr.workflow.definition.DefinitionWorkflow;
import com.hr.workflow.definition.DefinitionWorkflow.OptionsWorkflow;
import com.hr.workflow.definition.ReglesMetierDefinition;
import com.hr.workflow.definition.ReglesMetierDefinition.RegleMetierItem;
import com.hr.workflow.dto.AdminWorkflowDtos.RepartitionRegleDto;
import com.hr.workflow.dto.AdminWorkflowDtos.SimulationEffectifResponse;
import com.hr.workflow.dto.AdminWorkflowDtos.SimulerEffectifRequest;
import com.hr.workflow.entity.WfModele;
import com.hr.workflow.entity.WfModeleVersion;
import com.hr.workflow.repository.WfModeleVersionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SimulationEffectifTest {

	@Mock private WfModeleVersionRepository versionRepository;
	@Mock private WorkflowReferentielClient referentielClient;
	@Mock private PlatformTransactionManager transactionManager;

	private final CatalogueTypesObjet catalogue = new CatalogueTypesObjet();
	private final DefinitionCodec codec = new DefinitionCodec();
	private final DefinitionValidateur validateur = new DefinitionValidateur(catalogue, codec);
	private final JsonMapper jsonMapper = JsonMapper.builder().build();

	private SimulationEffectifService service;

	@BeforeEach
	void setUp() {
		when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
		service = new SimulationEffectifService(
				versionRepository, catalogue, codec, validateur, referentielClient, transactionManager);
	}

	@Test
	void simulerEffectif_3Collaborateurs_repartitionPourcentagesNomsSansMatricule_etAppelHorsTransaction() {
		UUID versionId = UUID.randomUUID();
		WfModele modele = new WfModele();
		modele.setObjetType("REGLES_FORMATIONS");
		WfModeleVersion version = new WfModeleVersion();
		version.setId(versionId);
		version.setModele(modele);

		DefinitionWorkflow def = new DefinitionWorkflow(
				1, "REGLES_FORMATIONS", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition(
						"PREMIERE_CORRESPONDANCE",
						List.of(new RegleMetierItem(
								"DIR_TECH_BUDGET", "Budget Direction Technique", null, true,
								new ConditionFeuille("direction", "contient", "Technique"),
								Map.of("plafond_cout_formation", new BigDecimal("5000"), "anciennete_min_mois", 3)
						)),
						Map.of("plafond_cout_formation", new BigDecimal("2000"), "anciennete_min_mois", 6)
				)
		);
		version.setDefinition(codec.serialiser(def));
		when(versionRepository.findByIdAvecModele(versionId)).thenReturn(Optional.of(version));

		CollaborateurSimulation c1 = new CollaborateurSimulation(
				UUID.randomUUID(), "Amira Ben Ali", "Direction Technique", "IT", "Backend",
				"Ingénieur", null, "Tech", "Senior", "COLLABORATEUR", "SERVICE", 24, false);
		CollaborateurSimulation c2 = new CollaborateurSimulation(
				UUID.randomUUID(), "Karim Mansouri", "Direction Technique", "Data", "BI",
				"Analyste", null, "Tech", "Junior", "COLLABORATEUR", "SERVICE", 8, false);
		CollaborateurSimulation c3 = new CollaborateurSimulation(
				UUID.randomUUID(), "Salma Trabelsi", "Direction Financière", "Compta", null,
				"Comptable", null, "Finance", "Confirmé", "RO", "DEPARTEMENT", 36, true);

		AtomicBoolean transactionActivePendantHttp = new AtomicBoolean(true);
		when(referentielClient.populationSimulation(200)).thenAnswer(inv -> {
			transactionActivePendantHttp.set(TransactionSynchronizationManager.isActualTransactionActive());
			return List.of(c1, c2, c3);
		});

		SimulationEffectifResponse res = service.simulerEffectif(versionId,
				new SimulerEffectifRequest(null, Map.of("origine", "RESPONSABLE_OPERATIONNEL"), null));

		assertThat(transactionActivePendantHttp.get()).isFalse();
		assertThat(res.objetType()).isEqualTo("REGLES_FORMATIONS");
		assertThat(res.modeEvaluation()).isEqualTo("PREMIERE_CORRESPONDANCE");
		assertThat(res.totalEvalues()).isEqualTo(3);
		assertThat(res.limiteAppliquee()).isEqualTo(200);
		assertThat(res.repartition()).hasSize(2);

		RepartitionRegleDto g1 = res.repartition().get(0);
		assertThat(g1.cleRegle()).isEqualTo("DIR_TECH_BUDGET");
		assertThat(g1.libelleRegle()).isEqualTo("Budget Direction Technique");
		assertThat(g1.utiliseDefaut()).isFalse();
		assertThat(g1.nbCollaborateurs()).isEqualTo(2);
		assertThat(g1.pourcentage()).isEqualByComparingTo("66.7");
		assertThat(g1.exemplesNoms()).containsExactly("Amira Ben Ali", "Karim Mansouri");
		assertThat(g1.actionsFinales())
				.containsEntry("plafond_cout_formation", new BigDecimal("5000"))
				.containsEntry("anciennete_min_mois", 3);

		RepartitionRegleDto g2 = res.repartition().get(1);
		assertThat(g2.cleRegle()).isEqualTo("DEFAUT");
		assertThat(g2.libelleRegle()).isEqualTo("Règle par défaut (SINON)");
		assertThat(g2.utiliseDefaut()).isTrue();
		assertThat(g2.nbCollaborateurs()).isEqualTo(1);
		assertThat(g2.pourcentage()).isEqualByComparingTo("33.3");
		assertThat(g2.exemplesNoms()).containsExactly("Salma Trabelsi");

		// Vérifie que la réponse JSON ne contient aucun matricule/code employé
		String json = jsonMapper.writeValueAsString(res);
		assertThat(json).doesNotContain("matricule");
	}

	@Test
	void simulerEffectif_limiteBornee_max5ExemplesNoms_etNeRemplacePasScenarioParNull() {
		UUID versionId = UUID.randomUUID();
		WfModele modele = new WfModele();
		modele.setObjetType("REGLES_EVALUATIONS");
		WfModeleVersion version = new WfModeleVersion();
		version.setId(versionId);
		version.setModele(modele);
		version.setDefinition(codec.serialiser(new DefinitionWorkflow(
				1, "REGLES_EVALUATIONS", new OptionsWorkflow(false), List.of(), null,
				CatalogueReglesMetier.PRESETS_REGLES_EVALUATIONS.get(2).definition()
		)));
		when(versionRepository.findByIdAvecModele(versionId)).thenReturn(Optional.of(version));

		// 6 collaborateurs dont la direction/service sont null : ne doivent pas écraser le scénario
		List<CollaborateurSimulation> pop = List.of(
				collab("Nom 1"), collab("Nom 2"), collab("Nom 3"),
				collab("Nom 4"), collab("Nom 5"), collab("Nom 6")
		);
		when(referentielClient.populationSimulation(500)).thenReturn(pop);

		SimulationEffectifResponse res = service.simulerEffectif(versionId,
				new SimulerEffectifRequest(null, Map.of("type_campagne", "TRIMESTRIELLE"), 9999));

		verify(referentielClient).populationSimulation(500);
		assertThat(res.limiteAppliquee()).isEqualTo(500);
		assertThat(res.totalEvalues()).isEqualTo(6);
		assertThat(res.repartition()).hasSize(1);
		RepartitionRegleDto groupe = res.repartition().get(0);
		assertThat(groupe.cleRegle()).isEqualTo("SANS_URGENTE_TRIM");
		assertThat(groupe.exemplesNoms()).hasSize(5)
				.containsExactly("Nom 1", "Nom 2", "Nom 3", "Nom 4", "Nom 5");
		assertThat(groupe.pourcentage()).isEqualByComparingTo("100.0");
		assertThat(groupe.actionsFinales()).containsEntry("alerte_urgente_activee", false);
	}

	private static CollaborateurSimulation collab(String nom) {
		return new CollaborateurSimulation(
				UUID.randomUUID(), nom, null, null, null,
				null, null, null, null, null, null, null, null);
	}
}
