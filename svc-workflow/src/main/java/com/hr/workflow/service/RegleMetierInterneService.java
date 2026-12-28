package com.hr.workflow.service;

import com.hr.commun.societe.SocieteContexte;
import com.hr.workflow.catalogue.CatalogueReglesMetier;
import com.hr.workflow.catalogue.CatalogueTypesObjet;
import com.hr.workflow.catalogue.CatalogueTypesObjet.ActionRegleMetierCatalogue;
import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeObjetCatalogue;
import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeVariable;
import com.hr.workflow.catalogue.CatalogueTypesObjet.VariableCatalogue;
import com.hr.workflow.config.CacheConfig;
import com.hr.workflow.definition.DefinitionCodec;
import com.hr.workflow.definition.DefinitionValidateur;
import com.hr.workflow.definition.DefinitionWorkflow;
import com.hr.workflow.definition.ErreurDefinition;
import com.hr.workflow.definition.EvaluateurReglesMetier;
import com.hr.workflow.definition.EvaluateurReglesMetier.ResultatEvaluationRegles;
import com.hr.workflow.definition.PointageDefinitionAdaptateur;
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
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Évaluation par lot (avec cache PDP Caffeine {@value CacheConfig#CACHE_REGLES_PUBLIEES} invalidé
 * à chaque publication/activation) et simulation des règles métier dynamiques (décisions D-P43 / D-P44).
 */
@Service
public class RegleMetierInterneService {

	public static final int MAX_CONTEXTES_PAR_LOT = 1000;

	public record SnapshotReglesPubliees(
			boolean actifEffectif,
			ModeActivation mode,
			String modeleCode,
			Integer versionNumero,
			String modeEvaluation,
			ReglesMetierDefinition reglesMetier
	) {
		static SnapshotReglesPubliees inactive(ModeActivation mode) {
			return new SnapshotReglesPubliees(false, mode, null, null, null, null);
		}
	}

	private final WfActivationRepository activationRepository;
	private final WfModeleRepository modeleRepository;
	private final WfModeleVersionRepository versionRepository;
	private final ModeleVersionService modeleVersionService;
	private final CatalogueTypesObjet catalogue;
	private final DefinitionCodec codec;
	private final DefinitionValidateur validateur;
	private final CacheManager cacheManager;
	private final EvaluateurReglesMetier evaluateur = new EvaluateurReglesMetier();

	public RegleMetierInterneService(
			WfActivationRepository activationRepository,
			WfModeleRepository modeleRepository,
			WfModeleVersionRepository versionRepository,
			ModeleVersionService modeleVersionService,
			CatalogueTypesObjet catalogue,
			DefinitionCodec codec,
			DefinitionValidateur validateur,
			CacheManager cacheManager) {
		this.activationRepository = activationRepository;
		this.modeleRepository = modeleRepository;
		this.versionRepository = versionRepository;
		this.modeleVersionService = modeleVersionService;
		this.catalogue = catalogue;
		this.codec = codec;
		this.validateur = validateur;
		this.cacheManager = cacheManager;
	}

	@Transactional(readOnly = true)
	public EvaluerLotReglesResponse evaluerLot(String objetType, EvaluerLotReglesRequest req) {
		TypeObjetCatalogue typeCatalogue = exigerTypeReglesMetier(objetType);
		List<ContexteEvaluationDto> contextes = req != null && req.contextes() != null ? req.contextes() : List.of();
		if (contextes.size() > MAX_CONTEXTES_PAR_LOT) {
			throw WorkflowMetierException.badRequest("LOT_TROP_GRAND",
					"Le nombre maximum de contextes par lot est de " + MAX_CONTEXTES_PAR_LOT + ".");
		}

		SnapshotReglesPubliees snapshot = chargerSnapshotAvecCache(typeCatalogue.objetType());
		if (!snapshot.actifEffectif() || snapshot.reglesMetier() == null) {
			return EvaluerLotReglesResponse.inactive(snapshot.mode());
		}

		Map<String, TypeVariable> typesVars = typesVariablesPour(typeCatalogue.objetType());
		Map<String, ActionRegleMetierCatalogue> specsActions =
				CatalogueReglesMetier.actionsParCodePour(typeCatalogue.objetType());

		Map<String, ResultatContexteRegleDto> resultats = new LinkedHashMap<>(contextes.size());
		for (ContexteEvaluationDto ctx : contextes) {
			ResultatEvaluationRegles res = evaluateur.evaluer(
					snapshot.reglesMetier(), ctx.variables(), typesVars, specsActions);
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
				snapshot.mode(),
				snapshot.modeleCode(),
				snapshot.versionNumero(),
				snapshot.modeEvaluation(),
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

		ReglesMetierDefinition reglesMetier = PointageDefinitionAdaptateur.versReglesMetier(def);
		Map<String, Object> variables = req != null && req.variables() != null ? req.variables() : Map.of();
		Map<String, TypeVariable> typesVars = typesVariablesPour(objetType);
		Map<String, ActionRegleMetierCatalogue> specsActions =
				CatalogueReglesMetier.actionsParCodePour(objetType);
		ResultatEvaluationRegles res = evaluateur.evaluer(reglesMetier, variables, typesVars, specsActions);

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

	private SnapshotReglesPubliees chargerSnapshotAvecCache(String objetType) {
		String societeId = SocieteContexte.couranteOuVide()
				.filter(id -> !SocieteContexte.AUCUNE.equals(id))
				.map(UUID::toString)
				.orElse(null);
		String cle = RegleMetierPublicationNotifier.cleCache(societeId, objetType);
		Cache cache = cacheManager != null ? cacheManager.getCache(CacheConfig.CACHE_REGLES_PUBLIEES) : null;
		if (cache != null) {
			SnapshotReglesPubliees cached = cache.get(cle, SnapshotReglesPubliees.class);
			if (cached != null) {
				return cached;
			}
		}

		SnapshotReglesPubliees snapshot = chargerSnapshotDepuisBase(objetType);
		if (cache != null) {
			cache.put(cle, snapshot);
		}
		return snapshot;
	}

	private SnapshotReglesPubliees chargerSnapshotDepuisBase(String objetType) {
		ModeActivation mode = activationRepository.findByObjetType(objetType)
				.map(WfActivation::getMode)
				.orElse(ModeActivation.HERITE);
		if (mode != ModeActivation.MOTEUR) {
			return SnapshotReglesPubliees.inactive(mode);
		}

		Optional<WfModele> modeleOpt = modeleRepository.findActifParObjetTypeEtSousType(objetType, null);
		if (modeleOpt.isEmpty()) {
			return SnapshotReglesPubliees.inactive(mode);
		}
		WfModele modele = modeleOpt.get();

		Optional<WfModeleVersion> versionOpt = versionRepository.findByModeleIdAndStatut(
				modele.getId(), StatutVersion.PUBLIEE);
		if (versionOpt.isEmpty()) {
			return SnapshotReglesPubliees.inactive(mode);
		}
		WfModeleVersion version = versionOpt.get();

		DefinitionWorkflow def = modeleVersionService.chargerDefinition(version.getId());
		ReglesMetierDefinition reglesMetier = PointageDefinitionAdaptateur.versReglesMetier(def);
		if (reglesMetier == null) {
			return SnapshotReglesPubliees.inactive(mode);
		}

		String modeEval = EvaluateurReglesMetier.MODE_CUMULATIVE.equals(reglesMetier.modeEvaluation())
				? EvaluateurReglesMetier.MODE_CUMULATIVE
				: EvaluateurReglesMetier.MODE_PREMIERE_CORRESPONDANCE;

		return new SnapshotReglesPubliees(
				true,
				mode,
				modele.getCode(),
				version.getNumero(),
				modeEval,
				reglesMetier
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
