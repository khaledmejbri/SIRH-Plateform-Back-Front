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

import java.math.BigDecimal;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Résout hors transaction les politiques dynamiques {@code REGLES_FORMATIONS} auprès de {@code svc-workflow}
 * avec cache Caffeine local (TTL 30 s) invalidé par Kafka {@code rh.workflow.regles.modifiees} (D-P45).
 * Repli silencieux sur {@link PolitiqueFormations#STANDARD} en mode {@code HERITE} ou panne réseau.
 */
@Service
public class ReglesFormationsService {

	public static final String OBJET_TYPE = "REGLES_FORMATIONS";

	private final WorkflowMoteurClient workflowClient;
	private final ReglesMetierCacheReferentiel cache;
	private final UniteOrganisationRepository uniteRepository;
	private final Clock clock;

	public ReglesFormationsService(
			WorkflowMoteurClient workflowClient,
			ReglesMetierCacheReferentiel cache) {
		this(workflowClient, cache, null, Clock.systemUTC());
	}

	@Autowired
	public ReglesFormationsService(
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
	 * Matérialise les 12 variables scalaires {@code REGLES_FORMATIONS} pendant qu'une session Hibernate
	 * est ouverte ({@code open-in-view=false}).
	 */
	public Map<String, Object> materialiserVariables(
			Collaborateur demandeur,
			String origine,
			BigDecimal coutEstime,
			Integer dureeJours,
			int nbFormationsAnnee,
			BigDecimal budgetCumuleAnnee) {
		Map<String, Object> vars = new LinkedHashMap<>();
		vars.put("origine", origine);
		vars.put("cout_estime", coutEstime);
		vars.put("duree_jours", dureeJours);
		vars.put("nb_formations_annee", nbFormationsAnnee);
		vars.put("budget_cumule_annee", budgetCumuleAnnee != null ? budgetCumuleAnnee : BigDecimal.ZERO);
		vars.putAll(VariablesReglesCollaborateur.variablesDemandeur(demandeur, uniteRepository, clock));
		return vars;
	}

	/**
	 * Résout la politique {@code REGLES_FORMATIONS} à partir de variables déjà matérialisées
	 * (toujours appelé hors transaction, aucun proxy Hibernate accédé).
	 */
	public PolitiqueFormations resoudreAvecVariables(UUID demandeurId, Map<String, Object> variables) {
		if (workflowClient == null) {
			return PolitiqueFormations.STANDARD;
		}
		String societeKey = societeCouranteOuJwt();
		if (cache != null && cache.estModeInactifConnu(societeKey, OBJET_TYPE)) {
			return PolitiqueFormations.STANDARD;
		}

		Map<String, Object> vars = variables != null ? variables : Map.of();
		String empreinte = ReglesMetierCacheReferentiel.empreinte(vars);

		if (cache != null) {
			Optional<Optional<Map<String, Object>>> hit = cache.lireResultat(societeKey, OBJET_TYPE, empreinte);
			if (hit.isPresent()) {
				return PolitiqueFormations.depuisActions(hit.get().orElse(null));
			}
		}

		String origine = vars.get("origine") != null ? String.valueOf(vars.get("origine")) : null;
		String cle = PolitiqueFormations.cle(demandeurId, origine);
		Optional<EvaluerLotReglesResponse> repOpt = workflowClient.evaluerLotRegles(
				OBJET_TYPE, List.of(new ContexteEvaluationRegle(cle, vars)));
		if (repOpt.isEmpty()) {
			return PolitiqueFormations.STANDARD;
		}
		EvaluerLotReglesResponse rep = repOpt.get();
		if (!rep.actifEffectif()) {
			if (cache != null) {
				cache.marquerModeInactif(societeKey, OBJET_TYPE, true);
			}
			return PolitiqueFormations.STANDARD;
		}
		if (cache != null) {
			cache.marquerModeInactif(societeKey, OBJET_TYPE, false);
		}
		ResultatContexteRegle res = rep.resultats() != null ? rep.resultats().get(cle) : null;
		Map<String, Object> actions = res != null ? res.actions() : null;
		if (cache != null) {
			cache.stockerResultat(societeKey, OBJET_TYPE, empreinte, actions);
		}
		return PolitiqueFormations.depuisActions(actions);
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
