package com.hr.workflow.definition;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Définition déclarative d'un bloc de règles métier dynamiques (décision D-P43, type {@code TEMPS_TRAVAIL}).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReglesMetierDefinition(
		@JsonProperty("mode_evaluation") String modeEvaluation,
		@JsonProperty("regles") List<RegleMetierItem> regles,
		@JsonProperty("actions_par_defaut") Map<String, Object> actionsParDefaut
) {
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record RegleMetierItem(
			@JsonProperty("code") String code,
			@JsonProperty("libelle") String libelle,
			@JsonProperty("description") String description,
			@JsonProperty("active") Boolean active,
			@JsonProperty("condition") Condition condition,
			@JsonProperty("actions") Map<String, Object> actions
	) {
	}

	public static ReglesMetierDefinition parDefautTempsTravail() {
		Map<String, Object> actionsDefaut = new LinkedHashMap<>();
		actionsDefaut.put("comptabiliser_jour_ferie", true);
		actionsDefaut.put("exporter_jour_ferie_excel", true);
		actionsDefaut.put("valeur_cellule_jf_exclu", "VIDE");
		return new ReglesMetierDefinition("PREMIERE_CORRESPONDANCE", List.of(), actionsDefaut);
	}
}
