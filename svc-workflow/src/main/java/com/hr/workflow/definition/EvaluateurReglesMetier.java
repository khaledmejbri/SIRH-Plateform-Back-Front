package com.hr.workflow.definition;

import com.hr.workflow.catalogue.CatalogueReglesMetier;
import com.hr.workflow.catalogue.CatalogueTypesObjet.ActionRegleMetierCatalogue;
import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeActionRegle;
import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeVariable;
import com.hr.workflow.definition.ReglesMetierDefinition.RegleMetierItem;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Évaluateur pur (sans Spring), 100 % data-driven, des règles métier dynamiques (décisions D-P43 / D-P44).
 */
public class EvaluateurReglesMetier {

	public static final String MODE_PREMIERE_CORRESPONDANCE = "PREMIERE_CORRESPONDANCE";
	public static final String MODE_CUMULATIVE = "CUMULATIVE";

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

	/** Surcharge de rétro-compatibilité à 3 arguments (utilise le registre consolidé {@link CatalogueReglesMetier}). */
	public ResultatEvaluationRegles evaluer(
			ReglesMetierDefinition def,
			Map<String, Object> variables,
			Map<String, TypeVariable> typesVars) {
		return evaluer(def, variables, typesVars, CatalogueReglesMetier.specsActionsCompat());
	}

	/** Évaluation data-driven à partir des spécifications d'actions du domaine. */
	public ResultatEvaluationRegles evaluer(
			ReglesMetierDefinition def,
			Map<String, Object> variables,
			Map<String, TypeVariable> typesVars,
			Map<String, ActionRegleMetierCatalogue> specsActions) {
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

		Map<String, ActionRegleMetierCatalogue> specs = specsActions != null ? specsActions : Map.of();
		Map<String, Object> actionsFinales = new LinkedHashMap<>();
		appliquerActionsNonNulles(def.actionsParDefaut(), actionsFinales, specs);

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

			Map<String, Object> actionsRegle = normaliserActions(regle.actions(), specs);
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

	private static void appliquerActionsNonNulles(
			Map<String, Object> source,
			Map<String, Object> cible,
			Map<String, ActionRegleMetierCatalogue> specs) {
		if (source == null || source.isEmpty()) {
			return;
		}
		cible.putAll(normaliserActions(source, specs));
	}

	private static Map<String, Object> normaliserActions(
			Map<String, Object> source,
			Map<String, ActionRegleMetierCatalogue> specs) {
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
			ActionRegleMetierCatalogue spec = specs.get(cle);
			out.put(cle, spec != null ? normaliserSelonType(spec.type(), val) : val);
		}
		return out;
	}

	private static Object normaliserSelonType(TypeActionRegle type, Object val) {
		if (type == null) {
			return val;
		}
		return switch (type) {
			case BOOLEEN -> normaliserBooleen(val);
			case ENTIER -> normaliserEntier(val);
			case DECIMAL -> normaliserDecimal(val);
			case TEXTE -> val instanceof String s ? s : val.toString();
			case LISTE -> val instanceof String s ? s.trim() : val;
			case MULTI_LISTE -> normaliserMultiListe(val);
		};
	}

	private static Object normaliserBooleen(Object val) {
		if (val instanceof Boolean b) {
			return b;
		}
		if (val instanceof String s) {
			String t = s.trim();
			if ("true".equalsIgnoreCase(t)) {
				return Boolean.TRUE;
			}
			if ("false".equalsIgnoreCase(t)) {
				return Boolean.FALSE;
			}
		}
		return val;
	}

	private static Object normaliserEntier(Object val) {
		if (val instanceof Integer i) {
			return i;
		}
		if (val instanceof Long l && l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
			return l.intValue();
		}
		if (val instanceof BigInteger bi) {
			try {
				return bi.intValueExact();
			} catch (ArithmeticException ignored) {
				return val;
			}
		}
		if (val instanceof BigDecimal bd) {
			try {
				return bd.intValueExact();
			} catch (ArithmeticException ignored) {
				return val;
			}
		}
		if (val instanceof Number n) {
			try {
				return new BigDecimal(n.toString()).intValueExact();
			} catch (NumberFormatException | ArithmeticException ignored) {
				return val;
			}
		}
		if (val instanceof String s) {
			String t = s.trim();
			if (t.isEmpty()) {
				return val;
			}
			try {
				return new BigDecimal(t.replace(',', '.')).intValueExact();
			} catch (NumberFormatException | ArithmeticException ignored) {
				return val;
			}
		}
		return val;
	}

	private static Object normaliserDecimal(Object val) {
		if (val instanceof BigDecimal bd) {
			return bd;
		}
		if (val instanceof Double d) {
			return Double.isFinite(d) ? BigDecimal.valueOf(d) : val;
		}
		if (val instanceof Float f) {
			return Float.isFinite(f) ? new BigDecimal(Float.toString(f)) : val;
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

	private static Object normaliserMultiListe(Object val) {
		if (val instanceof Collection<?> col) {
			Set<String> uniques = new LinkedHashSet<>();
			for (Object item : col) {
				if (item == null) {
					continue;
				}
				String s = String.valueOf(item).trim();
				if (!s.isEmpty()) {
					uniques.add(s);
				}
			}
			return List.copyOf(uniques);
		}
		if (val instanceof String s) {
			String t = s.trim();
			return t.isEmpty() ? List.of() : List.of(t);
		}
		return val;
	}
}
