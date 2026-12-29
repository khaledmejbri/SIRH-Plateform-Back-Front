package com.hr.workflow.definition;

import com.hr.workflow.catalogue.CatalogueReglesMetier;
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

	@Test
	void tempsTravail_presetJf26JInclusDansJoursTravailles_21Plus1Egal22() {
		var preset = CatalogueReglesMetier.PRESETS_TEMPS_TRAVAIL.get(0);
		assertThat(preset.code()).isEqualTo("PRESET_JF_26J_INCLUS_JT");

		ResultatEvaluationRegles res26j = evaluateur.evaluer(
				preset.definition(),
				Map.of("forfait_jours_mensuel", 26),
				typesVars,
				CatalogueReglesMetier.actionsParCodePour("TEMPS_TRAVAIL"));
		assertThat(res26j.utiliseDefaut()).isFalse();
		assertThat(res26j.actionsFinales())
				.containsEntry("comptabiliser_jour_ferie", true)
				.containsEntry("exporter_jour_ferie_excel", true)
				.containsEntry("inclure_jf_dans_jours_travailles", true);

		ResultatEvaluationRegles resAutre = evaluateur.evaluer(
				preset.definition(),
				Map.of("forfait_jours_mensuel", 22),
				typesVars,
				CatalogueReglesMetier.actionsParCodePour("TEMPS_TRAVAIL"));
		assertThat(resAutre.utiliseDefaut()).isTrue();
		assertThat(resAutre.actionsFinales())
				.containsEntry("comptabiliser_jour_ferie", true)
				.containsEntry("inclure_jf_dans_jours_travailles", false)
				.containsEntry("valeur_cellule_jf_exclu", "VIDE");
	}

	@Test
	void pointage_dataDriven_normaliseEntierDecimalEtMultiListe() {
		CatalogueTypesObjet catalogue = new CatalogueTypesObjet();
		Map<String, TypeVariable> varsPointage = new HashMap<>();
		for (VariableCatalogue vc : catalogue.variablesPour("POINTAGE").values()) {
			varsPointage.put(vc.nom(), vc.type());
		}

		ReglesMetierDefinition def = new ReglesMetierDefinition(
				"PREMIERE_CORRESPONDANCE",
				List.of(new RegleMetierItem(
						"RETARD_CHANTIER", "Retard sur chantier", null, true,
						new ConditionEt(List.of(
								new ConditionFeuille("site_type_lieu", "egal", "EXTERIEUR"),
								new ConditionFeuille("en_retard", "egal", true)
						)),
						Map.of(
								"pauses_activees", "false",
								"pause_auto_deduite_minutes", "60",
								"seuil_pause_auto_heures", "6,5",
								"mode_calcul_journee", " PREMIERE_ENTREE_DERNIERE_SORTIE ",
								"delai_grace_retard_minutes", 15L,
								"notifier_ro", true,
								"notifier_rh", true,
								"notifier_uniquement_si_retard", true,
								"notifier_types_pointage", List.of("ENTREE", "ENTREE", "SORTIE"),
								"canal_notification", "BOTH"
						)
				)),
				CatalogueReglesMetier.actionsParDefautMap("POINTAGE")
		);

		ResultatEvaluationRegles res = evaluateur.evaluer(
				def,
				Map.of("site_type_lieu", "EXTERIEUR", "en_retard", true, "retard_minutes", 20),
				varsPointage,
				CatalogueReglesMetier.actionsParCodePour("POINTAGE"));

		assertThat(res.utiliseDefaut()).isFalse();
		assertThat(res.reglesAppliquees()).containsExactly("RETARD_CHANTIER");
		assertThat(res.actionsFinales())
				.containsEntry("pauses_activees", false)
				.containsEntry("pause_auto_deduite_minutes", 60)
				.containsEntry("seuil_pause_auto_heures", new BigDecimal("6.5"))
				.containsEntry("mode_calcul_journee", "PREMIERE_ENTREE_DERNIERE_SORTIE")
				.containsEntry("delai_grace_retard_minutes", 15)
				.containsEntry("notifier_ro", true)
				.containsEntry("notifier_rh", true)
				.containsEntry("notifier_types_pointage", List.of("ENTREE", "SORTIE"))
				.containsEntry("canal_notification", "BOTH");
	}

	@Test
	void pointage_siteIdUuid_insensibleALaCasse() {
		CatalogueTypesObjet catalogue = new CatalogueTypesObjet();
		Map<String, TypeVariable> varsPointage = new HashMap<>();
		for (VariableCatalogue vc : catalogue.variablesPour("POINTAGE").values()) {
			varsPointage.put(vc.nom(), vc.type());
		}

		String uuidMin = "550e8400-e29b-41d4-a716-446655440000";
		String uuidMaj = "550E8400-E29B-41D4-A716-446655440000";

		ReglesMetierDefinition defEgal = new ReglesMetierDefinition(
				"PREMIERE_CORRESPONDANCE",
				List.of(new RegleMetierItem(
						"SITE_EGAL", "Match UUID egal", null, true,
						new ConditionFeuille("site_id", "egal", uuidMaj),
						Map.of("notifier_ro", true)
				)),
				Map.of("notifier_ro", false)
		);
		assertThat(evaluateur.evaluer(defEgal, Map.of("site_id", uuidMin), varsPointage,
				CatalogueReglesMetier.actionsParCodePour("POINTAGE")).actionsFinales())
				.containsEntry("notifier_ro", true);

		ReglesMetierDefinition defDans = new ReglesMetierDefinition(
				"PREMIERE_CORRESPONDANCE",
				List.of(new RegleMetierItem(
						"SITE_DANS", "Match UUID dans", null, true,
						new ConditionFeuille("site_id", "dans", List.of(uuidMaj)),
						Map.of("notifier_ro", true)
				)),
				Map.of("notifier_ro", false)
		);
		assertThat(evaluateur.evaluer(defDans, Map.of("site_id", uuidMin), varsPointage,
				CatalogueReglesMetier.actionsParCodePour("POINTAGE")).actionsFinales())
				.containsEntry("notifier_ro", true);

		ReglesMetierDefinition defDifferent = new ReglesMetierDefinition(
				"PREMIERE_CORRESPONDANCE",
				List.of(new RegleMetierItem(
						"SITE_DIFF", "UUID different", null, true,
						new ConditionFeuille("site_id", "different", uuidMaj),
						Map.of("notifier_ro", true)
				)),
				Map.of("notifier_ro", false)
		);
		assertThat(evaluateur.evaluer(defDifferent, Map.of("site_id", uuidMin), varsPointage,
				CatalogueReglesMetier.actionsParCodePour("POINTAGE")).actionsFinales())
				.containsEntry("notifier_ro", false);

		ReglesMetierDefinition defHors = new ReglesMetierDefinition(
				"PREMIERE_CORRESPONDANCE",
				List.of(new RegleMetierItem(
						"SITE_HORS", "UUID hors", null, true,
						new ConditionFeuille("site_id", "hors", List.of(uuidMaj)),
						Map.of("notifier_ro", true)
				)),
				Map.of("notifier_ro", false)
		);
		assertThat(evaluateur.evaluer(defHors, Map.of("site_id", uuidMin), varsPointage,
				CatalogueReglesMetier.actionsParCodePour("POINTAGE")).actionsFinales())
				.containsEntry("notifier_ro", false);
	}

	@Test
	void reglesDocuments_presetsEvaluation() {
		CatalogueTypesObjet catalogue = new CatalogueTypesObjet();
		Map<String, TypeVariable> varsDoc = new HashMap<>();
		for (VariableCatalogue vc : catalogue.variablesPour("REGLES_DOCUMENTS").values()) {
			varsDoc.put(vc.nom(), vc.type());
		}
		var specsDoc = CatalogueReglesMetier.actionsParCodePour("REGLES_DOCUMENTS");

		var fifoStrict = CatalogueReglesMetier.PRESETS_REGLES_DOCUMENTS.get(0);
		assertThat(fifoStrict.code()).isEqualTo("PRESET_DOC_FIFO_STRICT");
		assertThat(evaluateur.evaluer(fifoStrict.definition(), Map.of("type_document", "ATTESTATION"), varsDoc, specsDoc)
				.actionsFinales())
				.containsEntry("mode_file_traitement", "FIFO_STRICT")
				.containsEntry("portee_file_fifo", "GLOBALE");

		var libre = CatalogueReglesMetier.PRESETS_REGLES_DOCUMENTS.get(1);
		assertThat(libre.code()).isEqualTo("PRESET_DOC_LIBRE");
		assertThat(evaluateur.evaluer(libre.definition(), Map.of(), varsDoc, specsDoc)
				.actionsFinales())
				.containsEntry("mode_file_traitement", "LIBRE")
				.containsEntry("bloquer_doublon_en_cours", false);

		var carence30 = CatalogueReglesMetier.PRESETS_REGLES_DOCUMENTS.get(2);
		assertThat(carence30.code()).isEqualTo("PRESET_DOC_CARENCE_30");
		assertThat(evaluateur.evaluer(carence30.definition(), Map.of(), varsDoc, specsDoc)
				.actionsFinales())
				.containsEntry("delai_carence_jours", 30);
	}

	@Test
	void reglesConges_presetsEvaluation() {
		CatalogueTypesObjet catalogue = new CatalogueTypesObjet();
		Map<String, TypeVariable> varsConge = new HashMap<>();
		for (VariableCatalogue vc : catalogue.variablesPour("REGLES_CONGES").values()) {
			varsConge.put(vc.nom(), vc.type());
		}
		var specsConge = CatalogueReglesMetier.actionsParCodePour("REGLES_CONGES");

		// Preset 1 : préavis 7 jours pour congé annuel
		var preavis = CatalogueReglesMetier.PRESETS_REGLES_CONGES.get(0);
		assertThat(preavis.code()).isEqualTo("PRESET_CONGE_PREAVIS_7J");
		ResultatEvaluationRegles resAnnuel = evaluateur.evaluer(
				preavis.definition(), Map.of("type_conge", "ANNUEL"), varsConge, specsConge);
		assertThat(resAnnuel.utiliseDefaut()).isFalse();
		assertThat(resAnnuel.actionsFinales())
				.containsEntry("delai_prevenance_jours", 7)
				.containsEntry("autoriser_demande_retroactive", false);

		ResultatEvaluationRegles resAutre = evaluateur.evaluer(
				preavis.definition(), Map.of("type_conge", "EXCEPTIONNEL"), varsConge, specsConge);
		assertThat(resAutre.utiliseDefaut()).isTrue();
		assertThat(resAutre.actionsFinales())
				.containsEntry("delai_prevenance_jours", 0)
				.containsEntry("autoriser_demande_retroactive", true);

		// Preset 2 : pièce jointe obligatoire si maladie > 2 jours
		var pjMaladie = CatalogueReglesMetier.PRESETS_REGLES_CONGES.get(1);
		assertThat(pjMaladie.code()).isEqualTo("PRESET_CONGE_PJ_MALADIE");
		assertThat(evaluateur.evaluer(pjMaladie.definition(),
				Map.of("type_conge", "MALADIE", "jours_decomptes", new BigDecimal("2.5")), varsConge, specsConge)
				.actionsFinales())
				.containsEntry("piece_jointe_obligatoire", true);
		assertThat(evaluateur.evaluer(pjMaladie.definition(),
				Map.of("type_conge", "MALADIE", "jours_decomptes", new BigDecimal("2.0")), varsConge, specsConge)
				.actionsFinales())
				.doesNotContainKey("piece_jointe_obligatoire");
		assertThat(evaluateur.evaluer(pjMaladie.definition(),
				Map.of("type_conge", "ANNUEL", "jours_decomptes", new BigDecimal("5.0")), varsConge, specsConge)
				.actionsFinales())
				.doesNotContainKey("piece_jointe_obligatoire");

		// Preset 3 : découvert jusqu'à -3 jours
		var decouvert = CatalogueReglesMetier.PRESETS_REGLES_CONGES.get(2);
		assertThat(decouvert.code()).isEqualTo("PRESET_CONGE_DECOUVERT_3J");
		assertThat(evaluateur.evaluer(decouvert.definition(), Map.of(), varsConge, specsConge)
				.actionsFinales())
				.containsEntry("autoriser_solde_negatif", true)
				.containsEntry("plafond_solde_negatif_jours", new BigDecimal("3.0"));
	}
}
