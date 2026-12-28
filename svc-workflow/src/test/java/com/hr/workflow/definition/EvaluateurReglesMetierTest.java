package com.hr.workflow.definition;

import com.hr.workflow.catalogue.CatalogueTypesObjet;
import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeVariable;
import com.hr.workflow.catalogue.CatalogueTypesObjet.VariableCatalogue;
import com.hr.workflow.definition.Condition.ConditionEt;
import com.hr.workflow.definition.Condition.ConditionFeuille;
import com.hr.workflow.definition.Condition.ConditionNon;
import com.hr.workflow.definition.Condition.ConditionOu;
import com.hr.workflow.definition.EvaluateurReglesMetier.ResultatEvaluationRegles;
import com.hr.workflow.definition.ReglesMetierDefinition.RegleMetierItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EvaluateurReglesMetierTest {

	private EvaluateurReglesMetier evaluateur;
	private Map<String, TypeVariable> typesVars;

	@BeforeEach
	void setUp() {
		evaluateur = new EvaluateurReglesMetier();
		CatalogueTypesObjet catalogue = new CatalogueTypesObjet();
		typesVars = new HashMap<>();
		for (VariableCatalogue vc : catalogue.variablesPour("TEMPS_TRAVAIL").values()) {
			typesVars.put(vc.nom(), vc.type());
		}
	}

	@Test
	void scenarioClient_jfCadre26JUniquement_vsRegime48H() {
		ReglesMetierDefinition def = new ReglesMetierDefinition(
				"PREMIERE_CORRESPONDANCE",
				List.of(new RegleMetierItem(
						"JF_CADRE", "Cadre 26j — JF inclus", null, true,
						new ConditionFeuille("regime_code", "dans", List.of("CADRE_26J")),
						Map.of("comptabiliser_jour_ferie", true, "exporter_jour_ferie_excel", true)
				)),
				Map.of(
						"comptabiliser_jour_ferie", false,
						"exporter_jour_ferie_excel", false,
						"valeur_cellule_jf_exclu", "VIDE"
				)
		);

		ResultatEvaluationRegles cadre = evaluateur.evaluer(def, Map.of("regime_code", "CADRE_26J"), typesVars);
		assertThat(cadre.utiliseDefaut()).isFalse();
		assertThat(cadre.reglesAppliquees()).containsExactly("JF_CADRE");
		assertThat(cadre.reglesLibelles()).containsExactly("Cadre 26j — JF inclus");
		assertThat(cadre.actionsFinales())
				.containsEntry("comptabiliser_jour_ferie", true)
				.containsEntry("exporter_jour_ferie_excel", true)
				.containsEntry("valeur_cellule_jf_exclu", "VIDE");

		ResultatEvaluationRegles r48h = evaluateur.evaluer(def, Map.of("regime_code", "REGIME_48H"), typesVars);
		assertThat(r48h.utiliseDefaut()).isTrue();
		assertThat(r48h.reglesAppliquees()).isEmpty();
		assertThat(r48h.actionsFinales())
				.containsEntry("comptabiliser_jour_ferie", false)
				.containsEntry("exporter_jour_ferie_excel", false)
				.containsEntry("valeur_cellule_jf_exclu", "VIDE");
	}

	@Test
	void modePremiereCorrespondance_vsCumulative_avecRegleDesactivee() {
		RegleMetierItem rDesactivee = new RegleMetierItem(
				"R_OFF", "Règle désactivée", null, false,
				null,
				Map.of("observation_excel", "NE PAS APPLIQUER")
		);
		RegleMetierItem r1 = new RegleMetierItem(
				"R_UN", "Première règle", null, true,
				new ConditionFeuille("regime_code", "egal", "CADRE_26J"),
				Map.of("comptabiliser_jour_ferie", true, "observation_excel", "Regle 1")
		);
		RegleMetierItem r2 = new RegleMetierItem(
				"R_DEUX", "Seconde règle", null, true,
				new ConditionFeuille("departement", "egal", "technique"),
				Map.of("seuil_jour_travaille_heures", "6,5", "observation_excel", "Regle 2")
		);
		Map<String, Object> vars = Map.of("regime_code", "CADRE_26J", "departement", "Technique");

		ReglesMetierDefinition defPremiere = new ReglesMetierDefinition(
				"PREMIERE_CORRESPONDANCE",
				List.of(rDesactivee, r1, r2),
				Map.of("comptabiliser_jour_ferie", false)
		);
		ResultatEvaluationRegles resPrem = evaluateur.evaluer(defPremiere, vars, typesVars);
		assertThat(resPrem.reglesAppliquees()).containsExactly("R_UN");
		assertThat(resPrem.actionsFinales())
				.containsEntry("comptabiliser_jour_ferie", true)
				.containsEntry("observation_excel", "Regle 1")
				.doesNotContainKey("seuil_jour_travaille_heures");
		assertThat(resPrem.reglesEvaluees().get(0).correspond()).isFalse();
		assertThat(resPrem.reglesEvaluees().get(0).appliquee()).isFalse();
		assertThat(resPrem.reglesEvaluees().get(1).correspond()).isTrue();
		assertThat(resPrem.reglesEvaluees().get(1).appliquee()).isTrue();
		// En mode PREMIERE_CORRESPONDANCE, r2 correspond mais n'est pas appliquée (lisibilité simulateur)
		assertThat(resPrem.reglesEvaluees().get(2).correspond()).isTrue();
		assertThat(resPrem.reglesEvaluees().get(2).appliquee()).isFalse();

		ReglesMetierDefinition defCumul = new ReglesMetierDefinition(
				"CUMULATIVE",
				List.of(rDesactivee, r1, r2),
				Map.of("comptabiliser_jour_ferie", false)
		);
		ResultatEvaluationRegles resCumul = evaluateur.evaluer(defCumul, vars, typesVars);
		assertThat(resCumul.reglesAppliquees()).containsExactly("R_UN", "R_DEUX");
		assertThat(resCumul.actionsFinales())
				.containsEntry("comptabiliser_jour_ferie", true)
				.containsEntry("observation_excel", "Regle 2")
				.containsEntry("seuil_jour_travaille_heures", new BigDecimal("6.5"));
	}

	@Test
	void conditionComposee_etOuNon_avecAccentsEtCasse() {
		Condition cond = new ConditionEt(List.of(
				new ConditionOu(List.of(
						new ConditionFeuille("regime_code", "egal", "CADRE_26J"),
						new ConditionFeuille("regime_code", "egal", "FORFAIT_OPS")
				)),
				new ConditionNon(new ConditionFeuille("departement", "egal", "securite"))
		));
		ReglesMetierDefinition def = new ReglesMetierDefinition(
				"PREMIERE_CORRESPONDANCE",
				List.of(new RegleMetierItem("R_COMB", "Règle combinée", null, true, cond,
						Map.of("inclure_dans_export_excel", false))),
				Map.of("inclure_dans_export_excel", true)
		);

		assertThat(evaluateur.evaluer(def,
				Map.of("regime_code", "CADRE_26J", "departement", "Ingénierie"), typesVars)
				.actionsFinales()).containsEntry("inclure_dans_export_excel", false);

		assertThat(evaluateur.evaluer(def,
				Map.of("regime_code", "CADRE_26J", "departement", "Sécurité"), typesVars)
				.actionsFinales()).containsEntry("inclure_dans_export_excel", true);
	}
}
