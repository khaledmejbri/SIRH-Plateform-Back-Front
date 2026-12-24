package com.hr.presence.service;

import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.CollaborateurResolu;
import com.hr.presence.client.ReferentielClient.ValideurPointage;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.domain.StatutHeuresSup;
import com.hr.presence.dto.HeuresSupDtos.CreationUrgenceHeuresSupRequest;
import com.hr.presence.dto.HeuresSupDtos.DemandeHeuresSupResponse;
import com.hr.presence.entity.PresenceHeuresSupBeneficiaire;
import com.hr.presence.entity.PresenceHeuresSupDemande;
import com.hr.presence.entity.PresenceHeuresSupJour;
import com.hr.presence.entity.PresenceSite;
import com.hr.presence.numero.NumeroDemandeService;
import com.hr.presence.numero.PrefixeNumero;
import com.hr.presence.repository.PresenceHeuresSupBeneficiaireRepository;
import com.hr.presence.repository.PresenceHeuresSupDemandeRepository;
import com.hr.presence.repository.PresenceHeuresSupJourRepository;
import com.hr.presence.repository.PresenceSiteRepository;
import com.hr.presence.security.ActeurResolver;
import com.hr.presence.security.ActeurResolver.Acteur;
import com.hr.presence.security.PresenceAccessService;
import com.hr.presence.web.ContraintesUniques;
import com.hr.presence.web.PresenceMetierException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Ouverture d'heures supplémentaires d'urgence (D-P40) : créée après les heures par un RO (périmètre D-H03)
 * ou un RH/ADMIN, immédiatement au statut VALIDEE (même si le moteur de workflow est actif).
 * Identité toujours résolue depuis le JWT, jamais depuis {@code X-Collaborateur-Id}.
 */
@Service
public class HeuresSupUrgenceService {

	private static final Logger log = LoggerFactory.getLogger(HeuresSupUrgenceService.class);

	static final int MOTIF_MIN_CARACTERES = 10;
	static final int MOTIF_MAX_CARACTERES = 500;
	static final Duration DUREE_MIN = Duration.ofMinutes(30);
	static final Duration DUREE_MAX = Duration.ofHours(12);

	private final PresenceHeuresSupDemandeRepository demandeRepository;
	private final PresenceHeuresSupBeneficiaireRepository beneficiaireRepository;
	private final PresenceHeuresSupJourRepository jourRepository;
	private final PresenceSiteRepository siteRepository;
	private final ReferentielClient referentielClient;
	private final PresenceAccessService accessService;
	private final ActeurResolver acteurResolver;
	private final HeuresSupNotifier notifier;
	private final HeuresSupReponseMapper mapper;
	private final Clock clock;
	private final NumeroDemandeService numeroService;
	private final TransactionTemplate txLecture;
	private final TransactionTemplate txEcriture;

	public HeuresSupUrgenceService(
			PresenceHeuresSupDemandeRepository demandeRepository,
			PresenceHeuresSupBeneficiaireRepository beneficiaireRepository,
			PresenceHeuresSupJourRepository jourRepository,
			PresenceSiteRepository siteRepository,
			ReferentielClient referentielClient,
			PresenceAccessService accessService,
			ActeurResolver acteurResolver,
			HeuresSupNotifier notifier,
			HeuresSupReponseMapper mapper,
			Clock clock,
			NumeroDemandeService numeroService) {
		this(demandeRepository, beneficiaireRepository, jourRepository, siteRepository, referentielClient,
				accessService, acteurResolver, notifier, mapper, clock, numeroService, null);
	}

	@Autowired
	public HeuresSupUrgenceService(
			PresenceHeuresSupDemandeRepository demandeRepository,
			PresenceHeuresSupBeneficiaireRepository beneficiaireRepository,
			PresenceHeuresSupJourRepository jourRepository,
			PresenceSiteRepository siteRepository,
			ReferentielClient referentielClient,
			PresenceAccessService accessService,
			ActeurResolver acteurResolver,
			HeuresSupNotifier notifier,
			HeuresSupReponseMapper mapper,
			Clock clock,
			NumeroDemandeService numeroService,
			PlatformTransactionManager txManager) {
		this.demandeRepository = demandeRepository;
		this.beneficiaireRepository = beneficiaireRepository;
		this.jourRepository = jourRepository;
		this.siteRepository = siteRepository;
		this.referentielClient = referentielClient;
		this.accessService = accessService;
		this.acteurResolver = acteurResolver;
		this.notifier = notifier;
		this.mapper = mapper;
		this.clock = clock;
		this.numeroService = numeroService;
		if (txManager != null) {
			this.txLecture = new TransactionTemplate(txManager);
			this.txLecture.setReadOnly(true);
			this.txEcriture = new TransactionTemplate(txManager);
			this.txEcriture.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
		} else {
			this.txLecture = null;
			this.txEcriture = null;
		}
	}

	/** Ouverture d'urgence par un RO / responsable d'équipe (périmètre D-H03 obligatoire). */
	public DemandeHeuresSupResponse creerUrgenceRo(CreationUrgenceHeuresSupRequest req) {
		return creer(req, false);
	}

	/** Ouverture d'urgence par RH / ADMIN (auto-ouverture interdite). */
	public DemandeHeuresSupResponse creerUrgenceAdmin(CreationUrgenceHeuresSupRequest req) {
		return creer(req, true);
	}

	private DemandeHeuresSupResponse creer(CreationUrgenceHeuresSupRequest req, boolean admin) {
		// 1. Validations d'entrée.
		if (req == null) {
			throw PresenceMetierException.badRequest("REQUETE_INVALIDE", "Corps de requête requis");
		}
		String motif = req.motif() == null ? "" : req.motif().trim();
		if (motif.length() < MOTIF_MIN_CARACTERES) {
			throw PresenceMetierException.badRequest("MOTIF_TROP_COURT",
					"Le motif doit contenir au moins " + MOTIF_MIN_CARACTERES + " caractères");
		}
		if (motif.length() > MOTIF_MAX_CARACTERES) {
			throw PresenceMetierException.badRequest("MOTIF_TROP_LONG",
					"Le motif ne peut pas dépasser " + MOTIF_MAX_CARACTERES + " caractères");
		}
		if (req.collaborateurIds() == null || req.collaborateurIds().isEmpty() || req.collaborateurIds().size() > 50) {
			throw PresenceMetierException.badRequest("BENEFICIAIRES_INVALIDES",
					"Entre 1 et 50 collaborateurs sont requis");
		}
		Instant plageDebut = req.plageDebutTs();
		Instant plageFin = req.plageFinTs();
		if (plageDebut == null || plageFin == null || !plageFin.isAfter(plageDebut)) {
			throw PresenceMetierException.badRequest("PLAGE_INVALIDE",
					"La fin de plage doit être postérieure au début");
		}
		Duration duree = Duration.between(plageDebut, plageFin);
		if (duree.compareTo(DUREE_MIN) < 0 || duree.compareTo(DUREE_MAX) > 0) {
			throw PresenceMetierException.unprocessable("DUREE_URGENCE_INVALIDE",
					"La durée d'une plage d'urgence doit être comprise entre 30 minutes et 12 heures");
		}
		Instant maintenant = clock.instant();
		if (!plageFin.isAfter(maintenant)) {
			throw PresenceMetierException.unprocessable("PLAGE_DEJA_COMMENCEE",
					"La plage d'urgence est déjà terminée");
		}

		// 2. Site existe et actif.
		PresenceSite site = executerLecture(() -> siteRepository.findById(req.siteId())
				.orElseThrow(() -> PresenceMetierException.notFound("SITE_INTROUVABLE", "Site introuvable")));
		if (!site.isActif()) {
			throw PresenceMetierException.unprocessable("SITE_INACTIF", "Le site sélectionné est inactif");
		}

		// 3. Collaborateurs résolus au référentiel.
		List<UUID> ids = new ArrayList<>(new LinkedHashSet<>(req.collaborateurIds()));
		Map<UUID, CollaborateurResolu> resolus = referentielClient.resoudreCollaborateurs(ids).stream()
				.collect(Collectors.toMap(CollaborateurResolu::collaborateurId, Function.identity(), (a, b) -> a));
		for (UUID id : ids) {
			CollaborateurResolu c = resolus.get(id);
			if (c == null || !c.actif()) {
				throw PresenceMetierException.unprocessable("COLLABORATEUR_INVALIDE",
						"Collaborateur introuvable ou inactif");
			}
		}

		// 4. Acteur depuis le JWT uniquement (jamais X-Collaborateur-Id), périmètre et anti auto-ouverture.
		Acteur demandeur = admin ? acteurResolver.avecFiche() : demandeurRo();
		if (admin) {
			interdireAutoOuvertureAdmin(demandeur, ids, resolus);
		} else {
			interdirePerimetreRo(demandeur, ids, resolus);
		}

		LocalDate dateDebut = plageDebut.atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
		LocalDate dateFin = plageFin.minusSeconds(1).atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
		if (dateFin.isBefore(dateDebut)) {
			dateFin = dateDebut;
		}
		List<LocalDate> joursCouverts = dateDebut.datesUntil(dateFin.plusDays(1)).toList();

		// 5. Persistance immédiate VALIDEE (indépendante du workflow MOTEUR).
		LocalDate dateFinEffective = dateFin;
		PresenceHeuresSupDemande saved = executerEcriture(() -> {
			PresenceHeuresSupDemande d = new PresenceHeuresSupDemande();
			d.setSiteId(site.getId());
			d.setDateDebut(dateDebut);
			d.setDateFin(dateFinEffective);
			d.setOuvertureAvantMinutes(0);
			d.setOuvertureApresMinutes(0);
			d.setMotif(motif);
			d.setStatut(StatutHeuresSup.VALIDEE);
			d.setEstUrgence(true);
			d.setPlageDebutTs(plageDebut);
			d.setPlageFinTs(plageFin);
			d.setDebutPlageTs(plageDebut);
			d.setDemandeurFicheId(demandeur.ficheId());
			d.setDemandeurCompteId(demandeur.compteId());
			d.setDemandeurNom(demandeur.libelle());
			d.setCreeeValidee(true);
			d.setDecideParCompteId(demandeur.compteId());
			d.setDecideParNom(demandeur.libelle());
			d.setDecideLe(maintenant);
			d.setCreeLe(maintenant);
			d.setWorkflowMode(PresenceWorkflowActivationService.MODE_HERITE);
			d.setWorkflowEtat(null);

			try {
				d.setNumero(numeroService.attribuer(PrefixeNumero.HS, maintenant));
				PresenceHeuresSupDemande enregistree = demandeRepository.saveAndFlush(d);
				List<PresenceHeuresSupBeneficiaire> beneficiaires = new ArrayList<>();
				for (UUID id : ids) {
					CollaborateurResolu c = resolus.get(id);
					PresenceHeuresSupBeneficiaire b = new PresenceHeuresSupBeneficiaire();
					b.setDemandeId(enregistree.getId());
					b.setCollaborateurId(c.collaborateurId());
					b.setCompteId(c.compteId());
					b.setMatricule(c.matricule());
					b.setNom(c.nom());
					b.setDirectionId(c.directionId());
					b.setDirectionLibelle(c.directionLibelle());
					beneficiaires.add(beneficiaireRepository.save(b));
				}
				for (PresenceHeuresSupBeneficiaire b : beneficiaires) {
					for (LocalDate jour : joursCouverts) {
						PresenceHeuresSupJour ligne = new PresenceHeuresSupJour();
						ligne.setDemandeId(enregistree.getId());
						ligne.setBeneficiaireId(b.getId());
						ligne.setCollaborateurId(b.getCollaborateurId().toString());
						ligne.setCompteId(b.getCompteId() != null ? b.getCompteId().toString() : null);
						ligne.setSiteId(site.getId());
						ligne.setJournee(jour);
						ligne.setDirectionId(b.getDirectionId());
						jourRepository.save(ligne);
					}
				}
				jourRepository.flush();
				String resume = resumeUrgence(site.getLibelle(), dateDebut, dateFinEffective, plageDebut, plageFin);
				notifier.urgenceOuverte(enregistree, resume, beneficiaires);
				log.info("Heures sup d'urgence {} ouvertes site={} bénéficiaires={} plage={}..{}",
						enregistree.getReference(), site.getId(), beneficiaires.size(), plageDebut, plageFin);
				return enregistree;
			} catch (DataIntegrityViolationException ex) {
				if (!ContraintesUniques.viole(ex, ContraintesUniques.HEURES_SUP_JOUR)) {
					throw ex;
				}
				throw PresenceMetierException.conflict("CHEVAUCHEMENT_HEURES_SUP",
						"Une demande en attente ou validée existe déjà pour un de ces collaborateurs sur ce site et ces jours");
			}
		});
		return mapper.versReponse(saved);
	}

	private static String resumeUrgence(String siteLibelle, LocalDate debut, LocalDate fin,
										Instant plageDebut, Instant plageFin) {
		String hDebut = FenetreHoraireService.HEURE_MINUTE.format(ZonedDateTime.ofInstant(plageDebut, ClockConfig.ZONE_TUNIS));
		String hFin = FenetreHoraireService.HEURE_MINUTE.format(ZonedDateTime.ofInstant(plageFin, ClockConfig.ZONE_TUNIS));
		return HeuresSupNotifier.resume(siteLibelle, debut, fin, "urgence " + hDebut + "–" + hFin);
	}

	private Acteur demandeurRo() {
		ValideurPointage moi = referentielClient.monValideurPointage();
		String compte = accessService.currentCompteId();
		if (compte == null && moi.collaborateurCompteId() != null) {
			compte = moi.collaborateurCompteId().toString();
		}
		return new Acteur(compte, moi.collaborateurId().toString(), null, moi.collaborateurNom());
	}

	private static void interdirePerimetreRo(Acteur demandeur, List<UUID> ids, Map<UUID, CollaborateurResolu> resolus) {
		UUID fiche = UUID.fromString(demandeur.ficheId());
		if (ids.contains(fiche)) {
			throw PresenceMetierException.forbidden("HORS_PERIMETRE",
					"Vous ne pouvez pas ouvrir des heures supplémentaires d'urgence pour vous-même");
		}
		for (UUID id : ids) {
			if (!fiche.equals(resolus.get(id).valideurId())) {
				throw PresenceMetierException.forbidden("HORS_PERIMETRE",
						"Un des collaborateurs n'est pas dans votre périmètre de validation");
			}
		}
	}

	private static void interdireAutoOuvertureAdmin(Acteur auteur, List<UUID> ids, Map<UUID, CollaborateurResolu> resolus) {
		for (UUID id : ids) {
			CollaborateurResolu c = resolus.get(id);
			boolean parCompte = auteur.compteId() != null && c.compteId() != null
					&& auteur.compteId().equals(c.compteId().toString());
			boolean parFiche = auteur.ficheId() != null && auteur.ficheId().equals(id.toString());
			if (parCompte || parFiche) {
				throw PresenceMetierException.forbidden("AUTO_VALIDATION_INTERDITE",
						"Vous ne pouvez pas ouvrir des heures supplémentaires d'urgence pour vous-même");
			}
		}
	}

	private <T> T executerLecture(java.util.function.Supplier<T> action) {
		return txLecture != null ? txLecture.execute(status -> action.get()) : action.get();
	}

	private <T> T executerEcriture(java.util.function.Supplier<T> action) {
		return txEcriture != null ? txEcriture.execute(status -> action.get()) : action.get();
	}
}
