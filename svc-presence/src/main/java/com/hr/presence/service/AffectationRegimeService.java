package com.hr.presence.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.Affectation;
import com.hr.presence.client.ReferentielClient.CollaborateurResolu;
import com.hr.presence.client.ReferentielClient.ValideurPointage;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.domain.ActionAuditRegime;
import com.hr.presence.domain.TypeCibleAuditRegime;
import com.hr.presence.dto.RegimeTravailDtos.AffectationRegimeResponse;
import com.hr.presence.dto.RegimeTravailDtos.AffecterRegimeRequest;
import com.hr.presence.dto.RegimeTravailDtos.HistoriqueRegimeCollaborateurResponse;
import com.hr.presence.entity.PresenceCollaborateurRegime;
import com.hr.presence.entity.PresenceRegimeAudit;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceRegimeAuditRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import com.hr.presence.security.PresenceAccessService;
import com.hr.presence.web.PresenceMetierException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Affectations historisées des régimes de travail par collaborateur (D-P30).
 * Tout appel au référentiel (périmètre D-H03, identité) est exécuté <b>avant</b> la transaction JPA.
 */
@Service
public class AffectationRegimeService {

	private static final Logger log = LoggerFactory.getLogger(AffectationRegimeService.class);

	private final PresenceCollaborateurRegimeRepository affectationRepository;
	private final PresenceRegimeTravailRepository regimeRepository;
	private final PresenceRegimeAuditRepository auditRepository;
	private final ReferentielClient referentielClient;
	private final PresenceAccessService accessService;
	private final JdbcTemplate jdbcTemplate;
	private final TransactionTemplate transactionTemplate;
	private final TransactionTemplate readOnlyTransactionTemplate;
	private final ObjectMapper objectMapper;
	private final Clock clock;
	private final boolean estPostgres;

	public AffectationRegimeService(
			PresenceCollaborateurRegimeRepository affectationRepository,
			PresenceRegimeTravailRepository regimeRepository,
			PresenceRegimeAuditRepository auditRepository,
			ReferentielClient referentielClient,
			PresenceAccessService accessService,
			JdbcTemplate jdbcTemplate,
			PlatformTransactionManager transactionManager,
			ObjectMapper objectMapper,
			Clock clock) {
		this.affectationRepository = affectationRepository;
		this.regimeRepository = regimeRepository;
		this.auditRepository = auditRepository;
		this.referentielClient = referentielClient;
		this.accessService = accessService;
		this.jdbcTemplate = jdbcTemplate;
		this.transactionTemplate = new TransactionTemplate(transactionManager);
		this.readOnlyTransactionTemplate = new TransactionTemplate(transactionManager);
		this.readOnlyTransactionTemplate.setReadOnly(true);
		this.objectMapper = objectMapper;
		this.clock = clock;
		this.estPostgres = detecterPostgres(jdbcTemplate);
	}

	/** Début du cycle mensuel courant (27/M-1 si jour <= 26, sinon 27/M). */
	public static LocalDate debutCycleCourant(LocalDate aujourdhui) {
		if (aujourdhui.getDayOfMonth() <= 26) {
			return YearMonth.from(aujourdhui).minusMonths(1).atDay(27);
		}
		return YearMonth.from(aujourdhui).atDay(27);
	}

	public HistoriqueRegimeCollaborateurResponse consulterHistorique(UUID collaborateurId) {
		boolean estBackoffice = accessService.isBackofficeLecture();
		boolean peutEcrireBackoffice = accessService.isBackofficeEcriture();
		CollaborateurResolu collabDansPerimetre = null;
		if (!estBackoffice) {
			collabDansPerimetre = verifierPerimetreRo(collaborateurId);
		}

		String nom = collabDansPerimetre != null ? collabDansPerimetre.nom() : null;
		String matricule = collabDansPerimetre != null ? collabDansPerimetre.matricule() : null;
		if (nom == null) {
			try {
				List<Affectation> affs = referentielClient.affectations(List.of(collaborateurId));
				if (!affs.isEmpty()) {
					nom = affs.get(0).nom();
					matricule = affs.get(0).matricule();
				}
			} catch (PresenceMetierException ex) {
				log.warn("Historique régime servi sans nom collaborateur : {}", ex.getMessage());
			}
		}

		LocalDate aujourdhui = aujourdhui();
		LocalDate debutCycle = debutCycleCourant(aujourdhui);
		String finalNom = nom;
		String finalMatricule = matricule;

		return readOnlyTransactionTemplate.execute(status -> {
			Map<UUID, PresenceRegimeTravail> regimesParId = regimeRepository.findAll().stream()
					.collect(Collectors.toMap(PresenceRegimeTravail::getId, r -> r));
			PresenceRegimeTravail regimeDefaut = regimesParId.values().stream()
					.filter(r -> r.isEstDefaut() && r.isActif())
					.findFirst()
					.orElseThrow(() -> PresenceMetierException.notFound("REGIME_DEFAUT_ABSENT",
							"Aucun régime par défaut actif configuré"));

			List<PresenceCollaborateurRegime> affectations = affectationRepository
					.findByCollaborateurIdOrderByDateDebutDesc(collaborateurId);

			PresenceCollaborateurRegime activeAujourdhui = affectations.stream()
					.filter(a -> !a.getDateDebut().isAfter(aujourdhui)
							&& (a.getDateFin() == null || !a.getDateFin().isBefore(aujourdhui)))
					.findFirst()
					.orElse(null);

			boolean estDefaut = activeAujourdhui == null;
			PresenceRegimeTravail regimeActuel = activeAujourdhui != null
					? regimesParId.getOrDefault(activeAujourdhui.getRegimeId(), regimeDefaut)
					: regimeDefaut;

			List<AffectationRegimeResponse> dtos = affectations.stream()
					.map(a -> {
						PresenceRegimeTravail r = regimesParId.get(a.getRegimeId());
						boolean modifiable = peutEcrireBackoffice
								|| (!estBackoffice && !a.getDateDebut().isBefore(debutCycle));
						return versReponse(a, r, modifiable);
					})
					.toList();

			return new HistoriqueRegimeCollaborateurResponse(
					collaborateurId,
					finalNom,
					finalMatricule,
					RegimeTravailService.versResume(regimeActuel),
					estDefaut,
					dtos);
		});
	}

	public AffectationRegimeResponse affecter(UUID collaborateurId, AffecterRegimeRequest req) {
		if (req.dateFin() != null && req.dateFin().isBefore(req.dateDebut())) {
			throw PresenceMetierException.unprocessable("DATES_INVALIDES",
					"La date de fin doit être postérieure ou égale à la date de début");
		}
		LocalDate aujourdhui = aujourdhui();
		LocalDate debutCycle = debutCycleCourant(aujourdhui);
		boolean estBackoffice = accessService.isBackofficeEcriture();
		if (!estBackoffice) {
			verifierPerimetreRo(collaborateurId);
			if (req.dateDebut().isBefore(debutCycle)) {
				throw PresenceMetierException.unprocessable("DATE_HORS_CYCLE_RO",
						"Seule la RH peut modifier un régime sur une période mensuelle clôturée");
			}
		}

		String acteurCompte = acteurCompte();
		String acteurNom = accessService.currentActorLabel();
		String acteurRole = accessService.currentActorRole();

		return transactionTemplate.execute(status -> {
			verrouillerCollaborateur(collaborateurId);

			PresenceRegimeTravail regimeCible = regimeRepository.findById(req.regimeId())
					.orElseThrow(() -> PresenceMetierException.notFound("REGIME_INTROUVABLE", "Régime introuvable"));
			if (!regimeCible.isActif()) {
				throw PresenceMetierException.unprocessable("REGIME_INACTIF",
						"Impossible d'affecter un régime archivé");
			}

			List<PresenceCollaborateurRegime> existantes = affectationRepository
					.findByCollaborateurIdOrderByDateDebutAsc(collaborateurId);

			LocalDate d1 = req.dateDebut();
			LocalDate d2 = req.dateFin();
			boolean retourPrecedent = req.retourRegimePrecedent() == null || req.retourRegimePrecedent();

			for (PresenceCollaborateurRegime e : existantes) {
				if (e.getDateDebut().equals(d1)) {
					throw PresenceMetierException.conflict("CHEVAUCHEMENT_AFFECTATION",
							"Une affectation démarre déjà le " + d1 + " pour ce collaborateur");
				}
				if (d2 == null && e.getDateDebut().isAfter(d1)) {
					throw PresenceMetierException.conflict("CHEVAUCHEMENT_AFFECTATION",
							"Une affectation ultérieure existe déjà à partir du " + e.getDateDebut());
				}
				if (d2 != null && e.getDateDebut().isAfter(d1) && !e.getDateDebut().isAfter(d2)) {
					throw PresenceMetierException.conflict("CHEVAUCHEMENT_AFFECTATION",
							"Chevauchement avec l'affectation démarrant le " + e.getDateDebut());
				}
			}

			PresenceCollaborateurRegime englobante = existantes.stream()
					.filter(e -> e.getDateDebut().isBefore(d1)
							&& (e.getDateFin() == null || !e.getDateFin().isBefore(d1)))
					.findFirst()
					.orElse(null);

			LocalDate finOriginaleEnglobante = englobante != null ? englobante.getDateFin() : null;
			if (englobante != null) {
				String avantJson = serialiser(versReponse(englobante, regimeRepository.findById(englobante.getRegimeId()).orElse(null), true));
				englobante.setDateFin(d1.minusDays(1));
				PresenceCollaborateurRegime cloturee = affectationRepository.saveAndFlush(englobante);
				String apresJson = serialiser(versReponse(cloturee, regimeRepository.findById(cloturee.getRegimeId()).orElse(null), true));
				auditer(cloturee.getId(), collaborateurId, ActionAuditRegime.AFFECTATION_CLOTUREE, avantJson, apresJson,
						acteurCompte, acteurNom, acteurRole);
			}

			PresenceCollaborateurRegime nouvelle = new PresenceCollaborateurRegime();
			nouvelle.setCollaborateurId(collaborateurId);
			nouvelle.setRegimeId(regimeCible.getId());
			nouvelle.setDateDebut(d1);
			nouvelle.setDateFin(d2);
			nouvelle.setMotif(req.motif() != null && !req.motif().isBlank() ? req.motif().trim() : null);
			nouvelle.setCreeParCompteId(acteurCompte);
			nouvelle.setCreeParNom(acteurNom);
			nouvelle.setCreeParRole(acteurRole);

			PresenceCollaborateurRegime sauvee = affectationRepository.saveAndFlush(nouvelle);
			AffectationRegimeResponse reponse = versReponse(sauvee, regimeCible, true);
			auditer(sauvee.getId(), collaborateurId, ActionAuditRegime.AFFECTATION_CREEE, null, serialiser(reponse),
					acteurCompte, acteurNom, acteurRole);

			if (d2 != null && retourPrecedent && englobante != null
					&& (finOriginaleEnglobante == null || finOriginaleEnglobante.isAfter(d2))) {
				PresenceCollaborateurRegime reprise = new PresenceCollaborateurRegime();
				reprise.setCollaborateurId(collaborateurId);
				reprise.setRegimeId(englobante.getRegimeId());
				reprise.setDateDebut(d2.plusDays(1));
				reprise.setDateFin(finOriginaleEnglobante);
				reprise.setMotif("Retour automatique après affectation temporaire");
				reprise.setCreeParCompteId(acteurCompte);
				reprise.setCreeParNom(acteurNom);
				reprise.setCreeParRole(acteurRole);
				PresenceCollaborateurRegime sauveeReprise = affectationRepository.saveAndFlush(reprise);
				PresenceRegimeTravail regimePrecedent = regimeRepository.findById(englobante.getRegimeId()).orElse(null);
				auditer(sauveeReprise.getId(), collaborateurId, ActionAuditRegime.AFFECTATION_CREEE, null,
						serialiser(versReponse(sauveeReprise, regimePrecedent, true)),
						acteurCompte, acteurNom, acteurRole);
			}

			return reponse;
		});
	}

	public void supprimer(UUID affectationId) {
		PresenceCollaborateurRegime cible = affectationRepository.findById(affectationId)
				.orElseThrow(() -> PresenceMetierException.notFound("AFFECTATION_INTROUVABLE", "Affectation introuvable"));

		LocalDate aujourdhui = aujourdhui();
		LocalDate debutCycle = debutCycleCourant(aujourdhui);
		boolean estBackoffice = accessService.isBackofficeEcriture();
		if (!estBackoffice) {
			verifierPerimetreRo(cible.getCollaborateurId());
			if (cible.getDateDebut().isBefore(debutCycle)) {
				throw PresenceMetierException.unprocessable("DATE_HORS_CYCLE_RO",
						"Seule la RH peut supprimer une affectation sur une période mensuelle clôturée");
			}
		}

		String acteurCompte = acteurCompte();
		String acteurNom = accessService.currentActorLabel();
		String acteurRole = accessService.currentActorRole();

		transactionTemplate.executeWithoutResult(status -> {
			PresenceCollaborateurRegime aff = affectationRepository.findById(affectationId)
					.orElseThrow(() -> PresenceMetierException.notFound("AFFECTATION_INTROUVABLE", "Affectation introuvable"));
			verrouillerCollaborateur(aff.getCollaborateurId());
			PresenceRegimeTravail regime = regimeRepository.findById(aff.getRegimeId()).orElse(null);
			String avantJson = serialiser(versReponse(aff, regime, true));
			auditer(aff.getId(), aff.getCollaborateurId(), ActionAuditRegime.AFFECTATION_SUPPRIMEE, avantJson, null,
					acteurCompte, acteurNom, acteurRole);
			affectationRepository.delete(aff);
		});
	}

	public static AffectationRegimeResponse versReponse(
			PresenceCollaborateurRegime a,
			PresenceRegimeTravail r,
			boolean modifiableParAppelant) {
		return new AffectationRegimeResponse(
				a.getId(),
				a.getCollaborateurId(),
				a.getRegimeId(),
				r != null ? r.getCode() : null,
				r != null ? r.getLibelle() : null,
				r != null ? r.getModeCalcul() : null,
				r != null ? r.getHeuresHebdomadaires() : null,
				r != null ? r.getForfaitJoursMensuel() : null,
				a.getDateDebut(),
				a.getDateFin(),
				a.getMotif(),
				a.getCreeLe(),
				a.getCreeParNom(),
				a.getCreeParRole(),
				modifiableParAppelant);
	}

	private CollaborateurResolu verifierPerimetreRo(UUID collaborateurId) {
		ValideurPointage moi = referentielClient.monValideurPointage();
		List<CollaborateurResolu> perimetre = referentielClient.perimetreValidation(moi.collaborateurId());
		return perimetre.stream()
				.filter(c -> c != null && collaborateurId.equals(c.collaborateurId()))
				.findFirst()
				.orElseThrow(() -> PresenceMetierException.forbidden("HORS_PERIMETRE",
						"Ce collaborateur ne fait pas partie de votre périmètre de validation"));
	}

	private void verrouillerCollaborateur(UUID collaborateurId) {
		if (!estPostgres) {
			return;
		}
		long lockKey = collaborateurId.getMostSignificantBits() ^ collaborateurId.getLeastSignificantBits();
		jdbcTemplate.queryForObject("SELECT pg_advisory_xact_lock(?)", Object.class, lockKey);
	}

	private static boolean detecterPostgres(JdbcTemplate jdbc) {
		try {
			DataSource ds = jdbc.getDataSource();
			if (ds == null) {
				return false;
			}
			try (Connection c = ds.getConnection()) {
				String prod = c.getMetaData().getDatabaseProductName();
				return prod != null && prod.toLowerCase().contains("postgresql");
			}
		} catch (Exception ex) {
			return false;
		}
	}

	private LocalDate aujourdhui() {
		return clock.instant().atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
	}

	private String acteurCompte() {
		String compte = accessService.currentCompteId();
		if (compte != null && !compte.isBlank()) {
			return compte;
		}
		String label = accessService.currentActorLabel();
		return label != null ? label : "system";
	}

	private void auditer(
			UUID cibleId,
			UUID collaborateurId,
			ActionAuditRegime action,
			String avantJson,
			String apresJson,
			String acteurCompte,
			String acteurNom,
			String acteurRole) {
		auditRepository.save(new PresenceRegimeAudit(
				TypeCibleAuditRegime.AFFECTATION,
				cibleId,
				collaborateurId,
				action,
				avantJson,
				apresJson,
				acteurCompte,
				acteurNom,
				acteurRole));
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
