package com.hr.workflow.service;

import com.hr.workflow.catalogue.CatalogueReglesMetier;
import com.hr.workflow.catalogue.CatalogueTypesObjet;
import com.hr.workflow.catalogue.CatalogueTypesObjet.ActionRegleMetierCatalogue;
import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeObjetCatalogue;
import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeVariable;
import com.hr.workflow.catalogue.CatalogueTypesObjet.VariableCatalogue;
import com.hr.workflow.client.WorkflowReferentielClient;
import com.hr.workflow.client.WorkflowReferentielClient.CollaborateurSimulation;
import com.hr.workflow.definition.DefinitionCodec;
import com.hr.workflow.definition.DefinitionValidateur;
import com.hr.workflow.definition.DefinitionWorkflow;
import com.hr.workflow.definition.ErreurDefinition;
import com.hr.workflow.definition.EvaluateurReglesMetier;
import com.hr.workflow.definition.EvaluateurReglesMetier.ResultatEvaluationRegles;
import com.hr.workflow.definition.PointageDefinitionAdaptateur;
import com.hr.workflow.definition.ReglesMetierDefinition;
import com.hr.workflow.dto.AdminWorkflowDtos.RepartitionRegleDto;
import com.hr.workflow.dto.AdminWorkflowDtos.SimulationEffectifResponse;
import com.hr.workflow.dto.AdminWorkflowDtos.SimulerEffectifRequest;
import com.hr.workflow.entity.WfModeleVersion;
import com.hr.workflow.repository.WfModeleVersionRepository;
import com.hr.workflow.web.WorkflowMetierException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Simulation Dry-Run à l'échelle société (Lot R3).
 * <p>
 * Volontairement <strong>sans</strong> {@code @Transactional} : la version est chargée dans une transaction
 * en lecture seule via {@link TransactionTemplate}, puis l'appel HTTP vers le référentiel RH s'exécute
 * strictement hors transaction.
 */
@Service
public class SimulationEffectifService {

	public static final int LIMITE_DEFAUT = 200;
	public static final int LIMITE_MIN = 1;
	public static final int LIMITE_MAX = 500;
	public static final int MAX_EXEMPLES_NOMS = 5;
	public static final String CLE_DEFAUT = "DEFAUT";
	public static final String LIBELLE_DEFAUT = "Règle par défaut (SINON)";

	private final WfModeleVersionRepository versionRepository;
	private final CatalogueTypesObjet catalogue;
	private final DefinitionCodec codec;
	private final DefinitionValidateur validateur;
	private final WorkflowReferentielClient referentielClient;
	private final TransactionTemplate readOnlyTx;
	private final EvaluateurReglesMetier evaluateur = new EvaluateurReglesMetier();

	public SimulationEffectifService(
			WfModeleVersionRepository versionRepository,
			CatalogueTypesObjet catalogue,
			DefinitionCodec codec,
			DefinitionValidateur validateur,
			WorkflowReferentielClient referentielClient,
			PlatformTransactionManager transactionManager) {
		this.versionRepository = versionRepository;
		this.catalogue = catalogue;
		this.codec = codec;
		this.validateur = validateur;
		this.referentielClient = referentielClient;
		this.readOnlyTx = new TransactionTemplate(transactionManager);
		this.readOnlyTx.setReadOnly(true);
	}

	public SimulationEffectifResponse simulerEffectif(UUID versionId, SimulerEffectifRequest req) {
		record Preparation(String objetType, ReglesMetierDefinition reglesMetier) {
		}

		Preparation prep = readOnlyTx.execute(status -> {
			WfModeleVersion version = versionRepository.findByIdAvecModele(versionId)
					.orElseThrow(() -> WorkflowMetierException.notFound("VERSION_INTROUVABLE", "Version introuvable."));
			String objetType = version.getModele().getObjetType();
			exigerTypeReglesMetier(objetType);

			DefinitionWorkflow def = (req != null && req.definition() != null && !req.definition().isNull())
					? codec.deserialiser(req.definition().toString())
					: codec.deserialiser(version.getDefinition());

			List<ErreurDefinition> erreurs = validateur.valider(def, objetType);
			if (!validateur.estValide(erreurs)) {
				throw WorkflowMetierException.definitionInvalide(erreurs);
			}

			ReglesMetierDefinition reglesMetier = PointageDefinitionAdaptateur.versReglesMetier(def);
			return new Preparation(objetType, reglesMetier);
		});

		int limiteAppliquee = bornerLimite(req != null ? req.limite() : null);

		// Appel HTTP strictement hors transaction
		List<CollaborateurSimulation> population = referentielClient.populationSimulation(limiteAppliquee);
		if (population == null) {
			population = List.of();
		}

		Map<String, Object> contexteBase = req != null && req.variablesContexte() != null
				? req.variablesContexte()
				: Map.of();
		Map<String, TypeVariable> typesVars = typesVariablesPour(prep.objetType());
		Map<String, ActionRegleMetierCatalogue> specsActions =
				CatalogueReglesMetier.actionsParCodePour(prep.objetType());
		String modeEval = prep.reglesMetier() != null
				&& EvaluateurReglesMetier.MODE_CUMULATIVE.equals(prep.reglesMetier().modeEvaluation())
				? EvaluateurReglesMetier.MODE_CUMULATIVE
				: EvaluateurReglesMetier.MODE_PREMIERE_CORRESPONDANCE;

		Map<String, AccumulateurGroupe> groupes = new LinkedHashMap<>();
		for (CollaborateurSimulation collab : population) {
			Map<String, Object> vars = construireVariables(contexteBase, collab);
			ResultatEvaluationRegles res = evaluateur.evaluer(
					prep.reglesMetier(), vars, typesVars, specsActions);

			String cleRegle;
			String libelleRegle;
			if (res.utiliseDefaut() || res.reglesAppliquees().isEmpty()) {
				cleRegle = CLE_DEFAUT;
				libelleRegle = LIBELLE_DEFAUT;
			} else if (EvaluateurReglesMetier.MODE_CUMULATIVE.equals(res.modeEvaluation())
					&& res.reglesAppliquees().size() > 1) {
				cleRegle = String.join("+", res.reglesAppliquees());
				libelleRegle = String.join(" + ", res.reglesLibelles());
			} else {
				cleRegle = res.reglesAppliquees().getFirst();
				libelleRegle = res.reglesLibelles().isEmpty() ? cleRegle : res.reglesLibelles().getFirst();
			}

			AccumulateurGroupe acc = groupes.computeIfAbsent(cleRegle,
					k -> new AccumulateurGroupe(k, libelleRegle, res.utiliseDefaut(), res.actionsFinales()));
			acc.nbCollaborateurs++;
			String nom = collab.nomComplet();
			if (nom != null && !nom.isBlank() && acc.exemplesNoms.size() < MAX_EXEMPLES_NOMS) {
				acc.exemplesNoms.add(nom.trim());
			}
		}

		int total = population.size();
		List<RepartitionRegleDto> repartition = groupes.values().stream()
				.map(acc -> new RepartitionRegleDto(
						acc.cleRegle,
						acc.libelleRegle,
						acc.utiliseDefaut,
						acc.nbCollaborateurs,
						calculerPourcentage(acc.nbCollaborateurs, total),
						List.copyOf(acc.exemplesNoms),
						acc.actionsFinales
				))
				.sorted(Comparator.comparingInt(RepartitionRegleDto::nbCollaborateurs).reversed()
						.thenComparing(RepartitionRegleDto::cleRegle))
				.toList();

		return new SimulationEffectifResponse(
				prep.objetType(),
				modeEval,
				total,
				limiteAppliquee,
				repartition
		);
	}

	private static int bornerLimite(Integer limite) {
		if (limite == null) {
			return LIMITE_DEFAUT;
		}
		if (limite < LIMITE_MIN) {
			return LIMITE_MIN;
		}
		return Math.min(limite, LIMITE_MAX);
	}

	private static Map<String, Object> construireVariables(
			Map<String, Object> contexteBase,
			CollaborateurSimulation collab) {
		Map<String, Object> vars = new LinkedHashMap<>(contexteBase);
		poserSiNonNull(vars, "direction", collab.direction());
		poserSiNonNull(vars, "departement", collab.departement());
		poserSiNonNull(vars, "service", collab.service());
		poserSiNonNull(vars, "qualification", collab.qualification());
		poserSiNonNull(vars, "affectation", collab.affectation());
		poserSiNonNull(vars, "famille_metier", collab.familleMetier());
		poserSiNonNull(vars, "niveau_seniorite", collab.niveauSeniorite());
		poserSiNonNull(vars, "demandeur_profil_acces", collab.demandeurProfilAcces());
		poserSiNonNull(vars, "demandeur_type_noeud", collab.demandeurTypeNoeud());
		poserSiNonNull(vars, "demandeur_anciennete_mois", collab.demandeurAncienneteMois());
		poserSiNonNull(vars, "demandeur_est_manager", collab.demandeurEstManager());
		return vars;
	}

	private static void poserSiNonNull(Map<String, Object> vars, String cle, Object valeur) {
		if (valeur != null) {
			vars.put(cle, valeur);
		}
	}

	private static BigDecimal calculerPourcentage(int nb, int total) {
		if (total <= 0) {
			return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
		}
		return BigDecimal.valueOf(nb)
				.multiply(BigDecimal.valueOf(100))
				.divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP);
	}

	private TypeObjetCatalogue exigerTypeReglesMetier(String objetType) {
		TypeObjetCatalogue type = catalogue.findByObjetType(objetType)
				.orElseThrow(() -> WorkflowMetierException.badRequest("TYPE_OBJET_INCONNU",
						"Type d'objet inconnu : " + objetType));
		if (!type.estReglesMetier()) {
			throw WorkflowMetierException.badRequest("TYPE_OBJET_NON_REGLES_METIER",
					"Le type " + objetType + " ne supporte pas les règles métier dynamiques.");
		}
		return type;
	}

	private Map<String, TypeVariable> typesVariablesPour(String objetType) {
		Map<String, TypeVariable> typesVars = new HashMap<>();
		for (VariableCatalogue vc : catalogue.variablesPour(objetType).values()) {
			typesVars.put(vc.nom(), vc.type());
		}
		return typesVars;
	}

	private static final class AccumulateurGroupe {
		final String cleRegle;
		final String libelleRegle;
		final boolean utiliseDefaut;
		final Map<String, Object> actionsFinales;
		int nbCollaborateurs = 0;
		final List<String> exemplesNoms = new ArrayList<>(MAX_EXEMPLES_NOMS);

		AccumulateurGroupe(String cleRegle, String libelleRegle, boolean utiliseDefaut, Map<String, Object> actionsFinales) {
			this.cleRegle = cleRegle;
			this.libelleRegle = libelleRegle;
			this.utiliseDefaut = utiliseDefaut;
			this.actionsFinales = actionsFinales;
		}
	}
}
