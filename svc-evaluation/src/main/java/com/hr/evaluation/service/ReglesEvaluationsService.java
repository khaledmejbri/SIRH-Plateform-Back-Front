package com.hr.evaluation.service;

import com.hr.commun.societe.SocieteContexte;
import com.hr.evaluation.client.CollaborateurEvaluationSnapshot;
import com.hr.evaluation.client.EvaluationWorkflowMoteurClient;
import com.hr.evaluation.client.EvaluationWorkflowMoteurClient.ContexteRegle;
import com.hr.evaluation.client.EvaluationWorkflowMoteurClient.EvaluerLotReglesResponse;
import com.hr.evaluation.client.EvaluationWorkflowMoteurClient.ResultatContexteRegle;
import com.hr.evaluation.client.FicheEvaluation;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Résout en lot ou à l'unité les politiques dynamiques {@code REGLES_EVALUATIONS} auprès de {@code svc-workflow}
 * avec cache Caffeine (TTL 30 s) et repli non-bloquant {@link PolitiqueEvaluations#STANDARD} (D-P45).
 * Aucune annotation {@code @Transactional}.
 */
@Service
public class ReglesEvaluationsService {

	public static final String OBJET_TYPE = EvaluationWorkflowMoteurClient.OBJET_TYPE_REGLES_EVALUATIONS;
	static final int TAILLE_LOT_MAX = 500;

	private final EvaluationWorkflowMoteurClient workflowClient;
	private final ReglesMetierCacheEvaluation cache;

	public ReglesEvaluationsService(
			EvaluationWorkflowMoteurClient workflowClient,
			ReglesMetierCacheEvaluation cache) {
		this.workflowClient = workflowClient;
		this.cache = cache;
	}

	/**
	 * Résout en 1 seul appel batch (par tranches de {@value #TAILLE_LOT_MAX} au-delà) les politiques applicables
	 * à une population de collaborateurs lors de l'activation d'une campagne.
	 * Déduplique les profils identiques et s'appuie sur le cache local.
	 */
	public Map<UUID, PolitiqueEvaluations> resoudreLot(
			String typeCampagne,
			Collection<CollaborateurEvaluationSnapshot> collaborateurs) {
		if (collaborateurs == null || collaborateurs.isEmpty()) {
			return Map.of();
		}
		Map<UUID, PolitiqueEvaluations> resultat = new LinkedHashMap<>();
		for (CollaborateurEvaluationSnapshot collab : collaborateurs) {
			if (collab != null && collab.identifiant() != null) {
				resultat.put(collab.identifiant(), PolitiqueEvaluations.STANDARD);
			}
		}
		if (workflowClient == null) {
			return resultat;
		}
		String societeKey = societeCouranteOuJwt();
		if (cache != null && cache.estModeInactifConnu(societeKey, OBJET_TYPE)) {
			return resultat;
		}

		// Regroupe les collaborateurs par empreinte de variables pour éviter les évaluations redondantes.
		Map<String, List<UUID>> idsParEmpreinte = new LinkedHashMap<>();
		Map<String, ContexteRegle> contexteParEmpreinte = new LinkedHashMap<>();

		for (CollaborateurEvaluationSnapshot collab : collaborateurs) {
			if (collab == null || collab.identifiant() == null) {
				continue;
			}
			Map<String, Object> vars = construireVariables(typeCampagne, collab);
			String emp = ReglesMetierCacheEvaluation.empreinte(vars);
			if (cache != null) {
				Optional<Optional<Map<String, Object>>> hit = cache.lireResultat(societeKey, OBJET_TYPE, emp);
				if (hit.isPresent()) {
					resultat.put(collab.identifiant(), PolitiqueEvaluations.depuisActions(hit.get().orElse(null)));
					continue;
				}
			}
			idsParEmpreinte.computeIfAbsent(emp, k -> new ArrayList<>()).add(collab.identifiant());
			contexteParEmpreinte.putIfAbsent(emp, new ContexteRegle(collab.identifiant().toString(), vars));
		}

		if (contexteParEmpreinte.isEmpty()) {
			return resultat;
		}

		Map<String, String> empreinteParCle = new HashMap<>();
		List<ContexteRegle> misses = new ArrayList<>(contexteParEmpreinte.size());
		for (Map.Entry<String, ContexteRegle> entry : contexteParEmpreinte.entrySet()) {
			empreinteParCle.put(entry.getValue().cle(), entry.getKey());
			misses.add(entry.getValue());
		}

		for (int i = 0; i < misses.size(); i += TAILLE_LOT_MAX) {
			List<ContexteRegle> lot = misses.subList(i, Math.min(i + TAILLE_LOT_MAX, misses.size()));
			Optional<EvaluerLotReglesResponse> repOpt = workflowClient.evaluerLotReglesEvaluations(lot);
			if (repOpt.isEmpty()) {
				// Panne svc-workflow : repli non-bloquant STANDARD (ne pas empoisonner le cache).
				return resultat;
			}
			EvaluerLotReglesResponse rep = repOpt.get();
			if (!rep.actifEffectif()) {
				if (cache != null) {
					cache.marquerModeInactif(societeKey, OBJET_TYPE, true);
				}
				return toutStandard(collaborateurs);
			}
			if (cache != null) {
				cache.marquerModeInactif(societeKey, OBJET_TYPE, false);
			}
			if (rep.resultats() != null) {
				for (ContexteRegle ctx : lot) {
					ResultatContexteRegle res = rep.resultats().get(ctx.cle());
					Map<String, Object> actions = res != null ? res.actions() : null;
					String emp = empreinteParCle.get(ctx.cle());
					if (cache != null && emp != null) {
						cache.stockerResultat(societeKey, OBJET_TYPE, emp, actions);
					}
					PolitiqueEvaluations pol = PolitiqueEvaluations.depuisActions(actions);
					List<UUID> ids = idsParEmpreinte.getOrDefault(emp, List.of());
					for (UUID id : ids) {
						resultat.put(id, pol);
					}
				}
			}
		}
		return resultat;
	}

	/**
	 * Résout la politique applicable à une évaluation / fiche collaborateur (cache local puis appel unitaire).
	 * Retourne {@link PolitiqueEvaluations#STANDARD} si le moteur est inactif ou injoignable.
	 */
	public PolitiqueEvaluations resoudrePourEvaluation(String typeCampagne, FicheEvaluation fiche) {
		if (workflowClient == null) {
			return PolitiqueEvaluations.STANDARD;
		}
		String societeKey = societeCouranteOuJwt();
		if (cache != null && cache.estModeInactifConnu(societeKey, OBJET_TYPE)) {
			return PolitiqueEvaluations.STANDARD;
		}
		Map<String, Object> vars = construireVariablesPourFiche(typeCampagne, fiche);
		String emp = ReglesMetierCacheEvaluation.empreinte(vars);
		if (cache != null) {
			Optional<Optional<Map<String, Object>>> hit = cache.lireResultat(societeKey, OBJET_TYPE, emp);
			if (hit.isPresent()) {
				return PolitiqueEvaluations.depuisActions(hit.get().orElse(null));
			}
		}
		String cle = (fiche != null && fiche.identifiant() != null)
				? fiche.identifiant().toString()
				: "_EVAL_" + (typeCampagne != null ? typeCampagne : "INCONNU");
		Optional<EvaluerLotReglesResponse> repOpt = workflowClient.evaluerLotReglesEvaluations(
				List.of(new ContexteRegle(cle, vars)));
		if (repOpt.isEmpty()) {
			return PolitiqueEvaluations.STANDARD;
		}
		EvaluerLotReglesResponse rep = repOpt.get();
		if (!rep.actifEffectif()) {
			if (cache != null) {
				cache.marquerModeInactif(societeKey, OBJET_TYPE, true);
			}
			return PolitiqueEvaluations.STANDARD;
		}
		if (cache != null) {
			cache.marquerModeInactif(societeKey, OBJET_TYPE, false);
		}
		ResultatContexteRegle res = rep.resultats() != null ? rep.resultats().get(cle) : null;
		Map<String, Object> actions = res != null ? res.actions() : null;
		if (cache != null) {
			cache.stockerResultat(societeKey, OBJET_TYPE, emp, actions);
		}
		return PolitiqueEvaluations.depuisActions(actions);
	}

	static Map<String, Object> construireVariables(String typeCampagne, CollaborateurEvaluationSnapshot collab) {
		Map<String, Object> vars = new LinkedHashMap<>();
		vars.put("type_campagne", typeCampagne);
		vars.put("famille_metier", collab != null ? collab.familleMetierCode() : null);
		vars.put("niveau_seniorite", collab != null ? collab.niveauSeniorite() : null);
		vars.put("direction", collab != null ? collab.direction() : null);
		vars.put("departement", collab != null ? collab.departement() : null);
		vars.put("service", collab != null ? collab.service() : null);
		vars.put("demandeur_profil_acces", collab != null ? collab.profilAcces() : null);
		vars.put("demandeur_type_noeud", collab != null ? collab.typeNoeud() : null);
		vars.put("demandeur_anciennete_mois", collab != null ? collab.ancienneteMois() : null);
		vars.put("demandeur_est_manager", collab != null ? collab.estManager() : null);
		return vars;
	}

	static Map<String, Object> construireVariablesPourFiche(String typeCampagne, FicheEvaluation fiche) {
		Map<String, Object> vars = new LinkedHashMap<>();
		vars.put("type_campagne", typeCampagne);
		vars.put("famille_metier", fiche != null ? fiche.familleMetier() : null);
		vars.put("niveau_seniorite", fiche != null ? fiche.niveauSeniorite() : null);
		vars.put("direction", fiche != null ? fiche.direction() : null);
		vars.put("departement", fiche != null ? fiche.departement() : null);
		vars.put("service", fiche != null ? fiche.service() : null);
		vars.put("demandeur_profil_acces", fiche != null ? fiche.profilAcces() : null);
		vars.put("demandeur_type_noeud", fiche != null ? fiche.typeNoeud() : null);
		vars.put("demandeur_anciennete_mois", fiche != null ? fiche.ancienneteMois() : null);
		vars.put("demandeur_est_manager", fiche != null ? fiche.estManager() : null);
		return vars;
	}

	private static Map<UUID, PolitiqueEvaluations> toutStandard(
			Collection<CollaborateurEvaluationSnapshot> collaborateurs) {
		Map<UUID, PolitiqueEvaluations> res = new LinkedHashMap<>();
		for (CollaborateurEvaluationSnapshot collab : collaborateurs) {
			if (collab != null && collab.identifiant() != null) {
				res.put(collab.identifiant(), PolitiqueEvaluations.STANDARD);
			}
		}
		return res;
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
				if (!s.isEmpty() && !SocieteContexte.AUCUNE.toString().equalsIgnoreCase(s)) {
					return s;
				}
			}
		}
		return null;
	}
}
