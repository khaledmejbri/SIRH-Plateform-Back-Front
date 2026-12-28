package com.hr.workflow.definition;

import com.hr.workflow.catalogue.CatalogueReglesMetier;
import com.hr.workflow.definition.Condition.ConditionEt;
import com.hr.workflow.definition.Condition.ConditionFeuille;
import com.hr.workflow.definition.ReglesMetierDefinition.RegleMetierItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Adaptateur de rétro-compatibilité D-P27 → D-P44 :
 * traduit à la volée une {@link DefinitionWorkflow} de {@code POINTAGE} contenant encore
 * {@code notifications_dynamiques} en {@link ReglesMetierDefinition} équivalente, sans modifier la base.
 */
public final class PointageDefinitionAdaptateur {

	public static final String CODE_REGLE_LEGACY_NOTIF_RO = "LEGACY_NOTIF_RO";
	private static final Set<String> CANAUX_VALIDES = Set.of("WEBSOCKET", "BOTH");

	private PointageDefinitionAdaptateur() {
	}

	/**
	 * Extrait la {@link ReglesMetierDefinition} d'une définition : retourne directement
	 * {@code def.reglesMetier()} si présente, sinon traduit {@code notificationsDynamiques} pour {@code POINTAGE}.
	 */
	public static ReglesMetierDefinition versReglesMetier(DefinitionWorkflow def) {
		if (def == null) {
			return null;
		}
		if (def.reglesMetier() != null) {
			return def.reglesMetier();
		}
		if (def.notificationsDynamiques() != null) {
			return depuisNotificationsDynamiques(def.notificationsDynamiques());
		}
		return null;
	}

	/**
	 * Traduit un bloc hérité {@link NotificationsDynamiquesDefinition} (D-P27) en {@link ReglesMetierDefinition} (D-P44).
	 */
	public static ReglesMetierDefinition depuisNotificationsDynamiques(NotificationsDynamiquesDefinition nd) {
		if (nd == null) {
			return null;
		}
		String canal = nd.canal() != null && CANAUX_VALIDES.contains(nd.canal())
				? nd.canal()
				: "WEBSOCKET";

		Map<String, Object> actionsDefaut = new LinkedHashMap<>(
				CatalogueReglesMetier.actionsParDefautMap(CatalogueReglesMetier.OBJET_TYPE_POINTAGE));
		actionsDefaut.put("canal_notification", canal);
		actionsDefaut.put("notifier_ro", false);

		List<RegleMetierItem> regles = new ArrayList<>();
		if (Boolean.TRUE.equals(nd.notifierRo())) {
			List<String> types = dedoublonnerNonVides(nd.typesPointage());
			Condition condition = new ConditionFeuille("type_pointage", "dans", types);

			if ("SITES_SELECTIONNES".equals(nd.porteeSites())) {
				List<String> siteIds = dedoublonnerNonVides(nd.siteIds());
				if (!siteIds.isEmpty()) {
					condition = new ConditionEt(List.of(
							condition,
							new ConditionFeuille("site_id", "dans", siteIds)
					));
				}
			}

			Map<String, Object> actionsRegle = new LinkedHashMap<>();
			actionsRegle.put("notifier_ro", true);
			actionsRegle.put("notifier_types_pointage", types);
			actionsRegle.put("canal_notification", canal);

			regles.add(new RegleMetierItem(
					CODE_REGLE_LEGACY_NOTIF_RO,
					"Notification responsable (règle héritée D-P27)",
					"Règle convertie automatiquement depuis la configuration notifications_dynamiques.",
					true,
					condition,
					actionsRegle
			));
		}

		return new ReglesMetierDefinition(
				EvaluateurReglesMetier.MODE_PREMIERE_CORRESPONDANCE,
				List.copyOf(regles),
				actionsDefaut
		);
	}

	private static List<String> dedoublonnerNonVides(List<String> bruts) {
		if (bruts == null || bruts.isEmpty()) {
			return List.of();
		}
		Set<String> uniques = new LinkedHashSet<>();
		for (String raw : bruts) {
			if (raw != null && !raw.isBlank()) {
				uniques.add(raw.trim());
			}
		}
		return List.copyOf(uniques);
	}
}
