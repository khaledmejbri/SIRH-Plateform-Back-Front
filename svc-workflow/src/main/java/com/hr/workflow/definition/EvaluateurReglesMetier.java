package com.hr.workflow.definition;

import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeVariable;
import com.hr.workflow.definition.ReglesMetierDefinition.RegleMetierItem;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Évaluateur pur (sans Spring) des règles métier dynamiques (décision D-P43).
 */
public class EvaluateurReglesMetier {

	public static final String MODE_PREMIERE_CORRESPONDANCE = "PREMIERE_CORRESPONDANCE";
	public static final String MODE_CUMULATIVE = "CUMULATIVE";

	private static final Set<String> ACTIONS_BOOLEENNES = Set.of(
			"comptabiliser_jour_ferie",
			"exporter_jour_ferie_excel",
			"generer_heures_sup",
			"inclure_dans_export_excel"
	);
	private static final Set<String> ACTIONS_DECIMALES = Set.of("seuil_jour_travaille_heures");

	private final EvaluateurCondition evaluateurCondition;

	public EvaluateurReglesMetier() {
		this(new EvaluateurCondition());
	}

	public EvaluateurReglesMetier(EvaluateurCondition evaluateurCondition) {
		this.evaluateurCondition = evaluateurCondition;
	}

	public record RegleEvaluee(
			String code,
			String libelle,
			boolean active,
			boolean correspond,
			boolean appliquee,
			Map<String, Object> actions
	) {
	}

	public record ResultatEvaluationRegles(
			String modeEvaluation,
			List<RegleEvaluee> reglesEvaluees,
			List<String> reglesAppliquees,
			List<String> reglesLibelles,
			boolean utiliseDefaut,
			Map<String, Object> actionsFinales
	) {
	}

	public ResultatEvaluationRegles evaluer(
			ReglesMetierDefinition def,
			Map<String, Object> variables,
			Map<String, TypeVariable> typesVars) {
		if (def == null) {
			return new ResultatEvaluationRegles(
					MODE_PREMIERE_CORRESPONDANCE,
					List.of(),
					List.of(),
					List.of(),
					true,
					Map.of()
			);
		}

		String mode = MODE_CUMULATIVE.equals(def.modeEvaluation())
				? MODE_CUMULATIVE
				: MODE_PREMIERE_CORRESPONDANCE;

		Map<String, Object> actionsFinales = new LinkedHashMap<>();
		appliquerActionsNonNulles(def.actionsParDefaut(), actionsFinales);

		Map<String, Object> vars = variables != null ? variables : Map.of();
		Map<String, TypeVariable> types = typesVars != null ? typesVars : Map.of();
		List<RegleMetierItem> regles = def.regles() != null ? def.regles() : List.of();

		List<RegleEvaluee> evaluees = new ArrayList<>(regles.size());
		List<String> codesAppliques = new ArrayList<>();
		List<String> libellesAppliques = new ArrayList<>();
		boolean premiereCorrespondanceTrouvee = false;

		for (RegleMetierItem regle : regles) {
			if (regle == null) {
				continue;
			}
			boolean active = !Boolean.FALSE.equals(regle.active());
			boolean correspond = false;
			boolean appliquee = false;

			if (active) {
				correspond = regle.condition() == null
						|| evaluateurCondition.evaluer(regle.condition(), vars, types);
				if (correspond) {
					if (MODE_CUMULATIVE.equals(mode)) {
						appliquee = true;
					} else if (!premiereCorrespondanceTrouvee) {
						appliquee = true;
						premiereCorrespondanceTrouvee = true;
					}
				}
			}

			Map<String, Object> actionsRegle = normaliserActions(regle.actions());
			if (appliquee) {
				actionsFinales.putAll(actionsRegle);
				codesAppliques.add(regle.code());
				libellesAppliques.add(regle.libelle());
			}

			evaluees.add(new RegleEvaluee(
					regle.code(),
					regle.libelle(),
					active,
					correspond,
					appliquee,
					actionsRegle
			));
		}

		return new ResultatEvaluationRegles(
				mode,
				List.copyOf(evaluees),
				List.copyOf(codesAppliques),
				List.copyOf(libellesAppliques),
				codesAppliques.isEmpty(),
				actionsFinales
		);
	}

	private static void appliquerActionsNonNulles(Map<String, Object> source, Map<String, Object> cible) {
		if (source == null || source.isEmpty()) {
			return;
		}
		cible.putAll(normaliserActions(source));
	}

	private static Map<String, Object> normaliserActions(Map<String, Object> source) {
		Map<String, Object> out = new LinkedHashMap<>();
		if (source == null || source.isEmpty()) {
			return out;
		}
		for (Map.Entry<String, Object> entry : source.entrySet()) {
			String cle = entry.getKey();
			Object val = entry.getValue();
			if (cle == null || val == null) {
				continue;
			}
			out.put(cle, normaliserValeurAction(cle, val));
		}
		return out;
	}

	private static Object normaliserValeurAction(String cle, Object val) {
		if (ACTIONS_BOOLEENNES.contains(cle)) {
			if (val instanceof Boolean b) {
				return b;
			}
			if (val instanceof String s) {
				if ("true".equalsIgnoreCase(s.trim())) {
					return Boolean.TRUE;
				}
				if ("false".equalsIgnoreCase(s.trim())) {
					return Boolean.FALSE;
				}
			}
			return val;
		}
		if (ACTIONS_DECIMALES.contains(cle)) {
			if (val instanceof BigDecimal bd) {
				return bd;
			}
			if (val instanceof Number n) {
				try {
					return new BigDecimal(n.toString());
				} catch (NumberFormatException ignored) {
					return val;
				}
			}
			if (val instanceof String s) {
				try {
					return new BigDecimal(s.trim().replace(',', '.'));
				} catch (NumberFormatException ignored) {
					return val;
				}
			}
			return val;
		}
		if ("valeur_cellule_jf_exclu".equals(cle) && val instanceof String s) {
			return s.trim();
		}
		return val;
	}
}
