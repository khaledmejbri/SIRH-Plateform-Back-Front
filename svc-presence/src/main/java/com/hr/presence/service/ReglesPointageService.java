package com.hr.presence.service;

import com.hr.commun.societe.SocieteContexte;
import com.hr.presence.client.PresenceWorkflowMoteurClient;
import com.hr.presence.client.PresenceWorkflowMoteurClient.ContexteRegleTempsTravail;
import com.hr.presence.client.PresenceWorkflowMoteurClient.EvaluerLotReglesResponse;
import com.hr.presence.client.PresenceWorkflowMoteurClient.ResultatContexteRegle;
import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.Affectation;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.domain.PointageType;
import com.hr.presence.entity.PresenceCollaborateurRegime;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.entity.PresenceSite;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import com.hr.presence.repository.PresenceSiteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Résout hors transaction les politiques dynamiques {@code POINTAGE} auprès de {@code svc-workflow}
 * avec cache Caffeine local (TTL 30 s) invalidé par Kafka {@code rh.workflow.regles.modifiees} (D-P44).
 * Repli silencieux sur {@link PolitiquePointage#STANDARD} en mode {@code HERITE} ou panne réseau.
 */
@Service
public class ReglesPointageService {

	private static final Logger log = LoggerFactory.getLogger(ReglesPointageService.class);
	public static final String OBJET_TYPE_POINTAGE = "POINTAGE";
	static final int TAILLE_LOT_MAX = 500;

	public record CleCollabSite(String collaborateurId, UUID siteId) {
	}

	private final PresenceWorkflowMoteurClient workflowClient;
	private final PresenceRegimeTravailRepository regimeRepository;
	private final PresenceCollaborateurRegimeRepository affectationRepository;
	private final PresenceSiteRepository siteRepository;
	private final ReferentielClient referentielClient;
	private final ReglesMetierCachePresence cache;
	private final Clock clock;

	public ReglesPointageService(
			PresenceWorkflowMoteurClient workflowClient,
			PresenceRegimeTravailRepository regimeRepository,
			PresenceCollaborateurRegimeRepository affectationRepository,
			PresenceSiteRepository siteRepository,
			ReferentielClient referentielClient,
			ReglesMetierCachePresence cache) {
		this(workflowClient, regimeRepository, affectationRepository, siteRepository,
				referentielClient, cache, Clock.systemUTC());
	}

	@Autowired
	public ReglesPointageService(
			PresenceWorkflowMoteurClient workflowClient,
			PresenceRegimeTravailRepository regimeRepository,
			PresenceCollaborateurRegimeRepository affectationRepository,
			PresenceSiteRepository siteRepository,
			ReferentielClient referentielClient,
			ReglesMetierCachePresence cache,
			Clock clock) {
		this.workflowClient = workflowClient;
		this.regimeRepository = regimeRepository;
		this.affectationRepository = affectationRepository;
		this.siteRepository = siteRepository;
		this.referentielClient = referentielClient;
		this.cache = cache;
		this.clock = clock != null ? clock : Clock.systemUTC();
	}

	/**
	 * Résout la politique {@code POINTAGE} applicable à un événement de pointage (hors transaction).
	 */
	public PolitiquePointage resoudrePourPointage(
			UUID collaborateurId, PresenceSite site, PointageType type, Integer retardMinutes) {
		if (workflowClient == null) {
			return PolitiquePointage.STANDARD;
		}
		String societeKey = societeCouranteOuJwt();
		if (cache != null && cache.estModeInactifConnu(societeKey, OBJET_TYPE_POINTAGE)) {
			return PolitiquePointage.STANDARD;
		}

		LocalDate aujourdhui = clock.instant().atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
		// B3 : l'appelant (ex. FenetreMobileService) peut passer le compteId JWT ;
		// on résout d'abord la fiche collaborateur pour lire son régime dans presence_collaborateur_regime.
		Affectation affectation = resoudreAffectationSilencieuse(collaborateurId);
		UUID ficheId = (affectation != null && affectation.collaborateurId() != null)
				? affectation.collaborateurId()
				: collaborateurId;
		PresenceRegimeTravail regime = resoudreRegimeAuJour(ficheId, aujourdhui);
		Map<String, Object> vars = construireVariables(site, type, retardMinutes, regime, affectation);
		String empreinte = ReglesMetierCachePresence.empreinte(vars);

		if (cache != null) {
			Optional<Optional<Map<String, Object>>> hit =
					cache.lireResultat(societeKey, OBJET_TYPE_POINTAGE, empreinte);
			if (hit.isPresent()) {
				return PolitiquePointage.depuisActions(hit.get().orElse(null));
			}
		}

		String cle = PolitiquePointage.cle(ficheId, site != null ? site.getId() : null);
		Optional<EvaluerLotReglesResponse> repOpt = workflowClient.evaluerLotRegles(
				OBJET_TYPE_POINTAGE, List.of(new ContexteRegleTempsTravail(cle, vars)));
		if (repOpt.isEmpty()) {
			return PolitiquePointage.STANDARD;
		}
		EvaluerLotReglesResponse rep = repOpt.get();
		if (!rep.actifEffectif()) {
			if (cache != null) {
				cache.marquerModeInactif(societeKey, OBJET_TYPE_POINTAGE, true);
			}
			return PolitiquePointage.STANDARD;
		}
		if (cache != null) {
			cache.marquerModeInactif(societeKey, OBJET_TYPE_POINTAGE, false);
		}
		ResultatContexteRegle res = rep.resultats() != null ? rep.resultats().get(cle) : null;
		Map<String, Object> actions = res != null ? res.actions() : null;
		if (cache != null) {
			cache.stockerResultat(societeKey, OBJET_TYPE_POINTAGE, empreinte, actions);
		}
		return PolitiquePointage.depuisActions(actions);
	}

	/**
	 * Résout en un seul appel batch (hors transaction) la politique {@code POINTAGE}
	 * de tous les couples {@code (collaborateurId, siteId)} présents sur {@code [du, au]}.
	 */
	public Map<String, PolitiquePointage> resoudreLotPourTempsTravail(
			Collection<CleCollabSite> couples,
			Map<UUID, PresenceSite> sitesParId,
			Map<UUID, Affectation> affectationsParFiche,
			LocalDate du,
			LocalDate au) {
		if (couples == null || couples.isEmpty() || workflowClient == null) {
			return Map.of();
		}
		String societeKey = societeCouranteOuJwt();
		if (cache != null && cache.estModeInactifConnu(societeKey, OBJET_TYPE_POINTAGE)) {
			return Map.of();
		}

		LocalDate dateRef = au != null ? au : clock.instant().atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
		Map<UUID, PresenceRegimeTravail> regimesParId = chargerRegimes();
		PresenceRegimeTravail regimeDefaut = trouverRegimeDefaut(regimesParId);

		List<UUID> collabUuids = couples.stream()
				.map(CleCollabSite::collaborateurId)
				.map(ReglesPointageService::parseUuid)
				.filter(Objects::nonNull)
				.distinct()
				.toList();
		Map<UUID, List<PresenceCollaborateurRegime>> affsParCollab = chargerAffectationsRegimes(
				collabUuids, du != null ? du : dateRef, dateRef);

		Map<String, PolitiquePointage> politiques = new LinkedHashMap<>();
		List<ContexteRegleTempsTravail> misses = new ArrayList<>();
		Map<String, String> empreinteParCle = new HashMap<>();

		for (CleCollabSite couple : couples) {
			if (couple == null || couple.collaborateurId() == null) {
				continue;
			}
			String cle = PolitiquePointage.cle(couple.collaborateurId(), couple.siteId());
			if (politiques.containsKey(cle) || empreinteParCle.containsKey(cle)) {
				continue;
			}
			UUID collabUuid = parseUuid(couple.collaborateurId());
			PresenceRegimeTravail regime = regimeAuJour(
					dateRef,
					collabUuid != null ? affsParCollab.getOrDefault(collabUuid, List.of()) : List.of(),
					regimesParId,
					regimeDefaut);
			PresenceSite site = (sitesParId != null && couple.siteId() != null)
					? sitesParId.get(couple.siteId())
					: null;
			Affectation affectation = (affectationsParFiche != null && collabUuid != null)
					? affectationsParFiche.get(collabUuid)
					: null;
			Map<String, Object> vars = construireVariables(site, null, null, regime, affectation);
			String emp = ReglesMetierCachePresence.empreinte(vars);

			if (cache != null) {
				Optional<Optional<Map<String, Object>>> hit =
						cache.lireResultat(societeKey, OBJET_TYPE_POINTAGE, emp);
				if (hit.isPresent()) {
					politiques.put(cle, PolitiquePointage.depuisActions(hit.get().orElse(null)));
					continue;
				}
			}
			empreinteParCle.put(cle, emp);
			misses.add(new ContexteRegleTempsTravail(cle, vars));
		}

		for (int i = 0; i < misses.size(); i += TAILLE_LOT_MAX) {
			List<ContexteRegleTempsTravail> lot = misses.subList(i, Math.min(i + TAILLE_LOT_MAX, misses.size()));
			Optional<EvaluerLotReglesResponse> repOpt = workflowClient.evaluerLotRegles(OBJET_TYPE_POINTAGE, lot);
			if (repOpt.isEmpty()) {
				return politiques.isEmpty() ? Map.of() : politiques;
			}
			EvaluerLotReglesResponse rep = repOpt.get();
			if (!rep.actifEffectif()) {
				if (cache != null) {
					cache.marquerModeInactif(societeKey, OBJET_TYPE_POINTAGE, true);
				}
				return Map.of();
			}
			if (cache != null) {
				cache.marquerModeInactif(societeKey, OBJET_TYPE_POINTAGE, false);
			}
			for (ContexteRegleTempsTravail ctx : lot) {
				ResultatContexteRegle res = rep.resultats() != null ? rep.resultats().get(ctx.cle()) : null;
				Map<String, Object> actions = res != null ? res.actions() : null;
				if (cache != null) {
					cache.stockerResultat(societeKey, OBJET_TYPE_POINTAGE, empreinteParCle.get(ctx.cle()), actions);
				}
				politiques.put(ctx.cle(), PolitiquePointage.depuisActions(actions));
			}
		}
		return politiques.isEmpty() ? Map.of() : politiques;
	}

	/**
	 * Résout la politique effective côté mobile ({@code FenetreDuJourResponse} et {@code GET /politique-effective}).
	 */
	public PolitiquePointage resoudrePourMobile(UUID collaborateurId, UUID siteIdOptionnel) {
		PresenceSite site = null;
		if (siteIdOptionnel != null && siteRepository != null) {
			try {
				site = siteRepository.findById(siteIdOptionnel).orElse(null);
			} catch (RuntimeException ex) {
				log.debug("Lecture site {} impossible pour politique mobile : {}", siteIdOptionnel, ex.getMessage());
			}
		}
		return resoudrePourPointage(collaborateurId, site, null, null);
	}

	/**
	 * Résout les heures journalières de référence ({@code heures_jour_reference}) par collaborateur (défaut 8 h).
	 */
	public Map<String, BigDecimal> heuresJourReference(Collection<String> collaborateurIds, LocalDate dateRef) {
		if (collaborateurIds == null || collaborateurIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, PresenceRegimeTravail> regimesParId = chargerRegimes();
		PresenceRegimeTravail regimeDefaut = trouverRegimeDefaut(regimesParId);
		List<UUID> uuids = collaborateurIds.stream()
				.map(ReglesPointageService::parseUuid)
				.filter(Objects::nonNull)
				.distinct()
				.toList();
		LocalDate ref = dateRef != null ? dateRef : clock.instant().atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
		Map<UUID, List<PresenceCollaborateurRegime>> affsParCollab = chargerAffectationsRegimes(uuids, ref, ref);
		Map<String, BigDecimal> out = new HashMap<>();
		for (String id : collaborateurIds) {
			UUID uuid = parseUuid(id);
			PresenceRegimeTravail regime = regimeAuJour(
					ref,
					uuid != null ? affsParCollab.getOrDefault(uuid, List.of()) : List.of(),
					regimesParId,
					regimeDefaut);
			if (regime != null && regime.getHeuresJourReference() != null) {
				out.put(id, regime.getHeuresJourReference());
			}
		}
		return out;
	}

	private static Map<String, Object> construireVariables(
			PresenceSite site,
			PointageType type,
			Integer retardMinutes,
			PresenceRegimeTravail regime,
			Affectation aff) {
		Map<String, Object> vars = new LinkedHashMap<>();
		vars.put("site_id", site != null && site.getId() != null ? site.getId().toString() : null);
		vars.put("site_code", site != null ? site.getCode() : null);
		vars.put("site_type_lieu", site != null && site.getTypeLieu() != null ? site.getTypeLieu().name() : null);
		vars.put("site_mode_qr", site != null && site.getModeQr() != null ? site.getModeQr().name() : null);
		vars.put("type_pointage", type != null ? type.name() : null);
		vars.put("en_retard", retardMinutes != null && retardMinutes > 0);
		vars.put("retard_minutes", retardMinutes != null ? retardMinutes : 0);
		vars.put("regime_code", regime != null ? regime.getCode() : null);
		vars.put("est_forfait_jours", regime != null && regime.getModeCalcul() == ModeCalculRegime.FORFAIT_JOURS);
		vars.put("direction", aff != null ? aff.directionLibelle() : null);
		vars.put("departement", aff != null ? aff.departementLibelle() : null);
		vars.put("service", aff != null ? aff.serviceLibelle() : null);
		return vars;
	}

	private PresenceRegimeTravail resoudreRegimeAuJour(UUID collaborateurId, LocalDate jour) {
		Map<UUID, PresenceRegimeTravail> regimesParId = chargerRegimes();
		PresenceRegimeTravail defaut = trouverRegimeDefaut(regimesParId);
		if (collaborateurId == null || affectationRepository == null) {
			return defaut;
		}
		List<PresenceCollaborateurRegime> affs = chargerAffectationsRegimes(List.of(collaborateurId), jour, jour)
				.getOrDefault(collaborateurId, List.of());
		return regimeAuJour(jour, affs, regimesParId, defaut);
	}

	private Affectation resoudreAffectationSilencieuse(UUID collaborateurId) {
		if (collaborateurId == null || referentielClient == null) {
			return null;
		}
		try {
			List<Affectation> affs = referentielClient.affectations(List.of(collaborateurId));
			return affs != null && !affs.isEmpty() ? affs.get(0) : null;
		} catch (RuntimeException ex) {
			log.debug("Affectation non résolue pour règles POINTAGE collab={} : {}", collaborateurId, ex.getMessage());
			return null;
		}
	}

	private Map<UUID, PresenceRegimeTravail> chargerRegimes() {
		if (regimeRepository == null) {
			return Map.of();
		}
		try {
			return regimeRepository.findAll().stream()
					.collect(Collectors.toMap(PresenceRegimeTravail::getId, r -> r));
		} catch (RuntimeException ex) {
			log.debug("Chargement régimes impossible : {}", ex.getMessage());
			return Map.of();
		}
	}

	private Map<UUID, List<PresenceCollaborateurRegime>> chargerAffectationsRegimes(
			List<UUID> collabIds, LocalDate du, LocalDate au) {
		if (affectationRepository == null || collabIds == null || collabIds.isEmpty()) {
			return Map.of();
		}
		try {
			Map<UUID, List<PresenceCollaborateurRegime>> out = new HashMap<>();
			for (PresenceCollaborateurRegime aff : affectationRepository.findAffectationsSurPeriode(collabIds, du, au)) {
				out.computeIfAbsent(aff.getCollaborateurId(), k -> new ArrayList<>()).add(aff);
			}
			out.values().forEach(list -> list.sort(Comparator.comparing(PresenceCollaborateurRegime::getDateDebut)));
			return out;
		} catch (RuntimeException ex) {
			log.debug("Chargement affectations régimes impossible : {}", ex.getMessage());
			return Map.of();
		}
	}

	private static PresenceRegimeTravail trouverRegimeDefaut(Map<UUID, PresenceRegimeTravail> regimesParId) {
		return regimesParId.values().stream()
				.filter(r -> r.isEstDefaut() && r.isActif())
				.findFirst()
				.orElseGet(ReglesPointageService::regimeFallback);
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

	private static UUID parseUuid(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return UUID.fromString(raw.trim());
		} catch (IllegalArgumentException ex) {
			return null;
		}
	}
}
