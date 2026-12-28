package com.hr.workflow.definition;

import com.hr.workflow.catalogue.CatalogueReglesMetier;
import com.hr.workflow.catalogue.CatalogueTypesObjet;
import com.hr.workflow.definition.Condition.ConditionEt;
import com.hr.workflow.definition.Condition.ConditionFeuille;
import com.hr.workflow.definition.ReglesMetierDefinition.RegleMetierItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PointageDefinitionAdaptateurTest {

	@Test
	void versReglesMetier_defNull_ouDejaReglesMetier() {
		assertThat(PointageDefinitionAdaptateur.versReglesMetier(null)).isNull();

		ReglesMetierDefinition rm = CatalogueReglesMetier.definitionParDefaut("POINTAGE");
		DefinitionWorkflow def = new DefinitionWorkflow(1, "POINTAGE",
				new DefinitionWorkflow.OptionsWorkflow(false), List.of(), null, rm);
		assertThat(PointageDefinitionAdaptateur.versReglesMetier(def)).isSameAs(rm);
	}

	@Test
	void depuisNotificationsDynamiques_notifierRoTrue_touteLaSociete() {
		NotificationsDynamiquesDefinition nd = new NotificationsDynamiquesDefinition(
				true, "TOUTE_LA_SOCIETE", List.of(), List.of("ENTREE", "SORTIE", "ENTREE"), "BOTH");

		ReglesMetierDefinition rm = PointageDefinitionAdaptateur.depuisNotificationsDynamiques(nd);
		assertThat(rm).isNotNull();
		assertThat(rm.modeEvaluation()).isEqualTo("PREMIERE_CORRESPONDANCE");
		assertThat(rm.actionsParDefaut())
				.containsEntry("canal_notification", "BOTH")
				.containsEntry("notifier_ro", false)
				.containsEntry("pauses_activees", true)
				.containsEntry("seuil_pause_auto_heures", new BigDecimal("6.0"));

		assertThat(rm.regles()).hasSize(1);
		RegleMetierItem item = rm.regles().get(0);
		assertThat(item.code()).isEqualTo("LEGACY_NOTIF_RO");
		assertThat(item.active()).isTrue();
		assertThat(item.condition()).isEqualTo(new ConditionFeuille("type_pointage", "dans", List.of("ENTREE", "SORTIE")));
		assertThat(item.actions())
				.containsEntry("notifier_ro", true)
				.containsEntry("notifier_types_pointage", List.of("ENTREE", "SORTIE"))
				.containsEntry("canal_notification", "BOTH");
	}

	@Test
	void depuisNotificationsDynamiques_sitesSelectionnes_creeConditionEt() {
		String site1 = UUID.randomUUID().toString();
		String site2 = UUID.randomUUID().toString();
		NotificationsDynamiquesDefinition nd = new NotificationsDynamiquesDefinition(
				true, "SITES_SELECTIONNES", List.of(site1, site1, site2), List.of("ENTREE"), "WEBSOCKET");

		ReglesMetierDefinition rm = PointageDefinitionAdaptateur.depuisNotificationsDynamiques(nd);
		assertThat(rm.regles()).hasSize(1);
		Condition cond = rm.regles().get(0).condition();
		assertThat(cond).isInstanceOf(ConditionEt.class);
		ConditionEt et = (ConditionEt) cond;
		assertThat(et.et()).containsExactly(
				new ConditionFeuille("type_pointage", "dans", List.of("ENTREE")),
				new ConditionFeuille("site_id", "dans", List.of(site1, site2))
		);
	}

	@Test
	void depuisNotificationsDynamiques_notifierRoFalse_aucuneRegle() {
		NotificationsDynamiquesDefinition nd = new NotificationsDynamiquesDefinition(
				false, "TOUTE_LA_SOCIETE", List.of(), List.of("ENTREE"), "BOTH");

		ReglesMetierDefinition rm = PointageDefinitionAdaptateur.depuisNotificationsDynamiques(nd);
		assertThat(rm.regles()).isEmpty();
		assertThat(rm.actionsParDefaut())
				.containsEntry("notifier_ro", false)
				.containsEntry("canal_notification", "BOTH");

		// Vérifie que la définition convertie est valide au sens du validateur unifié
		CatalogueTypesObjet catalogue = new CatalogueTypesObjet();
		DefinitionValidateur validateur = new DefinitionValidateur(catalogue, new DefinitionCodec());
		DefinitionWorkflow convertie = new DefinitionWorkflow(1, "POINTAGE",
				new DefinitionWorkflow.OptionsWorkflow(false), List.of(), null, rm);
		assertThat(validateur.estValide(validateur.valider(convertie, "POINTAGE"))).isTrue();
	}
}
