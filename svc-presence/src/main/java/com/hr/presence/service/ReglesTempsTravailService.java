package com.hr.presence.service;

import com.hr.presence.client.PresenceWorkflowMoteurClient;
import com.hr.presence.client.PresenceWorkflowMoteurClient.ContexteRegleTempsTravail;
import com.hr.presence.client.PresenceWorkflowMoteurClient.EvaluerLotReglesResponse;
import com.hr.presence.client.PresenceWorkflowMoteurClient.ResultatContexteRegle;
import com.hr.presence.client.ReferentielClient.Affectation;
import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.entity.PresenceCollaborateurRegime;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Résout en lot les politiques dynamiques {@code TEMPS_TRAVAIL} auprès de {@code svc-workflow} (D-P43).
 * Aucun {@code @Transactional} englobant : les lectures base se terminent avant l'appel HTTP.
 */
@Service
public class ReglesTempsTravailService {

	static final int TAILLE_LOT_MAX = 500;

	private final PresenceWorkflowMoteurClient workflowClient;
	private final PresenceRegimeTravailRepository regimeRepository;
	private final PresenceCollaborateurRegimeRepository affectationRepository;
	private ReglesMetierCachePresence cache;

	public ReglesTempsTravailService(
			PresenceWorkflowMoteurClient workflowClient,
			PresenceRegimeTravailRepository regimeRepository,
			PresenceCollaborateurRegimeRepository affectationRepository) {
		this.workflowClient = workflowClient;
		this.regimeRepository = regimeRepository;
		this.affectationRepository = affectationRepository;
	}

	@org.springframework.beans.factory.annotation.Autowired(required = false)
	public void setCache(ReglesMetierCachePresence cache) {
		this.cache = cache;
	}

	/**
	 * Évalue hors transaction les politiques {@code TEMPS_TRAVAIL} pour chaque paire
	 * {@code (collaborateurId, regimeCode)} applicable sur {@code [du, au]}.
	 * Retourne une map vide si le moteur est inactif, injoignable ou sans résultat.
	 */
	public Map<String, PolitiqueTempsTravail> resoudrePolitiques(
			Collection<UUID> collaborateurIds,
			LocalDate du,
			LocalDate au,
			Map<UUID, Affectation> affectationsParFiche) {
		if (collaborateurIds == null || collaborateurIds.isEmpty() || workflowClient == null || du == null || au == null) {
			return Map.of();
		}
		String societeKey = societeCouranteOuJwt();
		if (cache != null && cache.estModeInactifConnu(societeKey, "TEMPS_TRAVAIL")) {
			return Map.of();
		}

		Map<UUID, PresenceRegimeTravail> regimesParId = regimeRepository != null
				? regimeRepository.findAll().stream().collect(Collectors.toMap(PresenceRegimeTravail::getId, r -> r))
				: Map.of();
		PresenceRegimeTravail regimeDefaut = regimesParId.values().stream()
				.filter(r -> r.isEstDefaut() && r.isActif())
				.findFirst()
				.orElseGet(ReglesTempsTravailService::regimeFallback);

		Map<UUID, List<PresenceCollaborateurRegime>> affsParCollab = new HashMap<>();
		if (affectationRepository != null) {
			for (PresenceCollaborateurRegime aff : affectationRepository.findAffectationsSurPeriode(collaborateurIds, du, au)) {
				affsParCollab.computeIfAbsent(aff.getCollaborateurId(), k -> new ArrayList<>()).add(aff);
			}
		}

		List<ContexteRegleTempsTravail> contextes = new ArrayList<>();
		for (UUID collabId : collaborateurIds) {
			if (collabId == null) {
				continue;
			}
			List<PresenceCollaborateurRegime> affsTriees = affsParCollab.getOrDefault(collabId, List.of()).stream()
					.sorted(Comparator.comparing(PresenceCollaborateurRegime::getDateDebut))
					.toList();
			Map<String, PresenceRegimeTravail> regimesDistincts = regimesDistinctsSurPeriode(
					du, au, affsTriees, regimesParId, regimeDefaut);
			Affectation affectation = affectationsParFiche != null ? affectationsParFiche.get(collabId) : null;

			for (PresenceRegimeTravail regime : regimesDistincts.values()) {
				String cle = PolitiqueTempsTravail.cle(collabId, regime.getCode());
				contextes.add(new ContexteRegleTempsTravail(cle, construireVariables(regime, affectation)));
			}
		}

		if (contextes.isEmpty()) {
			return Map.of();
		}

		Map<String, PolitiqueTempsTravail> politiques = new LinkedHashMap<>();
		List<ContexteRegleTempsTravail> misses = new ArrayList<>();
		Map<String, String> empreinteParCle = new HashMap<>();
		for (ContexteRegleTempsTravail ctx : contextes) {
			String emp = ReglesMetierCachePresence.empreinte(ctx.variables());
			if (cache != null) {
				Optional<Optional<Map<String, Object>>> hit =
						cache.lireResultat(societeKey, "TEMPS_TRAVAIL", emp);
				if (hit.isPresent()) {
					politiques.put(ctx.cle(), PolitiqueTempsTravail.depuisActions(hit.get().orElse(null)));
					continue;
				}
			}
			empreinteParCle.put(ctx.cle(), emp);
			misses.add(ctx);
		}

		for (int i = 0; i < misses.size(); i += TAILLE_LOT_MAX) {
			List<ContexteRegleTempsTravail> lot = misses.subList(i, Math.min(i + TAILLE_LOT_MAX, misses.size()));
			Optional<EvaluerLotReglesResponse> repOpt = workflowClient.evaluerLotReglesTempsTravail(lot);
			if (repOpt.isEmpty()) {
				return Map.of();
			}
			EvaluerLotReglesResponse rep = repOpt.get();
			if (!rep.actifEffectif()) {
				if (cache != null) {
					cache.marquerModeInactif(societeKey, "TEMPS_TRAVAIL", true);
				}
				return Map.of();
			}
			if (cache != null) {
				cache.marquerModeInactif(societeKey, "TEMPS_TRAVAIL", false);
			}
			if (rep.resultats() != null) {
				for (ContexteRegleTempsTravail ctx : lot) {
					ResultatContexteRegle res = rep.resultats().get(ctx.cle());
					Map<String, Object> actions = res != null ? res.actions() : null;
					if (cache != null) {
						cache.stockerResultat(societeKey, "TEMPS_TRAVAIL", empreinteParCle.get(ctx.cle()), actions);
					}
					if (res != null) {
						politiques.put(ctx.cle(), PolitiqueTempsTravail.depuisActions(actions));
					}
				}
				for (Map.Entry<String, ResultatContexteRegle> entry : rep.resultats().entrySet()) {
					if (entry.getKey() == null || politiques.containsKey(entry.getKey())) {
						continue;
					}
					Map<String, Object> actions = entry.getValue() != null ? entry.getValue().actions() : null;
					politiques.put(entry.getKey(), PolitiqueTempsTravail.depuisActions(actions));
				}
			}
		}
		return politiques.isEmpty() ? Map.of() : politiques;
	}

	private static String societeCouranteOuJwt() {
		Optional<UUID> societeId = com.hr.commun.societe.SocieteContexte.couranteOuVide();
		if (societeId.isPresent() && !com.hr.commun.societe.SocieteContexte.AUCUNE.equals(societeId.get())) {
			return societeId.get().toString();
		}
		var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
		if (auth instanceof org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken jwt) {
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

	private static Map<String, PresenceRegimeTravail> regimesDistinctsSurPeriode(
			LocalDate du,
			LocalDate au,
			List<PresenceCollaborateurRegime> affsTriees,
			Map<UUID, PresenceRegimeTravail> regimesParId,
			PresenceRegimeTravail regimeDefaut) {
		Map<String, PresenceRegimeTravail> distincts = new LinkedHashMap<>();
		for (LocalDate d = du; !d.isAfter(au); d = d.plusDays(1)) {
			PresenceRegimeTravail regime = regimeAuJour(d, affsTriees, regimesParId, regimeDefaut);
			distincts.putIfAbsent(regime.getCode(), regime);
		}
		if (distincts.isEmpty()) {
			distincts.put(regimeDefaut.getCode(), regimeDefaut);
		}
		return distincts;
	}

	private static PresenceRegimeTravail regimeAuJour(
			LocalDate d,
			List<PresenceCollaborateurRegime> affsTriees,
			Map<UUID, PresenceRegimeTravail> regimesParId,
			PresenceRegimeTravail regimeDefaut) {
		for (PresenceCollaborateurRegime aff : affsTriees) {
			if (!aff.getDateDebut().isAfter(d) && (aff.getDateFin() == null || !aff.getDateFin().isBefore(d))) {
				PresenceRegimeTravail r = regimesParId.get(aff.getRegimeId());
				if (r != null) {
					return r;
				}
			}
		}
		return regimeDefaut;
	}

	private static Map<String, Object> construireVariables(PresenceRegimeTravail regime, Affectation aff) {
		Map<String, Object> vars = new LinkedHashMap<>();
		vars.put("regime_code", regime.getCode());
		vars.put("regime_mode", regime.getModeCalcul() != null ? regime.getModeCalcul().name() : null);
		vars.put("forfait_jours_mensuel", regime.getForfaitJoursMensuel());
		vars.put("heures_hebdomadaires", regime.getHeuresHebdomadaires());
		vars.put("est_forfait_jours", regime.getModeCalcul() == ModeCalculRegime.FORFAIT_JOURS);
		vars.put("est_regime_defaut", regime.isEstDefaut());
		vars.put("direction", aff != null ? aff.directionLibelle() : null);
		vars.put("departement", aff != null ? aff.departementLibelle() : null);
		vars.put("service", aff != null ? aff.serviceLibelle() : null);
		vars.put("qualification", aff != null ? videVersNull(aff.qualificationAffichee()) : null);
		vars.put("affectation", aff != null ? videVersNull(aff.affectationAffichee()) : null);
		return vars;
	}

	private static String videVersNull(String valeur) {
		return (valeur == null || valeur.isBlank()) ? null : valeur;
	}

	private static PresenceRegimeTravail regimeFallback() {
		PresenceRegimeTravail r = new PresenceRegimeTravail();
		r.setId(new UUID(0L, 72L));
		r.setCode("REGIME_48H");
		r.setLibelle("Régime 48 h / semaine");
		r.setModeCalcul(ModeCalculRegime.HEBDOMADAIRE);
		r.setHeuresHebdomadaires(new BigDecimal("48.00"));
		r.setHeuresJourReference(new BigDecimal("8.00"));
		r.setPlafondMensuelHeures(new BigDecimal("208.00"));
		r.setSeuilJourTravailleHeures(new BigDecimal("6.00"));
		r.setJoursOuvres("LUN,MAR,MER,JEU,VEN,SAM");
		r.setGenereHeuresSup(true);
		r.setEstDefaut(true);
		r.setActif(true);
		return r;
	}
}
