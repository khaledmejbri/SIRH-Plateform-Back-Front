package com.hr.referentiel.service;

import com.hr.commun.societe.SocieteContexte;
import com.hr.referentiel.client.WorkflowMoteurClient;
import com.hr.referentiel.client.WorkflowMoteurClient.ContexteEvaluationRegle;
import com.hr.referentiel.client.WorkflowMoteurClient.EvaluerLotReglesResponse;
import com.hr.referentiel.client.WorkflowMoteurClient.ResultatContexteRegle;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.repository.UniteOrganisationRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Résout hors transaction les politiques dynamiques {@code REGLES_DOCUMENTS} auprès de {@code svc-workflow}
 * avec cache Caffeine local (TTL 30 s) invalidé par Kafka {@code rh.workflow.regles.modifiees} (D-P44).
 * Repli silencieux sur {@link PolitiqueDocuments#STANDARD} en mode {@code HERITE} ou panne réseau.
 */
@Service
public class ReglesDocumentsService {

	public static final String OBJET_TYPE = "REGLES_DOCUMENTS";

	private final WorkflowMoteurClient workflowClient;
	private final ReglesMetierCacheReferentiel cache;
	private final UniteOrganisationRepository uniteRepository;
	private final Clock clock;

	public ReglesDocumentsService(
			WorkflowMoteurClient workflowClient,
			ReglesMetierCacheReferentiel cache) {
		this(workflowClient, cache, null, Clock.systemUTC());
	}

	@Autowired
	public ReglesDocumentsService(
			WorkflowMoteurClient workflowClient,
			ReglesMetierCacheReferentiel cache,
			UniteOrganisationRepository uniteRepository,
			Clock clock) {
		this.workflowClient = workflowClient;
		this.cache = cache;
		this.uniteRepository = uniteRepository;
		this.clock = clock != null ? clock : Clock.systemUTC();
	}

	/**
	 * Matérialise la map scalaire de variables {@code REGLES_DOCUMENTS} pendant qu'une session Hibernate
	 * est ouverte ({@code open-in-view=false}, B2).
	 */
	public Map<String, Object> materialiserVariables(Collaborateur demandeur, String typeDocument) {
		return construireVariables(demandeur, typeDocument);
	}

	/**
	 * Résout la politique {@code REGLES_DOCUMENTS} à partir de variables déjà matérialisées
	 * (toujours appelé hors transaction, aucun proxy Hibernate accédé).
	 */
	public PolitiqueDocuments resoudreAvecVariables(
			UUID demandeurId, String typeDocument, Map<String, Object> vars) {
		if (workflowClient == null) {
			return PolitiqueDocuments.STANDARD;
		}
		String societeKey = societeCouranteOuJwt();
		if (cache != null && cache.estModeInactifConnu(societeKey, OBJET_TYPE)) {
			return PolitiqueDocuments.STANDARD;
		}

		Map<String, Object> variables = vars != null ? vars : Map.of();
		String empreinte = ReglesMetierCacheReferentiel.empreinte(variables);

		if (cache != null) {
			Optional<Optional<Map<String, Object>>> hit = cache.lireResultat(societeKey, OBJET_TYPE, empreinte);
			if (hit.isPresent()) {
				return PolitiqueDocuments.depuisActions(hit.get().orElse(null));
			}
		}

		String cle = PolitiqueDocuments.cle(demandeurId, typeDocument);
		Optional<EvaluerLotReglesResponse> repOpt = workflowClient.evaluerLotRegles(
				OBJET_TYPE, List.of(new ContexteEvaluationRegle(cle, variables)));
		if (repOpt.isEmpty()) {
			return PolitiqueDocuments.STANDARD;
		}
		EvaluerLotReglesResponse rep = repOpt.get();
		if (!rep.actifEffectif()) {
			if (cache != null) {
				cache.marquerModeInactif(societeKey, OBJET_TYPE, true);
			}
			return PolitiqueDocuments.STANDARD;
		}
		if (cache != null) {
			cache.marquerModeInactif(societeKey, OBJET_TYPE, false);
		}
		ResultatContexteRegle res = rep.resultats() != null ? rep.resultats().get(cle) : null;
		Map<String, Object> actions = res != null ? res.actions() : null;
		if (cache != null) {
			cache.stockerResultat(societeKey, OBJET_TYPE, empreinte, actions);
		}
		return PolitiqueDocuments.depuisActions(actions);
	}

	/**
	 * Résout en un seul appel batch HTTP (hors transaction) les politiques {@code REGLES_DOCUMENTS}
	 * pour un ensemble de demandes déjà matérialisées, en dédoublonnant les empreintes manquantes
	 * dans le cache Caffeine local (M1-bis, D-P44).
	 */
	public Map<String, PolitiqueDocuments> resoudreLotAvecVariables(
			Map<String, Map<String, Object>> variablesParCle) {
		if (workflowClient == null || variablesParCle == null || variablesParCle.isEmpty()) {
			return Map.of();
		}
		String societeKey = societeCouranteOuJwt();
		if (cache != null && cache.estModeInactifConnu(societeKey, OBJET_TYPE)) {
			return Map.of();
		}

		Map<String, PolitiqueDocuments> resultats = new LinkedHashMap<>();
		Map<String, List<String>> clesParEmpreinte = new LinkedHashMap<>();
		Map<String, String> empreinteParCleRepresentante = new LinkedHashMap<>();
		List<ContexteEvaluationRegle> manquants = new ArrayList<>();

		for (Map.Entry<String, Map<String, Object>> entry : variablesParCle.entrySet()) {
			String cle = entry.getKey();
			if (cle == null) {
				continue;
			}
			Map<String, Object> variables = entry.getValue() != null ? entry.getValue() : Map.of();
			String empreinte = ReglesMetierCacheReferentiel.empreinte(variables);

			if (cache != null) {
				Optional<Optional<Map<String, Object>>> hit = cache.lireResultat(societeKey, OBJET_TYPE, empreinte);
				if (hit.isPresent()) {
					resultats.put(cle, PolitiqueDocuments.depuisActions(hit.get().orElse(null)));
					continue;
				}
			}
			List<String> cles = clesParEmpreinte.computeIfAbsent(empreinte, k -> new ArrayList<>());
			cles.add(cle);
			if (cles.size() == 1) {
				empreinteParCleRepresentante.put(cle, empreinte);
				manquants.add(new ContexteEvaluationRegle(cle, variables));
			}
		}

		if (!manquants.isEmpty()) {
			Optional<EvaluerLotReglesResponse> repOpt = workflowClient.evaluerLotRegles(OBJET_TYPE, manquants);
			if (repOpt.isEmpty()) {
				return resultats;
			}
			EvaluerLotReglesResponse rep = repOpt.get();
			if (!rep.actifEffectif()) {
				if (cache != null) {
					cache.marquerModeInactif(societeKey, OBJET_TYPE, true);
				}
				return Map.of();
			}
			if (cache != null) {
				cache.marquerModeInactif(societeKey, OBJET_TYPE, false);
			}
			for (ContexteEvaluationRegle ctx : manquants) {
				String empreinte = empreinteParCleRepresentante.get(ctx.cle());
				ResultatContexteRegle res = rep.resultats() != null ? rep.resultats().get(ctx.cle()) : null;
				Map<String, Object> actions = res != null ? res.actions() : null;
				if (cache != null) {
					cache.stockerResultat(societeKey, OBJET_TYPE, empreinte, actions);
				}
				PolitiqueDocuments politique = PolitiqueDocuments.depuisActions(actions);
				for (String cibleCle : clesParEmpreinte.getOrDefault(empreinte, List.of())) {
					resultats.put(cibleCle, politique);
				}
			}
		}
		return resultats;
	}

	/** Surcharge de commodité (préférer {@link #materialiserVariables} en transaction puis {@link #resoudreAvecVariables} hors transaction). */
	public PolitiqueDocuments resoudre(Collaborateur demandeur, String typeDocument) {
		return resoudreAvecVariables(
				demandeur != null ? demandeur.getId() : null,
				typeDocument,
				materialiserVariables(demandeur, typeDocument));
	}

	Map<String, Object> construireVariables(Collaborateur demandeur, String typeDocument) {
		Map<String, Object> vars = new LinkedHashMap<>();
		vars.put("type_document", typeDocument);
		vars.putAll(VariablesReglesCollaborateur.variablesDemandeur(demandeur, uniteRepository, clock));
		return vars;
	}

	private static String societeCouranteOuJwt() {
		Optional<UUID> societeId = SocieteContexte.couranteOuVide();
		if (societeId.isPresent() && !SocieteContexte.AUCUNE.equals(societeId.get())) {
			return societeId.get().toString();
		}
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth instanceof JwtAuthenticationToken jwt) {
			Object claim = jwt.getToken().getClaims().get("societe_id");
			if (claim != null) {
				String s = String.valueOf(claim).trim();
				if (!s.isEmpty()) {
					return s;
				}
			}
		}
		return null;
	}
}
