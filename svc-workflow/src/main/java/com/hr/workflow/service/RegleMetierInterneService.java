package com.hr.workflow.service;

import com.hr.workflow.catalogue.CatalogueTypesObjet;
import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeObjetCatalogue;
import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeVariable;
import com.hr.workflow.catalogue.CatalogueTypesObjet.VariableCatalogue;
import com.hr.workflow.definition.DefinitionCodec;
import com.hr.workflow.definition.DefinitionValidateur;
import com.hr.workflow.definition.DefinitionWorkflow;
import com.hr.workflow.definition.ErreurDefinition;
import com.hr.workflow.definition.EvaluateurReglesMetier;
import com.hr.workflow.definition.EvaluateurReglesMetier.ResultatEvaluationRegles;
import com.hr.workflow.definition.ReglesMetierDefinition;
import com.hr.workflow.domain.ModeActivation;
import com.hr.workflow.domain.StatutVersion;
import com.hr.workflow.dto.AdminWorkflowDtos.RegleEvalueeDto;
import com.hr.workflow.dto.AdminWorkflowDtos.SimulationReglesResponse;
import com.hr.workflow.dto.AdminWorkflowDtos.SimulerReglesRequest;
import com.hr.workflow.dto.WorkflowMoteurDtos.ContexteEvaluationDto;
import com.hr.workflow.dto.WorkflowMoteurDtos.EvaluerLotReglesRequest;
import com.hr.workflow.dto.WorkflowMoteurDtos.EvaluerLotReglesResponse;
import com.hr.workflow.dto.WorkflowMoteurDtos.ResultatContexteRegleDto;
import com.hr.workflow.entity.WfActivation;
import com.hr.workflow.entity.WfModele;
import com.hr.workflow.entity.WfModeleVersion;
import com.hr.workflow.repository.WfActivationRepository;
import com.hr.workflow.repository.WfModeleRepository;
import com.hr.workflow.repository.WfModeleVersionRepository;
import com.hr.workflow.web.WorkflowMetierException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Évaluation par lot (lecture directe sans cache TTL obsolète sur l'activation)
 * et simulation des règles métier dynamiques (décision D-P43).
 */
@Service
public class RegleMetierInterneService {

	public static final int MAX_CONTEXTES_PAR_LOT = 1000;

	private final WfActivationRepository activationRepository;
	private final WfModeleRepository modeleRepository;
	private final WfModeleVersionRepository versionRepository;
	private final ModeleVersionService modeleVersionService;
	private final CatalogueTypesObjet catalogue;
	private final DefinitionCodec codec;
	private final DefinitionValidateur validateur;
	private final EvaluateurReglesMetier evaluateur = new EvaluateurReglesMetier();

	public RegleMetierInterneService(
			WfActivationRepository activationRepository,
			WfModeleRepository modeleRepository,
			WfModeleVersionRepository versionRepository,
			ModeleVersionService modeleVersionService,
			CatalogueTypesObjet catalogue,
			DefinitionCodec codec,
			DefinitionValidateur validateur) {
		this.activationRepository = activationRepository;
		this.modeleRepository = modeleRepository;
		this.versionRepository = versionRepository;
		this.modeleVersionService = modeleVersionService;
		this.catalogue = catalogue;
		this.codec = codec;
		this.validateur = validateur;
	}

	@Transactional(readOnly = true)
	public EvaluerLotReglesResponse evaluerLot(String objetType, EvaluerLotReglesRequest req) {
		TypeObjetCatalogue typeCatalogue = exigerTypeReglesMetier(objetType);
		List<ContexteEvaluationDto> contextes = req != null && req.contextes() != null ? req.contextes() : List.of();
		if (contextes.size() > MAX_CONTEXTES_PAR_LOT) {
			throw WorkflowMetierException.badRequest("LOT_TROP_GRAND",
					"Le nombre maximum de contextes par lot est de " + MAX_CONTEXTES_PAR_LOT + ".");
		}

		ModeActivation mode = activationRepository.findByObjetType(typeCatalogue.objetType())
				.map(WfActivation::getMode)
				.orElse(ModeActivation.HERITE);
		if (mode != ModeActivation.MOTEUR) {
			return EvaluerLotReglesResponse.inactive(mode);
		}

		Optional<WfModele> modeleOpt = modeleRepository.findActifParObjetTypeEtSousType(typeCatalogue.objetType(), null);
		if (modeleOpt.isEmpty()) {
			return EvaluerLotReglesResponse.inactive(mode);
		}
		WfModele modele = modeleOpt.get();

		Optional<WfModeleVersion> versionOpt = versionRepository.findByModeleIdAndStatut(
				modele.getId(), StatutVersion.PUBLIEE);
		if (versionOpt.isEmpty()) {
			return EvaluerLotReglesResponse.inactive(mode);
		}
		WfModeleVersion version = versionOpt.get();

		DefinitionWorkflow def = modeleVersionService.chargerDefinition(version.getId());
		ReglesMetierDefinition reglesMetier = def != null ? def.reglesMetier() : null;
		if (reglesMetier == null) {
			return EvaluerLotReglesResponse.inactive(mode);
		}

		Map<String, TypeVariable> typesVars = typesVariablesPour(typeCatalogue.objetType());
		String modeEval = EvaluateurReglesMetier.MODE_CUMULATIVE.equals(reglesMetier.modeEvaluation())
				? EvaluateurReglesMetier.MODE_CUMULATIVE
				: EvaluateurReglesMetier.MODE_PREMIERE_CORRESPONDANCE;

		Map<String, ResultatContexteRegleDto> resultats = new LinkedHashMap<>(contextes.size());
		for (ContexteEvaluationDto ctx : contextes) {
			ResultatEvaluationRegles res = evaluateur.evaluer(reglesMetier, ctx.variables(), typesVars);
			resultats.put(ctx.cle(), new ResultatContexteRegleDto(
					ctx.cle(),
					res.actionsFinales(),
					res.reglesAppliquees(),
					res.reglesLibelles(),
					res.utiliseDefaut()
			));
		}

		return new EvaluerLotReglesResponse(
				true,
				mode,
				modele.getCode(),
				version.getNumero(),
				modeEval,
				resultats
		);
	}

	@Transactional(readOnly = true)
	public SimulationReglesResponse simuler(UUID versionId, SimulerReglesRequest req) {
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

		Map<String, Object> variables = req != null && req.variables() != null ? req.variables() : Map.of();
		Map<String, TypeVariable> typesVars = typesVariablesPour(objetType);
		ResultatEvaluationRegles res = evaluateur.evaluer(def.reglesMetier(), variables, typesVars);

		List<RegleEvalueeDto> reglesDto = res.reglesEvaluees().stream()
				.map(r -> new RegleEvalueeDto(
						r.code(), r.libelle(), r.active(), r.correspond(), r.appliquee(), r.actions()))
				.toList();

		return new SimulationReglesResponse(
				res.modeEvaluation(),
				reglesDto,
				res.reglesAppliquees(),
				res.reglesLibelles(),
				res.utiliseDefaut(),
				res.actionsFinales()
		);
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
}
