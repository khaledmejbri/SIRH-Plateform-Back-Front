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
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Résout hors transaction les politiques dynamiques {@code REGLES_CONGES} auprès de {@code svc-workflow}
 * avec cache Caffeine local (TTL 30 s) invalidé par Kafka {@code rh.workflow.regles.modifiees} (D-P44).
 * Repli silencieux sur {@link PolitiqueConges#STANDARD} en mode {@code HERITE} ou panne réseau.
 */
@Service
public class ReglesCongesService {

	public static final String OBJET_TYPE = "REGLES_CONGES";

	private final WorkflowMoteurClient workflowClient;
	private final ReglesMetierCacheReferentiel cache;
	private final UniteOrganisationRepository uniteRepository;
	private final Clock clock;

	public ReglesCongesService(
			WorkflowMoteurClient workflowClient,
			ReglesMetierCacheReferentiel cache) {
		this(workflowClient, cache, null, Clock.systemUTC());
	}

	@Autowired
	public ReglesCongesService(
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
	 * Matérialise les 14 variables scalaires {@code REGLES_CONGES} alignées sur
	 * {@code CatalogueReglesMetier.VARIABLES_REGLES_CONGES} pendant qu'une session Hibernate
	 * est ouverte ({@code open-in-view=false}, B1/B2).
	 */
	public Map<String, Object> materialiserVariables(
			Collaborateur demandeur,
			String typeConge,
			LocalDate dateDebut,
			LocalDate dateFin,
			BigDecimal joursDecomptes,
			BigDecimal soldeDisponibleAvant,
			boolean pieceJointeFournie) {
		return construireVariables(
				demandeur, typeConge, dateDebut, dateFin, joursDecomptes, soldeDisponibleAvant, pieceJointeFournie);
	}

	/**
	 * Résout la politique {@code REGLES_CONGES} à partir de variables déjà matérialisées
	 * (toujours appelé hors transaction, aucun proxy Hibernate accédé).
	 */
	public PolitiqueConges resoudreAvecVariables(
			UUID demandeurId, String typeConge, Map<String, Object> vars) {
		if (workflowClient == null) {
			return PolitiqueConges.STANDARD;
		}
		String societeKey = societeCouranteOuJwt();
		if (cache != null && cache.estModeInactifConnu(societeKey, OBJET_TYPE)) {
			return PolitiqueConges.STANDARD;
		}

		Map<String, Object> variables = vars != null ? vars : Map.of();
		String empreinte = ReglesMetierCacheReferentiel.empreinte(variables);

		if (cache != null) {
			Optional<Optional<Map<String, Object>>> hit = cache.lireResultat(societeKey, OBJET_TYPE, empreinte);
			if (hit.isPresent()) {
				return PolitiqueConges.depuisActions(hit.get().orElse(null));
			}
		}

		String cle = PolitiqueConges.cle(demandeurId, normaliserTypeConge(typeConge));
		Optional<EvaluerLotReglesResponse> repOpt = workflowClient.evaluerLotRegles(
				OBJET_TYPE, List.of(new ContexteEvaluationRegle(cle, variables)));
		if (repOpt.isEmpty()) {
			return PolitiqueConges.STANDARD;
		}
		EvaluerLotReglesResponse rep = repOpt.get();
		if (!rep.actifEffectif()) {
			if (cache != null) {
				cache.marquerModeInactif(societeKey, OBJET_TYPE, true);
			}
			return PolitiqueConges.STANDARD;
		}
		if (cache != null) {
			cache.marquerModeInactif(societeKey, OBJET_TYPE, false);
		}
		ResultatContexteRegle res = rep.resultats() != null ? rep.resultats().get(cle) : null;
		Map<String, Object> actions = res != null ? res.actions() : null;
		if (cache != null) {
			cache.stockerResultat(societeKey, OBJET_TYPE, empreinte, actions);
		}
		return PolitiqueConges.depuisActions(actions);
	}

	/** Surcharge de commodité (préférer {@link #materialiserVariables} en transaction puis {@link #resoudreAvecVariables} hors transaction). */
	public PolitiqueConges resoudre(
			Collaborateur demandeur,
			String typeConge,
			LocalDate dateDebut,
			BigDecimal joursDecomptes,
			boolean pieceJointeFournie) {
		return resoudreAvecVariables(
				demandeur != null ? demandeur.getId() : null,
				typeConge,
				construireVariables(demandeur, typeConge, dateDebut, null, joursDecomptes, null, pieceJointeFournie));
	}

	Map<String, Object> construireVariables(
			Collaborateur demandeur,
			String typeConge,
			LocalDate dateDebut,
			LocalDate dateFin,
			BigDecimal joursDecomptes,
			BigDecimal soldeDisponibleAvant,
			boolean pieceJointeFournie) {
		LocalDate aujourdhui = LocalDate.now(clock.withZone(FormatJours.TUNIS));
		Long joursCalendaires = (dateDebut != null && dateFin != null && !dateFin.isBefore(dateDebut))
				? ChronoUnit.DAYS.between(dateDebut, dateFin) + 1
				: null;
		Map<String, Object> vars = new LinkedHashMap<>();
		// 10 clés propres CatalogueReglesMetier.VARIABLES_REGLES_CONGES + 4 clés communes demandeur_*
		vars.put("type_conge", normaliserTypeConge(typeConge));
		vars.put("jours_decomptes", joursDecomptes);
		vars.put("jours_calendaires", joursCalendaires);
		vars.put("delai_prevenance_jours", dateDebut != null ? ChronoUnit.DAYS.between(aujourdhui, dateDebut) : null);
		vars.put("est_demande_retroactive", dateDebut != null && dateDebut.isBefore(aujourdhui));
		vars.put("solde_disponible_avant", soldeDisponibleAvant);
		vars.put("piece_jointe_fournie", pieceJointeFournie);
		vars.putAll(VariablesReglesCollaborateur.variablesDemandeur(demandeur, uniteRepository, clock));
		return vars;
	}

	static String normaliserTypeConge(String typeConge) {
		if (typeConge == null) {
			return null;
		}
		String trimmed = typeConge.trim();
		return trimmed.isEmpty() ? null : trimmed.toUpperCase(Locale.ROOT);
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
