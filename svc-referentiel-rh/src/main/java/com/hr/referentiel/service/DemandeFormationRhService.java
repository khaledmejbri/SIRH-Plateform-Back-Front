package com.hr.referentiel.service;

import com.hr.referentiel.client.WorkflowMoteurClient;
import com.hr.referentiel.domain.ActionWorkflowFormation;
import com.hr.referentiel.domain.CibleDemandeFormationRh;
import com.hr.referentiel.domain.OrigineDemandeFormationRh;
import com.hr.referentiel.domain.StatutDemandeFormationRh;
import com.hr.referentiel.dto.CollaborateurResponse;
import com.hr.referentiel.dto.DemandeComplementRequest;
import com.hr.referentiel.dto.DemandeFormationCreationRequest;
import com.hr.referentiel.dto.DemandeFormationIntegrationRequest;
import com.hr.referentiel.dto.DemandeFormationRhResponse;
import com.hr.referentiel.dto.DemandeRefusRequest;
import com.hr.referentiel.dto.FormationCollaborateurCibleResponse;
import com.hr.referentiel.dto.FormationWorkflowHistoryResponse;
import com.hr.referentiel.dto.UniteResponse;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.entity.DemandeFormationRh;
import com.hr.referentiel.entity.FormationWorkflowHistory;
import com.hr.referentiel.entity.UniteOrganisation;
import com.hr.referentiel.kafka.RhNotificationPublisher;
import com.hr.referentiel.repository.CollaborateurRepository;
import com.hr.referentiel.repository.DemandeFormationRhRepository;
import com.hr.referentiel.repository.FormationWorkflowHistoryRepository;
import com.hr.referentiel.repository.UniteOrganisationRepository;
import com.hr.referentiel.web.ReferentielMetierException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
public class DemandeFormationRhService {

	private final DemandeFormationRhRepository demandeFormationRepository;
	private final CollaborateurRepository collaborateurRepository;
	private final UniteOrganisationRepository uniteRepository;
	private final CollaborateurConnecteService collaborateurConnecteService;
	private final RhNotificationPublisher notificationPublisher;
	private final FormationWorkflowHistoryRepository workflowHistoryRepository;
	private final NumeroLisibleService numeroLisibleService;
	private final ParametreService parametreService;
	private final WorkflowActivationService workflowActivationService;
	private final WorkflowDemarrageService workflowDemarrageService;
	private final WorkflowMoteurClient moteurClient;
	private final WorkflowVariablesBuilder variablesBuilder;
	private final ReglesFormationsService reglesFormationsService;
	private final Clock clock;
	private final TransactionTemplate txLecture;
	private final TransactionTemplate txEcriture;

	/** Constructeur historique conservé pour les tests existants. */
	public DemandeFormationRhService(
			DemandeFormationRhRepository demandeFormationRepository,
			CollaborateurRepository collaborateurRepository,
			UniteOrganisationRepository uniteRepository,
			CollaborateurConnecteService collaborateurConnecteService,
			RhNotificationPublisher notificationPublisher,
			FormationWorkflowHistoryRepository workflowHistoryRepository,
			NumeroLisibleService numeroLisibleService,
			ParametreService parametreService) {
		this(demandeFormationRepository, collaborateurRepository, uniteRepository, collaborateurConnecteService,
				notificationPublisher, workflowHistoryRepository, numeroLisibleService, parametreService,
				null, null, null, null, null, null, Clock.systemUTC());
	}

	/** Constructeur intermédiaire conservé pour les tests existants (lot W6). */
	public DemandeFormationRhService(
			DemandeFormationRhRepository demandeFormationRepository,
			CollaborateurRepository collaborateurRepository,
			UniteOrganisationRepository uniteRepository,
			CollaborateurConnecteService collaborateurConnecteService,
			RhNotificationPublisher notificationPublisher,
			FormationWorkflowHistoryRepository workflowHistoryRepository,
			NumeroLisibleService numeroLisibleService,
			ParametreService parametreService,
			WorkflowActivationService workflowActivationService,
			WorkflowDemarrageService workflowDemarrageService,
			WorkflowMoteurClient moteurClient,
			WorkflowVariablesBuilder variablesBuilder,
			PlatformTransactionManager txManager) {
		this(demandeFormationRepository, collaborateurRepository, uniteRepository, collaborateurConnecteService,
				notificationPublisher, workflowHistoryRepository, numeroLisibleService, parametreService,
				workflowActivationService, workflowDemarrageService, moteurClient, variablesBuilder,
				txManager, null, Clock.systemUTC());
	}

	@Autowired
	public DemandeFormationRhService(
			DemandeFormationRhRepository demandeFormationRepository,
			CollaborateurRepository collaborateurRepository,
			UniteOrganisationRepository uniteRepository,
			CollaborateurConnecteService collaborateurConnecteService,
			RhNotificationPublisher notificationPublisher,
			FormationWorkflowHistoryRepository workflowHistoryRepository,
			NumeroLisibleService numeroLisibleService,
			ParametreService parametreService,
			WorkflowActivationService workflowActivationService,
			WorkflowDemarrageService workflowDemarrageService,
			WorkflowMoteurClient moteurClient,
			WorkflowVariablesBuilder variablesBuilder,
			PlatformTransactionManager txManager,
			ReglesFormationsService reglesFormationsService,
			Clock clock) {
		this.demandeFormationRepository = demandeFormationRepository;
		this.collaborateurRepository = collaborateurRepository;
		this.uniteRepository = uniteRepository;
		this.collaborateurConnecteService = collaborateurConnecteService;
		this.notificationPublisher = notificationPublisher;
		this.workflowHistoryRepository = workflowHistoryRepository;
		this.numeroLisibleService = numeroLisibleService;
		this.parametreService = parametreService;
		this.workflowActivationService = workflowActivationService;
		this.workflowDemarrageService = workflowDemarrageService;
		this.moteurClient = moteurClient;
		this.variablesBuilder = variablesBuilder;
		this.reglesFormationsService = reglesFormationsService;
		this.clock = clock != null ? clock : Clock.systemUTC();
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

	public DemandeFormationRhResponse creer(DemandeFormationCreationRequest req, Jwt jwt) {
		boolean modeMoteur = workflowActivationService != null
				&& WorkflowActivationService.MODE_MOTEUR.equals(workflowActivationService.mode("FORMATION"));

		// Phase 1 (lecture seule) : charger demandeur, statistiques annuelles et matérialiser les variables BRMS (D-P45)
		if (reglesFormationsService != null) {
			LocalDate aujourdhui = LocalDate.now(clock.withZone(FormatJours.TUNIS));
			record ContexteReglesFormation(
					UUID demandeurId,
					String origine,
					Long ancienneteMois,
					int nbFormationsAnnee,
					LocalDate derniereFormationApprouvee,
					Map<String, Object> variables) {
			}
			ContexteReglesFormation ctx = executerLecture(() -> {
				Collaborateur demandeur = exigerCollaborateurDetail(jwt);
				validerDates(req);
				String origine = determinerOrigine(demandeur);
				if (origine == null) {
					return null;
				}
				int dureeJours = calculerDureeJours(req);
				int anneeCourante = aujourdhui.getYear();
				Long ancienneteMois = VariablesReglesCollaborateur.calculerAncienneteMois(
						demandeur.getDateRecrutement(), aujourdhui);

				List<DemandeFormationRh> existantes = demandeFormationRepository
						.findByDemandeurIdOrderByCreeLeDesc(demandeur.getId());
				int nbFormationsAnnee = 0;
				BigDecimal budgetCumuleAnnee = BigDecimal.ZERO;
				LocalDate derniereDemandeCarence = null;
				if (existantes != null) {
					for (DemandeFormationRh d : existantes) {
						if (d == null) {
							continue;
						}
						if (d.getStatut() != StatutDemandeFormationRh.REFUSEE
								&& d.getStatut() != StatutDemandeFormationRh.ANNULEE) {
							LocalDate dateRefAnnee = dateReferenceAnnee(d);
							if (dateRefAnnee != null && dateRefAnnee.getYear() == anneeCourante) {
								nbFormationsAnnee++;
								if (d.getCoutEstime() != null) {
									budgetCumuleAnnee = budgetCumuleAnnee.add(d.getCoutEstime());
								}
							}
							if (d.getCreeLe() != null) {
								LocalDate dateCarence = d.getCreeLe().atZone(FormatJours.TUNIS).toLocalDate();
								if (derniereDemandeCarence == null || dateCarence.isAfter(derniereDemandeCarence)) {
									derniereDemandeCarence = dateCarence;
								}
							}
						}
					}
				}

				Map<String, Object> vars = reglesFormationsService.materialiserVariables(
						demandeur, origine, req.getCoutEstime(), dureeJours, nbFormationsAnnee, budgetCumuleAnnee);
				return new ContexteReglesFormation(
						demandeur.getId(), origine, ancienneteMois, nbFormationsAnnee, derniereDemandeCarence, vars);
			});

			if (ctx != null) {
				// Phase 2 (hors transaction) : résolution BRMS REGLES_FORMATIONS
				PolitiqueFormations politique = reglesFormationsService.resoudreAvecVariables(
						ctx.demandeurId(), ctx.variables());
				// Phase 3 : contrôles métier sur données scalaires matérialisées
				verifierPolitiqueFormation(politique, req, ctx.ancienneteMois(),
						ctx.nbFormationsAnnee(), ctx.derniereFormationApprouvee(), aujourdhui);
			}
		}

		// Phase 4 (écriture) : persistance inchangée
		record ResultatCreation(UUID id, DemandeFormationRhResponse reponse) {
		}
		ResultatCreation creee = executerEcriture(() -> {
			Collaborateur demandeur = exigerCollaborateurDetail(jwt);
			validerDates(req);

			DemandeFormationRh demande = new DemandeFormationRh();
			Instant creation = Instant.now();
			demande.setCreeLe(creation);
			demande.setNumero(numeroLisibleService.attribuer(PrefixeNumero.FOR, creation));
			demande.setDemandeur(demandeur);
			demande.setTypeFormation(trim(req.getTypeFormation()));
			demande.setOrganisme(trim(req.getOrganisme()));
			demande.setDureeHeures(req.getDureeHeures());
			demande.setCoutEstime(req.getCoutEstime());
			demande.setObjectifsPedagogiques(trim(req.getObjectifsPedagogiques()));
			demande.setJustification(trim(req.getJustification()));
			demande.setDateSouhaiteeDebut(req.getDateSouhaiteeDebut());
			demande.setDateSouhaiteeFin(req.getDateSouhaiteeFin());
			appliquerCible(req, demandeur, demande);

			if (modeMoteur) {
				demande.setStatut(StatutDemandeFormationRh.EN_COURS);
				demande.setWorkflowMode(WorkflowActivationService.MODE_MOTEUR);
				demande.setWorkflowEtat(WorkflowDemarrageService.ETAT_A_DEMARRER);
			} else {
				demande.setStatut(StatutDemandeFormationRh.EN_VALIDATION_RRH);
				demande.setWorkflowMode(WorkflowActivationService.MODE_HERITE);
				demande.setWorkflowEtat(null);
			}

			DemandeFormationRh enregistree = demandeFormationRepository.save(demande);

			enregistrerWorkflow(enregistree, ActionWorkflowFormation.CREATION_DEMANDE,
					demandeur.getId(), demandeur.getPrenom() + " " + demandeur.getNom(),
					"Demande de formation créée");
			if (!modeMoteur) {
				enregistrerWorkflow(enregistree, ActionWorkflowFormation.SOUMISE_A_RH,
						demandeur.getId(), demandeur.getPrenom() + " " + demandeur.getNom(),
						"Demande soumise au RH pour validation");
				notificationPublisher.notifierDemandeFormationSoumise(enregistree.getDemandeur(),
						enregistree.getTypeFormation(), enregistree.getId(), enregistree.getNumero());
				if (enregistree.getOrigine() == OrigineDemandeFormationRh.RESPONSABLE_OPERATIONNEL
						&& enregistree.getCollaborateursCibles() != null
						&& !enregistree.getCollaborateursCibles().isEmpty()) {
					notifierCollaborateursCibles(enregistree);
				}
			}
			return new ResultatCreation(enregistree.getId(), toResponse(enregistree));
		});

		if (modeMoteur && workflowDemarrageService != null) {
			workflowDemarrageService.demarrerFormation(creee.id());
			return executerLecture(() -> demandeFormationRepository.findDetailById(creee.id())
					.or(() -> demandeFormationRepository.findById(creee.id()))
					.map(this::toResponse)
					.orElse(creee.reponse()));
		}
		return creee.reponse();
	}

	@Transactional(readOnly = true)
	public List<DemandeFormationRhResponse> mesDemandes(Jwt jwt) {
		Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
		return demandeFormationRepository.findByDemandeurIdOrderByCreeLeDesc(c.getId()).stream()
				.map(this::toResponse)
				.collect(Collectors.toList());
	}

	@Transactional(readOnly = true)
	public List<DemandeFormationRhResponse> listerPourRh(StatutDemandeFormationRh statut, String q) {
		return listerPourRh(statut, q, null);
	}

	/**
	 * D-N01 : {@code collaborateurId} = formations demandées par lui, qui le ciblent nommément, ou qui ciblent son
	 * unité (sous-unités comprises). Un identifiant inconnu donne une liste vide.
	 */
	@Transactional(readOnly = true)
	public List<DemandeFormationRhResponse> listerPourRh(StatutDemandeFormationRh statut, String q,
			UUID collaborateurId) {
		UniteOrganisation uniteDuCollaborateur = collaborateurId == null ? null
				: collaborateurRepository.findDetailById(collaborateurId).map(Collaborateur::getUnite).orElse(null);
		String numero = NumeroLisibleService.normaliserRecherche(q);
		List<DemandeFormationRh> lignes;
		if (numero != null) {
			// D-L02 : recherche par numéro exact, combinable avec le filtre de statut
			lignes = demandeFormationRepository.findByNumero(numero).stream()
					.filter(d -> statut == null || d.getStatut() == statut)
					.collect(Collectors.toList());
		} else {
			lignes = statut == null
					? demandeFormationRepository.findAllByOrderByCreeLeDesc()
					: demandeFormationRepository.findByStatutOrderByCreeLeDesc(statut);
		}
		return lignes.stream()
				.filter(d -> collaborateurId == null
						|| d.getDemandeur().getId().equals(collaborateurId)
						|| (d.getCollaborateursCibles() != null && d.getCollaborateursCibles().contains(collaborateurId))
						|| (d.getUniteCible() != null && uniteDuCollaborateur != null
								&& SuperieurHierarchieRules.descendDe(uniteDuCollaborateur, d.getUniteCible().getId())))
				.map(this::toResponse).collect(Collectors.toList());
	}

	@Transactional(readOnly = true)
	public DemandeFormationRhResponse obtenir(UUID id, Jwt jwt, boolean rh) {
		DemandeFormationRh demande = charger(id);
		if (!rh) {
			Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
			if (!demande.getDemandeur().getId().equals(c.getId())) {
				throw new org.springframework.security.access.AccessDeniedException("Accès refusé.");
			}
		}
		return toResponse(demande);
	}

	@Transactional(readOnly = true)
	public List<UniteResponse> unitesCibles(Jwt jwt) {
		Collaborateur demandeur = exigerCollaborateurDetail(jwt);
		if (estResponsableOperationnel(demandeur) && demandeur.getUnite() != null) {
			// SCRUM-14 : le RO ne peut cibler que sa propre unité.
			return List.of(toUniteResponse(demandeur.getUnite()));
		}
		if (!estChefDepartement(demandeur)) {
			throw new IllegalArgumentException("Seul un chef de département ou un responsable opérationnel peut cibler une unité.");
		}
		UUID uniteChefId = demandeur.getUnite().getId();
		return uniteRepository.findByActifTrueOrderByCodeAsc().stream()
				.filter(u -> u.getId().equals(uniteChefId)
						|| (u.getParent() != null && u.getParent().getId().equals(uniteChefId)))
				.map(this::toUniteResponse)
				.collect(Collectors.toList());
	}

	@Transactional(readOnly = true)
	public List<FormationCollaborateurCibleResponse> collaborateursCibles(Jwt jwt) {
		Collaborateur demandeur = exigerCollaborateurDetail(jwt);
		if (!estResponsableOperationnel(demandeur)) {
			throw new IllegalArgumentException("Seul un responsable opérationnel peut cibler des collaborateurs.");
		}
		return collaborateurRepository.findByUniteId(demandeur.getUnite().getId()).stream()
				.filter(c -> !c.getId().equals(demandeur.getId()))
				.filter(c -> "ACTIF".equalsIgnoreCase(c.getStatut()))
				.map(c -> new FormationCollaborateurCibleResponse(c.getId(),
						c.getPrenom() + " " + c.getNom(), c.getMatricule()))
				.collect(Collectors.toList());
	}

	@Transactional
	public DemandeFormationRhResponse integrerPlan(UUID id, DemandeFormationIntegrationRequest req, Jwt jwt) {
		DemandeFormationRh demande = charger(id);
		verifierPasSousWorkflow(demande);
		verifierStatut(demande, StatutDemandeFormationRh.EN_VALIDATION_RRH,
				"Cette demande de formation n'est pas en attente RH.");
		demande.setStatut(StatutDemandeFormationRh.INTEGREE_PLAN);
		demande.setCommentaireRh(trimToNull(req != null ? req.getCommentaireRh() : null));
		demandeFormationRepository.save(demande);
		
		// Enregistrer l'historique
		Collaborateur rh = collaborateurConnecteService.resoudre(jwt).orElse(null);
		enregistrerWorkflow(demande, ActionWorkflowFormation.INTEGRATION_PLAN,
				rh != null ? rh.getId() : null, nomActeurRh(rh),
				"Intégrée au plan annuel" + (demande.getCommentaireRh() != null ? " : " + demande.getCommentaireRh() : ""));
		
		notificationPublisher.notifierDemandeFormationIntegree(demande.getDemandeur(), demande.getTypeFormation(),
				demande.getId(), demande.getNumero());
		return toResponse(demande);
	}

	@Transactional
	public DemandeFormationRhResponse refuser(UUID id, DemandeRefusRequest req, Jwt jwt) {
		DemandeFormationRh demande = charger(id);
		verifierPasSousWorkflow(demande);
		verifierStatut(demande, StatutDemandeFormationRh.EN_VALIDATION_RRH,
				"Cette demande de formation n'est pas en attente RH.");
		demande.setStatut(StatutDemandeFormationRh.REFUSEE);
		demande.setCommentaireRh(req.getMotifRefus().trim());
		demandeFormationRepository.save(demande);
		
		// Enregistrer l'historique
		Collaborateur rh = collaborateurConnecteService.resoudre(jwt).orElse(null);
		enregistrerWorkflow(demande, ActionWorkflowFormation.REFUS_RRH,
				rh != null ? rh.getId() : null, nomActeurRh(rh), "Refusée par la RH : " + req.getMotifRefus().trim());
		
		notificationPublisher.notifierDemandeFormationRefusee(demande.getDemandeur(), demande.getTypeFormation(),
				req.getMotifRefus(), demande.getId(), demande.getNumero());
		return toResponse(demande);
	}

	public DemandeFormationRhResponse annuler(UUID id, Jwt jwt) {
		record ContexteAnnulation(DemandeFormationRh demande, Collaborateur acteur) {
		}
		ContexteAnnulation ctx = executerLecture(() -> {
			DemandeFormationRh d = charger(id);
			Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
			if (!d.getDemandeur().getId().equals(c.getId())) {
				throw new IllegalArgumentException("Seul le demandeur peut annuler sa demande de formation.");
			}
			return new ContexteAnnulation(d, c);
		});

		DemandeFormationRh demande = ctx.demande();
		Collaborateur c = ctx.acteur();
		if (WorkflowActivationService.MODE_MOTEUR.equals(demande.getWorkflowMode())) {
			if (demande.getStatut() != StatutDemandeFormationRh.EN_COURS
					&& demande.getStatut() != StatutDemandeFormationRh.A_COMPLETER) {
				throw ReferentielMetierException.conflict("DEMANDE_DEJA_DECIDEE",
						"Cette demande est déjà décidée. Statut actuel : « " + demande.getStatut().getLibelle() + " ».");
			}
			if (demande.getWorkflowInstanceId() != null && moteurClient != null) {
				String nom = ((c.getPrenom() != null ? c.getPrenom() : "") + " "
						+ (c.getNom() != null ? c.getNom() : "")).trim();
				WorkflowMoteurClient.IssueAnnulation issue = moteurClient.annuler(
						demande.getWorkflowInstanceId(),
						"Annulée par le demandeur",
						new WorkflowMoteurClient.ActeurInterne(c.getCompteUtilisateurId(), c.getId(), nom));
				if (issue == WorkflowMoteurClient.IssueAnnulation.INDISPONIBLE) {
					throw ReferentielMetierException.serviceUnavailable("SERVICE_INDISPONIBLE",
							"Le moteur de workflow est momentanément indisponible.");
				}
				if (issue == WorkflowMoteurClient.IssueAnnulation.INSTANCE_TERMINEE) {
					throw ReferentielMetierException.conflict("DEMANDE_DEJA_DECIDEE",
							"Cette demande ne peut plus être annulée.");
				}
			}
			return executerEcriture(() -> {
				DemandeFormationRh d = demandeFormationRepository.findByIdForUpdate(id)
						.or(() -> demandeFormationRepository.findDetailById(id))
						.orElseThrow(() -> ReferentielMetierException.notFound(
								"DEMANDE_INTROUVABLE", "Demande de formation introuvable."));
				if (d.getStatut() == StatutDemandeFormationRh.EN_COURS
						|| d.getStatut() == StatutDemandeFormationRh.A_COMPLETER) {
					d.setStatut(StatutDemandeFormationRh.ANNULEE);
					d.setWorkflowEtapeLibelle(null);
					d.setWorkflowEcheanceLe(null);
					demandeFormationRepository.save(d);
					enregistrerWorkflow(d, ActionWorkflowFormation.ANNULATION_DEMANDEUR,
							c.getId(), c.getPrenom() + " " + c.getNom(), "Annulée par le demandeur");
				}
				return toResponse(demandeFormationRepository.findDetailById(id).orElse(d));
			});
		}

		return executerEcriture(() -> {
			DemandeFormationRh d = charger(id);
			verifierStatut(d, StatutDemandeFormationRh.EN_VALIDATION_RRH,
					"Annulation possible uniquement avant traitement RH.");
			d.setStatut(StatutDemandeFormationRh.ANNULEE);
			demandeFormationRepository.save(d);

			enregistrerWorkflow(d, ActionWorkflowFormation.ANNULATION_DEMANDEUR,
					c.getId(), c.getPrenom() + " " + c.getNom(), "Annulée par le demandeur");

			notificationPublisher.notifierDemandeFormationAnnulee(
					d.getDemandeur(), d.getTypeFormation(), d.getId(), d.getNumero());
			return toResponse(d);
		});
	}

	/** Complément fourni par le demandeur (protocole hors-transaction D-W5-12 / D-W6-07). */
	public DemandeFormationRhResponse fournirComplement(UUID id, DemandeComplementRequest req, Jwt jwt) {
		if (txLecture == null || moteurClient == null) {
			throw ReferentielMetierException.serviceUnavailable("SERVICE_INDISPONIBLE",
					"Service de workflow non configuré.");
		}
		String commentaire = req.commentaire().trim();
		record ContexteComplement(UUID instanceId, WorkflowMoteurClient.ActeurInterne acteur) {
		}
		ContexteComplement ctx = txLecture.execute(status -> {
			DemandeFormationRh d = demandeFormationRepository.findByIdAvecDemandeur(id)
					.or(() -> demandeFormationRepository.findDetailById(id))
					.orElseThrow(() -> ReferentielMetierException.notFound(
							"DEMANDE_INTROUVABLE", "Demande de formation introuvable."));
			Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
			if (!d.getDemandeur().getId().equals(c.getId())) {
				throw new AccessDeniedException("Seul le demandeur peut fournir un complément sur sa demande.");
			}
			if (!WorkflowActivationService.MODE_MOTEUR.equals(d.getWorkflowMode())
					|| d.getStatut() != StatutDemandeFormationRh.A_COMPLETER
					|| d.getWorkflowInstanceId() == null) {
				throw ReferentielMetierException.conflict("ETAT_INCORRECT",
						"Un complément ne peut être fourni que sur une demande en attente de complément.");
			}
			String nom = ((c.getPrenom() != null ? c.getPrenom() : "") + " "
					+ (c.getNom() != null ? c.getNom() : "")).trim();
			return new ContexteComplement(
					d.getWorkflowInstanceId(),
					new WorkflowMoteurClient.ActeurInterne(c.getCompteUtilisateurId(), c.getId(), nom));
		});

		WorkflowMoteurClient.IssueComplement issue = moteurClient.complementFourni(
				ctx.instanceId(), ctx.acteur(), commentaire);
		if (issue == WorkflowMoteurClient.IssueComplement.ETAT_INCORRECT) {
			throw ReferentielMetierException.conflict("ETAT_INCORRECT",
					"La demande n'est plus en attente de complément.");
		}
		if (issue == WorkflowMoteurClient.IssueComplement.INDISPONIBLE) {
			throw ReferentielMetierException.serviceUnavailable("SERVICE_INDISPONIBLE",
					"Envoi du complément momentanément impossible, réessayez dans quelques instants.");
		}

		record ResultatComplementTx(DemandeFormationRhResponse reponse, Map<String, Object> variables) {
		}
		ResultatComplementTx res = txEcriture.execute(status -> {
			DemandeFormationRh d = demandeFormationRepository.findByIdForUpdate(id)
					.orElseThrow(() -> ReferentielMetierException.notFound(
							"DEMANDE_INTROUVABLE", "Demande de formation introuvable."));
			Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
			if (d.getStatut() == StatutDemandeFormationRh.A_COMPLETER) {
				d.setStatut(StatutDemandeFormationRh.EN_COURS);
			}
			demandeFormationRepository.save(d);
			enregistrerWorkflow(d, ActionWorkflowFormation.COMPLEMENT_FOURNI,
					c.getId(), (c.getPrenom() + " " + c.getNom()).trim(), commentaire);
			DemandeFormationRh detail = demandeFormationRepository.findDetailById(id).orElse(d);
			Map<String, Object> vars = variablesBuilder != null ? variablesBuilder.construireFormation(detail) : null;
			return new ResultatComplementTx(toResponse(detail), vars);
		});

		if (res != null && res.variables() != null) {
			moteurClient.majVariables(ctx.instanceId(), res.variables());
		}
		return res != null ? res.reponse() : null;
	}

	@Transactional(readOnly = true)
	public List<FormationWorkflowHistoryResponse> obtenirHistorique(UUID id, Jwt jwt, boolean rh) {
		DemandeFormationRh demande = charger(id);
		if (!rh) {
			Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
			// Le demandeur ou les collaborateurs cibles peuvent voir l'historique
			boolean estCible = demande.getCollaborateursCibles() != null 
				&& demande.getCollaborateursCibles().contains(c.getId());
			if (!demande.getDemandeur().getId().equals(c.getId()) && !estCible) {
				throw new org.springframework.security.access.AccessDeniedException("Accès refusé.");
			}
		}
		return workflowHistoryRepository.findByDemandeFormationIdOrderByDateActionAsc(id).stream()
				.map(this::toWorkflowHistoryResponse)
				.collect(Collectors.toList());
	}

	@Transactional(readOnly = true)
	public List<DemandeFormationRhResponse> mesDemandesEnTantQueRo(Jwt jwt) {
		Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
		if (!estResponsableOperationnel(c)) {
			throw new IllegalArgumentException("Seul un responsable opérationnel peut accéder à cette liste.");
		}
		return demandeFormationRepository.findByDemandeurIdOrderByCreeLeDesc(c.getId()).stream()
				.filter(d -> d.getOrigine() == OrigineDemandeFormationRh.RESPONSABLE_OPERATIONNEL)
				.map(this::toResponse)
				.collect(Collectors.toList());
	}

	@Transactional(readOnly = true)
	public List<DemandeFormationRhResponse> formationsOuJeSuisCible(Jwt jwt) {
		Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
		return demandeFormationRepository.findAllByOrderByCreeLeDesc().stream()
				.filter(d -> d.getCollaborateursCibles() != null && d.getCollaborateursCibles().contains(c.getId()))
				.map(this::toResponse)
				.collect(Collectors.toList());
	}

	private void notifierCollaborateursCibles(DemandeFormationRh demande) {
		if (demande.getCollaborateursCibles() == null || demande.getCollaborateursCibles().isEmpty()) {
			return;
		}
		List<Collaborateur> collaborateurs = collaborateurRepository.findAllById(demande.getCollaborateursCibles());
		for (Collaborateur collab : collaborateurs) {
			notificationPublisher.notifierCollaborateurInviteFormation(
				collab,
				demande.getTypeFormation(),
				demande.getOrganisme(),
				demande.getDateSouhaiteeDebut(),
				demande.getDateSouhaiteeFin(),
				demande.getId(),
				demande.getNumero()
			);
			enregistrerWorkflow(demande, ActionWorkflowFormation.NOTIFICATION_ENVOYEE,
				collab.getId(), collab.getPrenom() + " " + collab.getNom(),
				"Invitation à la formation envoyée");
		}
	}

	private void enregistrerWorkflow(DemandeFormationRh demande, ActionWorkflowFormation action,
			UUID acteurId, String acteurNom, String commentaire) {
		FormationWorkflowHistory history = new FormationWorkflowHistory();
		history.setDemandeFormation(demande);
		history.setAction(action);
		history.setActeurIdentifiant(acteurId);
		history.setActeurNom(acteurNom);
		history.setCommentaire(commentaire);
		workflowHistoryRepository.save(history);
	}

	private FormationWorkflowHistoryResponse toWorkflowHistoryResponse(FormationWorkflowHistory h) {
		FormationWorkflowHistoryResponse r = new FormationWorkflowHistoryResponse();
		r.setIdentifiant(h.getId());
		r.setAction(h.getAction());
		r.setEtapeLibelle(h.getAction() != null ? h.getAction().getLibelle() : null);
		r.setActeurIdentifiant(h.getActeurIdentifiant());
		r.setActeurNom(h.getActeurNom());
		r.setCommentaire(h.getCommentaire());
		r.setDateAction(h.getDateAction());
		return r;
	}

	private void appliquerCible(DemandeFormationCreationRequest req, Collaborateur demandeur,
			DemandeFormationRh demande) {
		if (estChefDepartement(demandeur)) {
			if (req.getUniteCibleIdentifiant() == null) {
				throw new IllegalArgumentException("L'unité cible est obligatoire pour un chef de département.");
			}
			UniteOrganisation uniteCible = uniteRepository.findById(req.getUniteCibleIdentifiant())
					.orElseThrow(() -> new IllegalArgumentException("Unité cible introuvable."));
			if (!uniteAppartientAuDepartement(uniteCible, demandeur.getUnite())) {
				throw new IllegalArgumentException("Cette unité n'appartient pas au département du demandeur.");
			}
			demande.setOrigine(OrigineDemandeFormationRh.CHEF_DEPARTEMENT);
			demande.setCible(CibleDemandeFormationRh.UNITE);
			demande.setUniteCible(uniteCible);
			demande.setCollaborateursCibles(new LinkedHashSet<>());
			return;
		}

		if (estResponsableOperationnel(demandeur)) {
			Set<UUID> ids = req.getCollaborateursCiblesIdentifiants();
			boolean cibleNominative = ids != null && !ids.isEmpty();
			if (req.getUniteCibleIdentifiant() != null && cibleNominative) {
				throw new IllegalArgumentException("Choisissez une seule cible : l'unité ou une liste de collaborateurs.");
			}
			// § 10.1 / § 20 (RO) : un RO demande une formation « pour son unité / ses collaborateurs » (SCRUM-14).
			if (req.getUniteCibleIdentifiant() != null) {
				UniteOrganisation uniteRo = demandeur.getUnite();
				if (uniteRo == null || !uniteRo.getId().equals(req.getUniteCibleIdentifiant())) {
					throw new ReferentielMetierException("UNITE_CIBLE_HORS_PERIMETRE",
							"Un responsable opérationnel ne peut cibler que sa propre unité.", 403);
				}
				demande.setOrigine(OrigineDemandeFormationRh.RESPONSABLE_OPERATIONNEL);
				demande.setCible(CibleDemandeFormationRh.UNITE);
				demande.setUniteCible(uniteRo);
				demande.setCollaborateursCibles(new LinkedHashSet<>());
				return;
			}
			if (!cibleNominative) {
				throw new IllegalArgumentException("Choisissez une cible : votre unité ou au moins un collaborateur.");
			}
			List<Collaborateur> collaborateurs = collaborateurRepository.findAllById(ids);
			if (collaborateurs.size() != ids.size()) {
				throw new IllegalArgumentException("Un ou plusieurs collaborateurs cibles sont introuvables.");
			}
			UUID uniteRoId = demandeur.getUnite().getId();
			for (Collaborateur c : collaborateurs) {
				if (c.getUnite() == null || !c.getUnite().getId().equals(uniteRoId)) {
					throw new IllegalArgumentException("Les collaborateurs cibles doivent appartenir à l'unité du responsable.");
				}
			}
			demande.setOrigine(OrigineDemandeFormationRh.RESPONSABLE_OPERATIONNEL);
			demande.setCible(CibleDemandeFormationRh.COLLABORATEURS);
			demande.setCollaborateursCibles(new LinkedHashSet<>(ids));
			return;
		}

		throw new IllegalArgumentException(
				"Seuls un chef de département ou un responsable opérationnel peuvent créer une demande de formation.");
	}

	private boolean uniteAppartientAuDepartement(UniteOrganisation uniteCible, UniteOrganisation uniteChef) {
		if (uniteChef == null) return false;
		return uniteCible.getId().equals(uniteChef.getId())
				|| (uniteCible.getParent() != null && uniteCible.getParent().getId().equals(uniteChef.getId()));
	}

	private Collaborateur exigerCollaborateurDetail(Jwt jwt) {
		Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
		return collaborateurRepository.findDetailById(c.getId())
				.orElseThrow(() -> new IllegalStateException("Collaborateur introuvable."));
	}

	private DemandeFormationRh charger(UUID id) {
		return demandeFormationRepository.findDetailById(id)
				.orElseThrow(() -> ReferentielMetierException.notFound("DEMANDE_INTROUVABLE", "Demande de formation introuvable."));
	}

	private static void verifierStatut(DemandeFormationRh demande, StatutDemandeFormationRh attendu, String message) {
		if (demande.getStatut() != attendu) {
			boolean decidee = demande.getStatut() != StatutDemandeFormationRh.EN_VALIDATION_RRH;
			throw ReferentielMetierException.conflict(decidee ? "DEMANDE_DEJA_DECIDEE" : "ETAPE_INCORRECTE",
					(decidee ? "Cette demande est déjà décidée." : message)
							+ " Statut actuel : « " + demande.getStatut().getLibelle() + " ».");
		}
	}

	private static void validerDates(DemandeFormationCreationRequest req) {
		if (req.getDateSouhaiteeDebut() != null && req.getDateSouhaiteeFin() != null
				&& req.getDateSouhaiteeFin().isBefore(req.getDateSouhaiteeDebut())) {
			throw new IllegalArgumentException("La date de fin souhaitée doit être postérieure à la date de début.");
		}
	}

	private static boolean estChefDepartement(Collaborateur c) {
		return "RESPONSABLE".equalsIgnoreCase(c.getProfilAcces());
	}

	private static boolean estResponsableOperationnel(Collaborateur c) {
		String profil = c.getProfilAcces();
		return "RO".equalsIgnoreCase(profil) || "RESPONSABLE_OPERATIONNEL".equalsIgnoreCase(profil);
	}

	private static String determinerOrigine(Collaborateur demandeur) {
		if (estChefDepartement(demandeur)) {
			return OrigineDemandeFormationRh.CHEF_DEPARTEMENT.name();
		}
		if (estResponsableOperationnel(demandeur)) {
			return OrigineDemandeFormationRh.RESPONSABLE_OPERATIONNEL.name();
		}
		return null;
	}

	static int calculerDureeJours(DemandeFormationCreationRequest req) {
		if (req.getDateSouhaiteeDebut() != null && req.getDateSouhaiteeFin() != null) {
			return (int) Math.max(1L,
					ChronoUnit.DAYS.between(req.getDateSouhaiteeDebut(), req.getDateSouhaiteeFin()) + 1);
		}
		int heures = req.getDureeHeures() != null ? req.getDureeHeures() : 0;
		return Math.max(1, (int) Math.ceil(heures / 8.0));
	}

	private static LocalDate dateReferenceAnnee(DemandeFormationRh d) {
		if (d.getDateSouhaiteeDebut() != null) {
			return d.getDateSouhaiteeDebut();
		}
		if (d.getCreeLe() != null) {
			return d.getCreeLe().atZone(FormatJours.TUNIS).toLocalDate();
		}
		return null;
	}

	private static void verifierPolitiqueFormation(
			PolitiqueFormations politique,
			DemandeFormationCreationRequest req,
			Long ancienneteMois,
			int nbFormationsAnnee,
			LocalDate derniereDemandeCarence,
			LocalDate aujourdhui) {
		if (politique == null) {
			return;
		}
		if (politique.ancienneteMinMois() > 0
				&& (ancienneteMois == null || ancienneteMois < politique.ancienneteMinMois())) {
			throw ReferentielMetierException.unprocessable(
					"ANCIENNETE_INSUFFISANTE_FORMATION",
					"Ancienneté insuffisante pour soumettre une demande de formation (minimum requis : "
							+ politique.ancienneteMinMois() + " mois).");
		}
		if (politique.plafondCoutFormation() != null
				&& req.getCoutEstime() != null
				&& req.getCoutEstime().compareTo(politique.plafondCoutFormation()) > 0) {
			throw ReferentielMetierException.unprocessable(
					"COUT_FORMATION_DEPASSE",
					"Le coût estimé dépasse le plafond autorisé ("
							+ politique.plafondCoutFormation().stripTrailingZeros().toPlainString() + " DT).");
		}
		if (politique.maxFormationsParAn() != null && nbFormationsAnnee >= politique.maxFormationsParAn()) {
			throw ReferentielMetierException.unprocessable(
					"QUOTA_FORMATIONS_ATTEINT",
					"Le quota annuel de formations est atteint (" + politique.maxFormationsParAn() + " formation(s)/an).");
		}
		if (politique.delaiCarencesJours() > 0
				&& derniereDemandeCarence != null
				&& ChronoUnit.DAYS.between(derniereDemandeCarence, aujourdhui) < politique.delaiCarencesJours()) {
			throw ReferentielMetierException.unprocessable(
					"DELAI_CARENCE_FORMATION",
					"Un délai de carence de " + politique.delaiCarencesJours()
							+ " jour(s) s'applique depuis la dernière demande de formation.");
		}
		String justification = trim(req.getJustification());
		if (politique.justificationObligatoire() && (justification == null || justification.length() < 10)) {
			throw ReferentielMetierException.unprocessable(
					"JUSTIFICATION_FORMATION_OBLIGATOIRE",
					"Une justification détaillée (au moins 10 caractères) est obligatoire pour cette demande.");
		}
	}

	private DemandeFormationRhResponse toResponse(DemandeFormationRh demande) {
		DemandeFormationRhResponse r = new DemandeFormationRhResponse();
		r.setIdentifiant(demande.getId());
		r.setNumero(demande.getNumero());
		r.setDemandeurIdentifiant(demande.getDemandeur().getId());
		r.setDemandeurNom(demande.getDemandeur().getPrenom() + " " + demande.getDemandeur().getNom());
		r.setDemandeurMatricule(demande.getDemandeur().getMatricule());
		r.setDemandeurUnite(demande.getDemandeur().getUnite() != null
				? demande.getDemandeur().getUnite().getLibelle() : null);
		if (demande.getCollaborateursCibles() != null && !demande.getCollaborateursCibles().isEmpty()) {
			r.setCollaborateursCibles(collaborateurRepository.findAllById(demande.getCollaborateursCibles()).stream()
					.map(c -> new DemandeFormationRhResponse.CollaborateurCible(
							c.getId(), (c.getPrenom() + " " + c.getNom()).trim(), c.getMatricule()))
					.collect(Collectors.toList()));
		}
		r.setOrigine(demande.getOrigine());
		r.setCible(demande.getCible());
		if (demande.getUniteCible() != null) {
			r.setUniteCibleIdentifiant(demande.getUniteCible().getId());
			r.setUniteCibleLibelle(demande.getUniteCible().getLibelle());
		}
		r.setCollaborateursCiblesIdentifiants(demande.getCollaborateursCibles());
		r.setTypeFormation(demande.getTypeFormation());
		r.setOrganisme(demande.getOrganisme());
		r.setDureeHeures(demande.getDureeHeures());
		r.setCoutEstime(demande.getCoutEstime());
		r.setObjectifsPedagogiques(demande.getObjectifsPedagogiques());
		r.setJustification(demande.getJustification());
		r.setDateSouhaiteeDebut(demande.getDateSouhaiteeDebut());
		r.setDateSouhaiteeFin(demande.getDateSouhaiteeFin());
		r.setStatut(demande.getStatut());
		r.setStatutLibelle(parametreService.libelleOuInconnu("STATUT_FORMATION", demande.getStatut().name()));
		r.setCommentaireRh(demande.getCommentaireRh());
		r.setCreeLe(demande.getCreeLe());
		r.setModifieLe(demande.getModifieLe());
		r.setWorkflowMode(demande.getWorkflowMode());
		r.setWorkflowInstanceId(demande.getWorkflowInstanceId());
		r.setEtapeCouranteLibelle(demande.getWorkflowEtapeLibelle());
		r.setEcheanceLe(demande.getWorkflowEcheanceLe());
		return r;
	}

	private static void verifierPasSousWorkflow(DemandeFormationRh d) {
		if (WorkflowActivationService.MODE_MOTEUR.equals(d.getWorkflowMode())) {
			throw ReferentielMetierException.conflict("DEMANDE_SOUS_WORKFLOW",
					"Cette demande se traite depuis Mes tâches.");
		}
	}

	private <T> T executerLecture(Supplier<T> action) {
		return txLecture != null ? txLecture.execute(status -> action.get()) : action.get();
	}

	private <T> T executerEcriture(Supplier<T> action) {
		return txEcriture != null ? txEcriture.execute(status -> action.get()) : action.get();
	}

	private UniteResponse toUniteResponse(UniteOrganisation u) {
		return new UniteResponse(
				u.getId(),
				u.getCode(),
				u.getLibelle(),
				u.getParent() != null ? u.getParent().getId() : null,
				u.isActif(),
				u.getCreeLe(),
				u.getModifieLe());
	}

	/** D-L01.a : nom du RH qui a traité l'étape ; jamais un identifiant en repli. */
	private static String nomActeurRh(Collaborateur rh) {
		return rh != null ? rh.getPrenom() + " " + rh.getNom() + " (RH)" : "Ressources humaines";
	}

	private static String trim(String value) {
		return value == null ? null : value.trim();
	}

	private static String trimToNull(String value) {
		String trimmed = trim(value);
		return trimmed == null || trimmed.isEmpty() ? null : trimmed;
	}
}
