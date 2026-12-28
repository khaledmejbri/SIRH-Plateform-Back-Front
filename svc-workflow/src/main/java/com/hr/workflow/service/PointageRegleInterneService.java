package com.hr.workflow.service;

import com.hr.workflow.definition.Condition;
import com.hr.workflow.definition.Condition.ConditionEt;
import com.hr.workflow.definition.Condition.ConditionFeuille;
import com.hr.workflow.definition.DefinitionWorkflow;
import com.hr.workflow.definition.NotificationsDynamiquesDefinition;
import com.hr.workflow.definition.ReglesMetierDefinition;
import com.hr.workflow.definition.ReglesMetierDefinition.RegleMetierItem;
import com.hr.workflow.domain.ModeActivation;
import com.hr.workflow.domain.StatutVersion;
import com.hr.workflow.dto.WorkflowMoteurDtos.RegleActivePointageResponse;
import com.hr.workflow.entity.WfActivation;
import com.hr.workflow.entity.WfModele;
import com.hr.workflow.entity.WfModeleVersion;
import com.hr.workflow.repository.WfActivationRepository;
import com.hr.workflow.repository.WfModeleRepository;
import com.hr.workflow.repository.WfModeleVersionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Lecture de la règle active {@code POINTAGE} pour {@code svc-presence}.
 * Rétro-compatible D-P27 ({@code notifications_dynamiques}) et D-P44 ({@code regles_metier}).
 */
@Service
public class PointageRegleInterneService {

	private static final Set<String> TYPES_AUTORISES = Set.of("ENTREE", "SORTIE");
	private static final Set<String> CANAUX_AUTORISES = Set.of("WEBSOCKET", "BOTH");

	private final WfActivationRepository activationRepository;
	private final WfModeleRepository modeleRepository;
	private final WfModeleVersionRepository versionRepository;
	private final ModeleVersionService modeleVersionService;

	public PointageRegleInterneService(
			WfActivationRepository activationRepository,
			WfModeleRepository modeleRepository,
			WfModeleVersionRepository versionRepository,
			ModeleVersionService modeleVersionService) {
		this.activationRepository = activationRepository;
		this.modeleRepository = modeleRepository;
		this.versionRepository = versionRepository;
		this.modeleVersionService = modeleVersionService;
	}

	@Transactional(readOnly = true)
	public RegleActivePointageResponse lireRegleActive() {
		ModeActivation mode = activationRepository.findByObjetType("POINTAGE")
				.map(WfActivation::getMode)
				.orElse(ModeActivation.HERITE);
		if (mode != ModeActivation.MOTEUR) {
			return RegleActivePointageResponse.inactive(mode);
		}

		Optional<WfModele> modeleOpt = modeleRepository.findActifParObjetTypeEtSousType("POINTAGE", null);
		if (modeleOpt.isEmpty()) {
			return RegleActivePointageResponse.inactive(mode);
		}
		WfModele modele = modeleOpt.get();

		Optional<WfModeleVersion> versionOpt = versionRepository.findByModeleIdAndStatut(
				modele.getId(), StatutVersion.PUBLIEE);
		if (versionOpt.isEmpty()) {
			return RegleActivePointageResponse.inactive(mode);
		}
		WfModeleVersion version = versionOpt.get();

		DefinitionWorkflow def = modeleVersionService.chargerDefinition(version.getId());
		if (def == null) {
			return RegleActivePointageResponse.inactive(mode);
		}

		// Format hérité D-P27 : comportement strictement identique
		NotificationsDynamiquesDefinition nd = def.notificationsDynamiques();
		if (nd != null) {
			return projeterLegacy(mode, modele, version, nd);
		}

		// Format unifié D-P44 : projection cohérente depuis regles_metier
		ReglesMetierDefinition rm = def.reglesMetier();
		if (rm != null) {
			return projeterDepuisReglesMetier(mode, modele, version, rm);
		}

		return RegleActivePointageResponse.inactive(mode);
	}

	private static RegleActivePointageResponse projeterLegacy(
			ModeActivation mode,
			WfModele modele,
			WfModeleVersion version,
			NotificationsDynamiquesDefinition nd) {
		boolean notifierRo = Boolean.TRUE.equals(nd.notifierRo());
		String porteeSites = nd.porteeSites() != null ? nd.porteeSites() : "TOUTE_LA_SOCIETE";
		List<UUID> siteIds = "SITES_SELECTIONNES".equals(porteeSites)
				? normaliserSiteIds(nd.siteIds())
				: List.of();
		List<String> typesPointage = normaliserTypesPointage(nd.typesPointage());
		String canal = normaliserCanal(nd.canal());

		return new RegleActivePointageResponse(
				notifierRo,
				mode,
				modele.getCode(),
				version.getNumero(),
				notifierRo,
				porteeSites,
				siteIds,
				typesPointage,
				canal
		);
	}

	private static RegleActivePointageResponse projeterDepuisReglesMetier(
			ModeActivation mode,
			WfModele modele,
			WfModeleVersion version,
			ReglesMetierDefinition rm) {
		Map<String, Object> defauts = rm.actionsParDefaut() != null ? rm.actionsParDefaut() : Map.of();
		boolean defautNotifierRo = estVrai(defauts.get("notifier_ro"));
		String canal = normaliserCanal(defauts.get("canal_notification"));
		Set<String> typesDefaut = new LinkedHashSet<>(normaliserTypesPointageObjet(defauts.get("notifier_types_pointage")));
		Set<String> types = new LinkedHashSet<>(defautNotifierRo ? typesDefaut : Set.of());

		boolean regleNotifierRo = false;
		boolean canalDefiniParRegle = false;
		boolean auMoinsUneRegleSansRestrictionSite = defautNotifierRo;
		Set<UUID> sitesRestreints = new LinkedHashSet<>();

		List<RegleMetierItem> regles = rm.regles() != null ? rm.regles() : List.of();
		for (RegleMetierItem r : regles) {
			if (r == null || Boolean.FALSE.equals(r.active()) || r.actions() == null) {
				continue;
			}
			if (estVrai(r.actions().get("notifier_ro"))) {
				regleNotifierRo = true;
				if (!canalDefiniParRegle && r.actions().get("canal_notification") != null) {
					canal = normaliserCanal(r.actions().get("canal_notification"));
					canalDefiniParRegle = true;
				}
				List<String> typesRegle = normaliserTypesPointageObjet(r.actions().get("notifier_types_pointage"));
				if (!typesRegle.isEmpty()) {
					types.addAll(typesRegle);
				}
				List<UUID> sitesCond = extraireSiteIdsCondition(r.condition());
				if (sitesCond.isEmpty()) {
					auMoinsUneRegleSansRestrictionSite = true;
				} else {
					sitesRestreints.addAll(sitesCond);
				}
			}
		}

		boolean notifierRo = defautNotifierRo || regleNotifierRo;
		if (notifierRo && types.isEmpty()) {
			types.addAll(typesDefaut);
		}
		String porteeSites = (!auMoinsUneRegleSansRestrictionSite && !sitesRestreints.isEmpty())
				? "SITES_SELECTIONNES"
				: "TOUTE_LA_SOCIETE";
		List<UUID> siteIds = "SITES_SELECTIONNES".equals(porteeSites)
				? new ArrayList<>(sitesRestreints)
				: List.of();

		return new RegleActivePointageResponse(
				notifierRo,
				mode,
				modele.getCode(),
				version.getNumero(),
				notifierRo,
				porteeSites,
				siteIds,
				new ArrayList<>(types),
				canal
		);
	}

	private static boolean estVrai(Object v) {
		if (v instanceof Boolean b) {
			return b;
		}
		return v instanceof String s && "true".equalsIgnoreCase(s.trim());
	}

	private static String normaliserCanal(Object raw) {
		if (raw instanceof String s && CANAUX_AUTORISES.contains(s.trim())) {
			return s.trim();
		}
		return "WEBSOCKET";
	}

	private static List<UUID> extraireSiteIdsCondition(Condition cond) {
		if (cond == null) {
			return List.of();
		}
		if (cond instanceof ConditionFeuille f && "site_id".equals(f.champ())) {
			if ("egal".equals(f.op()) && f.valeur() instanceof String s) {
				return normaliserSiteIds(List.of(s));
			}
			if ("dans".equals(f.op()) && f.valeur() instanceof Collection<?> col) {
				List<String> raw = new ArrayList<>();
				for (Object o : col) {
					if (o != null) {
						raw.add(String.valueOf(o));
					}
				}
				return normaliserSiteIds(raw);
			}
		}
		if (cond instanceof ConditionEt et && et.et() != null) {
			for (Condition enfant : et.et()) {
				List<UUID> ids = extraireSiteIdsCondition(enfant);
				if (!ids.isEmpty()) {
					return ids;
				}
			}
		}
		return List.of();
	}

	private static List<UUID> normaliserSiteIds(List<String> bruts) {
		if (bruts == null || bruts.isEmpty()) {
			return List.of();
		}
		Set<UUID> uniques = new LinkedHashSet<>();
		for (String raw : bruts) {
			if (raw == null || raw.isBlank()) {
				continue;
			}
			try {
				uniques.add(UUID.fromString(raw.trim()));
			} catch (IllegalArgumentException ignored) {
			}
		}
		return new ArrayList<>(uniques);
	}

	private static List<String> normaliserTypesPointageObjet(Object raw) {
		if (raw instanceof Collection<?> col) {
			List<String> list = new ArrayList<>();
			for (Object o : col) {
				if (o != null) {
					list.add(String.valueOf(o).trim());
				}
			}
			return normaliserTypesPointage(list);
		}
		return List.of();
	}

	private static List<String> normaliserTypesPointage(List<String> bruts) {
		if (bruts == null || bruts.isEmpty()) {
			return List.of();
		}
		Set<String> uniques = new LinkedHashSet<>();
		for (String t : bruts) {
			if (t != null && TYPES_AUTORISES.contains(t)) {
				uniques.add(t);
			}
		}
		return new ArrayList<>(uniques);
	}
}
