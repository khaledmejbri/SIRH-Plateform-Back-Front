package com.hr.presence.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.presence.domain.ActionAuditRegime;
import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.domain.TypeCibleAuditRegime;
import com.hr.presence.dto.RegimeTravailDtos.RegimeResume;
import com.hr.presence.dto.RegimeTravailDtos.RegimeTravailRequest;
import com.hr.presence.dto.RegimeTravailDtos.RegimeTravailResponse;
import com.hr.presence.entity.PresenceRegimeAudit;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceRegimeAuditRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import com.hr.presence.security.PresenceAccessService;
import com.hr.presence.web.PresenceMetierException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Gestion du catalogue des régimes de travail (D-P29).
 */
@Service
public class RegimeTravailService {

	private static final List<DayOfWeek> ORDRE_JOURS = List.of(
			DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
			DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);

	private static final Map<DayOfWeek, String> CODE_PAR_JOUR = Map.of(
			DayOfWeek.MONDAY, "LUN",
			DayOfWeek.TUESDAY, "MAR",
			DayOfWeek.WEDNESDAY, "MER",
			DayOfWeek.THURSDAY, "JEU",
			DayOfWeek.FRIDAY, "VEN",
			DayOfWeek.SATURDAY, "SAM",
			DayOfWeek.SUNDAY, "DIM");

	private static final BigDecimal PLAFOND_MENSUEL_DEFAUT = new BigDecimal("208.00");
	private static final BigDecimal HEURES_JOUR_FORFAIT_DEFAUT = new BigDecimal("8.00");
	private static final BigDecimal SEUIL_JOUR_TRAVAILLE_DEFAUT = new BigDecimal("6.00");

	private final PresenceRegimeTravailRepository regimeRepository;
	private final PresenceCollaborateurRegimeRepository affectationRepository;
	private final PresenceRegimeAuditRepository auditRepository;
	private final PresenceAccessService accessService;
	private final ObjectMapper objectMapper;

	public RegimeTravailService(
			PresenceRegimeTravailRepository regimeRepository,
			PresenceCollaborateurRegimeRepository affectationRepository,
			PresenceRegimeAuditRepository auditRepository,
			PresenceAccessService accessService,
			ObjectMapper objectMapper) {
		this.regimeRepository = regimeRepository;
		this.affectationRepository = affectationRepository;
		this.auditRepository = auditRepository;
		this.accessService = accessService;
		this.objectMapper = objectMapper;
	}

	@Transactional(readOnly = true)
	public List<RegimeTravailResponse> listerActifs() {
		Map<UUID, Long> comptages = comptagesAffectations();
		return regimeRepository.findByActifTrueOrderByEstDefautDescLibelleAsc().stream()
				.map(r -> versReponse(r, comptages.getOrDefault(r.getId(), 0L)))
				.toList();
	}

	@Transactional(readOnly = true)
	public List<RegimeTravailResponse> listerTous() {
		Map<UUID, Long> comptages = comptagesAffectations();
		return regimeRepository.findAllByOrderByEstDefautDescActifDescLibelleAsc().stream()
				.map(r -> versReponse(r, comptages.getOrDefault(r.getId(), 0L)))
				.toList();
	}

	@Transactional
	public RegimeTravailResponse creer(RegimeTravailRequest req) {
		if (req.code() == null || req.code().isBlank()) {
			throw PresenceMetierException.unprocessable("CODE_OBLIGATOIRE", "Le code du régime est obligatoire");
		}
		String code = req.code().trim().toUpperCase(Locale.ROOT);
		if (regimeRepository.existsByCodeIgnoreCase(code)) {
			throw PresenceMetierException.conflict("CODE_REGIME_EXISTANT",
					"Un régime avec le code " + code + " existe déjà");
		}

		String libelle = req.libelle().trim();
		if (regimeRepository.findByLibelleIgnoreCaseAndActifTrue(libelle).isPresent()) {
			throw PresenceMetierException.conflict("LIBELLE_REGIME_EXISTANT",
					"Un régime actif avec ce libellé existe déjà");
		}

		PresenceRegimeTravail regime = new PresenceRegimeTravail();
		regime.setCode(code);
		appliquerChamps(regime, req, libelle, true);
		regime.setActif(true);
		regime.setEstDefaut(regimeRepository.findFirstByEstDefautTrue().isEmpty());
		String acteur = acteurNomOuCompte();
		regime.setCreePar(acteur);
		regime.setModifiePar(acteur);

		PresenceRegimeTravail sauve = regimeRepository.saveAndFlush(regime);
		auditer(sauve.getId(), ActionAuditRegime.CREATION, null, versReponse(sauve, 0L));
		return versReponse(sauve, 0L);
	}

	@Transactional
	public RegimeTravailResponse modifier(UUID id, RegimeTravailRequest req) {
		PresenceRegimeTravail regime = regimeRepository.findById(id)
				.orElseThrow(() -> PresenceMetierException.notFound("REGIME_INTROUVABLE", "Régime introuvable"));

		if (req.version() == null) {
			throw PresenceMetierException.unprocessable("VERSION_OBLIGATOIRE",
					"La version du régime est obligatoire pour la modification");
		}
		if (!req.version().equals(regime.getVersion())) {
			throw PresenceMetierException.conflict("CONFLIT_VERSION",
					"Le régime a été modifié entre-temps, rechargez la page");
		}

		long nbAffectations = affectationRepository.countByRegimeId(id);
		if (req.modeCalcul() != regime.getModeCalcul() && nbAffectations > 0) {
			throw PresenceMetierException.conflict("REGIME_MODE_FIGE",
					"Impossible de changer le mode de calcul d'un régime déjà affecté");
		}

		String libelle = req.libelle().trim();
		if (regime.isActif()) {
			regimeRepository.findByLibelleIgnoreCaseAndActifTrue(libelle).ifPresent(existant -> {
				if (!existant.getId().equals(id)) {
					throw PresenceMetierException.conflict("LIBELLE_REGIME_EXISTANT",
							"Un régime actif avec ce libellé existe déjà");
				}
			});
		}

		RegimeTravailResponse avant = versReponse(regime, nbAffectations);
		appliquerChamps(regime, req, libelle, false);
		regime.setModifiePar(acteurNomOuCompte());

		PresenceRegimeTravail sauve = regimeRepository.saveAndFlush(regime);
		RegimeTravailResponse apres = versReponse(sauve, nbAffectations);
		auditer(sauve.getId(), ActionAuditRegime.MODIFICATION, avant, apres);
		return apres;
	}

	@Transactional
	public RegimeTravailResponse definirDefaut(UUID id) {
		PresenceRegimeTravail regime = regimeRepository.findById(id)
				.orElseThrow(() -> PresenceMetierException.notFound("REGIME_INTROUVABLE", "Régime introuvable"));
		if (!regime.isActif()) {
			throw PresenceMetierException.unprocessable("REGIME_INACTIF",
					"Un régime archivé ne peut pas être défini par défaut");
		}
		long nbAffectations = affectationRepository.countByRegimeId(id);
		if (regime.isEstDefaut()) {
			return versReponse(regime, nbAffectations);
		}
		RegimeTravailResponse avant = versReponse(regime, nbAffectations);

		regimeRepository.findFirstByEstDefautTrue().ifPresent(ancien -> {
			if (!ancien.getId().equals(id)) {
				ancien.setEstDefaut(false);
				ancien.setModifiePar(acteurNomOuCompte());
				regimeRepository.saveAndFlush(ancien);
			}
		});

		regime.setEstDefaut(true);
		regime.setModifiePar(acteurNomOuCompte());
		PresenceRegimeTravail sauve = regimeRepository.saveAndFlush(regime);
		RegimeTravailResponse apres = versReponse(sauve, nbAffectations);
		auditer(sauve.getId(), ActionAuditRegime.DEFINIR_DEFAUT, avant, apres);
		return apres;
	}

	@Transactional
	public RegimeTravailResponse archiver(UUID id) {
		PresenceRegimeTravail regime = regimeRepository.findById(id)
				.orElseThrow(() -> PresenceMetierException.notFound("REGIME_INTROUVABLE", "Régime introuvable"));
		if (regime.isEstDefaut()) {
			throw PresenceMetierException.conflict("REGIME_DEFAUT_PROTEGE",
					"Impossible d'archiver le régime par défaut ; désignez d'abord un autre régime par défaut");
		}
		long nbAffectations = affectationRepository.countByRegimeId(id);
		if (!regime.isActif()) {
			return versReponse(regime, nbAffectations);
		}
		RegimeTravailResponse avant = versReponse(regime, nbAffectations);
		regime.setActif(false);
		regime.setModifiePar(acteurNomOuCompte());
		PresenceRegimeTravail sauve = regimeRepository.saveAndFlush(regime);
		RegimeTravailResponse apres = versReponse(sauve, nbAffectations);
		auditer(sauve.getId(), ActionAuditRegime.ARCHIVAGE, avant, apres);
		return apres;
	}

	@Transactional
	public RegimeTravailResponse reactiver(UUID id) {
		PresenceRegimeTravail regime = regimeRepository.findById(id)
				.orElseThrow(() -> PresenceMetierException.notFound("REGIME_INTROUVABLE", "Régime introuvable"));
		long nbAffectations = affectationRepository.countByRegimeId(id);
		if (regime.isActif()) {
			return versReponse(regime, nbAffectations);
		}
		regimeRepository.findByLibelleIgnoreCaseAndActifTrue(regime.getLibelle()).ifPresent(existant -> {
			if (!existant.getId().equals(id)) {
				throw PresenceMetierException.conflict("LIBELLE_REGIME_EXISTANT",
						"Un autre régime actif porte déjà ce libellé");
			}
		});
		RegimeTravailResponse avant = versReponse(regime, nbAffectations);
		regime.setActif(true);
		regime.setModifiePar(acteurNomOuCompte());
		PresenceRegimeTravail sauve = regimeRepository.saveAndFlush(regime);
		RegimeTravailResponse apres = versReponse(sauve, nbAffectations);
		auditer(sauve.getId(), ActionAuditRegime.REACTIVATION, avant, apres);
		return apres;
	}

	@Transactional
	public void supprimer(UUID id) {
		PresenceRegimeTravail regime = regimeRepository.findById(id)
				.orElseThrow(() -> PresenceMetierException.notFound("REGIME_INTROUVABLE", "Régime introuvable"));
		if (regime.isEstDefaut()) {
			throw PresenceMetierException.conflict("REGIME_DEFAUT_PROTEGE",
					"Impossible de supprimer le régime par défaut");
		}
		if (affectationRepository.existsByRegimeId(id)) {
			throw PresenceMetierException.conflict("REGIME_UTILISE",
					"Ce régime est utilisé par des affectations ; archivez-le plutôt");
		}
		RegimeTravailResponse avant = versReponse(regime, 0L);
		auditer(regime.getId(), ActionAuditRegime.SUPPRESSION, avant, null);
		regimeRepository.delete(regime);
	}

	public static RegimeResume versResume(PresenceRegimeTravail r) {
		return new RegimeResume(
				r.getId(),
				r.getCode(),
				r.getLibelle(),
				r.getModeCalcul(),
				r.getHeuresHebdomadaires(),
				r.getForfaitJoursMensuel(),
				r.getHeuresJourReference(),
				r.getPlafondMensuelHeures(),
				r.joursOuvresCodes(),
				r.isGenereHeuresSup(),
				r.isEstDefaut());
	}

	public static RegimeTravailResponse versReponse(PresenceRegimeTravail r, long nbAffectations) {
		return new RegimeTravailResponse(
				r.getId(),
				r.getCode(),
				r.getLibelle(),
				r.getDescription(),
				r.getModeCalcul(),
				r.getHeuresHebdomadaires(),
				r.getForfaitJoursMensuel(),
				r.getHeuresJourReference(),
				r.getPlafondMensuelHeures(),
				r.getSeuilJourTravailleHeures(),
				r.joursOuvresCodes(),
				r.isGenereHeuresSup(),
				r.isEstDefaut(),
				r.isActif(),
				nbAffectations,
				r.getVersion(),
				r.getCreeLe(),
				r.getModifieLe());
	}

	private void appliquerChamps(PresenceRegimeTravail regime, RegimeTravailRequest req, String libelle, boolean creation) {
		String joursNormalises = normaliserJoursOuvres(req.joursOuvres());
		int nbJoursOuvres = joursNormalises.split(",").length;

		ModeCalculRegime mode = req.modeCalcul();
		if (mode == ModeCalculRegime.HEBDOMADAIRE) {
			if (req.heuresHebdomadaires() == null || req.heuresHebdomadaires().compareTo(BigDecimal.ZERO) <= 0
					|| req.forfaitJoursMensuel() != null) {
				throw PresenceMetierException.unprocessable("COHERENCE_MODE_CALCUL",
						"En mode HEBDOMADAIRE, heures_hebdomadaires (> 0) est obligatoire et forfait_jours_mensuel doit être nul");
			}
			regime.setHeuresHebdomadaires(req.heuresHebdomadaires().setScale(2, RoundingMode.HALF_UP));
			regime.setForfaitJoursMensuel(null);
			regime.setGenereHeuresSup(req.genereHeuresSup() != null ? req.genereHeuresSup() : true);
		} else {
			if (req.forfaitJoursMensuel() == null || req.forfaitJoursMensuel() < 1 || req.forfaitJoursMensuel() > 31
					|| req.heuresHebdomadaires() != null) {
				throw PresenceMetierException.unprocessable("COHERENCE_MODE_CALCUL",
						"En mode FORFAIT_JOURS, forfait_jours_mensuel (1..31) est obligatoire et heures_hebdomadaires doit être nul");
			}
			regime.setHeuresHebdomadaires(null);
			regime.setForfaitJoursMensuel(req.forfaitJoursMensuel());
			regime.setGenereHeuresSup(false);
		}

		regime.setLibelle(libelle);
		regime.setDescription(req.description() != null && !req.description().isBlank() ? req.description().trim() : null);
		regime.setModeCalcul(mode);
		regime.setJoursOuvres(joursNormalises);

		BigDecimal heuresJourRef = req.heuresJourReference();
		if (heuresJourRef == null) {
			heuresJourRef = mode == ModeCalculRegime.HEBDOMADAIRE
					? regime.getHeuresHebdomadaires().divide(BigDecimal.valueOf(nbJoursOuvres), 2, RoundingMode.HALF_UP)
					: HEURES_JOUR_FORFAIT_DEFAUT;
		} else {
			heuresJourRef = heuresJourRef.setScale(2, RoundingMode.HALF_UP);
		}
		regime.setHeuresJourReference(heuresJourRef);

		BigDecimal plafond = req.plafondMensuelHeures() != null
				? req.plafondMensuelHeures().setScale(2, RoundingMode.HALF_UP)
				: PLAFOND_MENSUEL_DEFAUT;
		regime.setPlafondMensuelHeures(plafond);

		BigDecimal seuil = req.seuilJourTravailleHeures() != null
				? req.seuilJourTravailleHeures().setScale(2, RoundingMode.HALF_UP)
				: SEUIL_JOUR_TRAVAILLE_DEFAUT;
		regime.setSeuilJourTravailleHeures(seuil);
	}

	private static String normaliserJoursOuvres(List<String> jours) {
		Set<DayOfWeek> set = EnumSet.noneOf(DayOfWeek.class);
		if (jours != null) {
			for (String j : jours) {
				DayOfWeek dow = PresenceRegimeTravail.parseJour(j);
				if (dow == null) {
					throw PresenceMetierException.unprocessable("JOURS_OUVRES_INVALIDES",
							"Jour ouvré non reconnu : " + j);
				}
				set.add(dow);
			}
		}
		if (set.isEmpty()) {
			throw PresenceMetierException.unprocessable("JOURS_OUVRES_INVALIDES",
					"Au moins un jour ouvré doit être sélectionné");
		}
		List<String> codes = new ArrayList<>();
		for (DayOfWeek dow : ORDRE_JOURS) {
			if (set.contains(dow)) {
				codes.add(CODE_PAR_JOUR.get(dow));
			}
		}
		return String.join(",", codes);
	}

	private Map<UUID, Long> comptagesAffectations() {
		Map<UUID, Long> map = new HashMap<>();
		for (Object[] row : affectationRepository.compterAffectationsParRegime()) {
			if (row[0] instanceof UUID id && row[1] instanceof Number n) {
				map.put(id, n.longValue());
			}
		}
		return map;
	}

	private String acteurNomOuCompte() {
		String label = accessService.currentActorLabel();
		return label != null ? label : "system";
	}

	private void auditer(UUID cibleId, ActionAuditRegime action, Object avant, Object apres) {
		String compte = accessService.currentCompteId();
		if (compte == null || compte.isBlank()) {
			compte = accessService.currentActorLabel();
		}
		auditRepository.save(new PresenceRegimeAudit(
				TypeCibleAuditRegime.REGIME,
				cibleId,
				null,
				action,
				serialiser(avant),
				serialiser(apres),
				compte != null ? compte : "system",
				accessService.currentActorLabel(),
				accessService.currentActorRole()));
	}

	private String serialiser(Object obj) {
		if (obj == null) {
			return null;
		}
		try {
			return objectMapper.writeValueAsString(obj);
		} catch (JsonProcessingException ex) {
			return obj.toString();
		}
	}
}
