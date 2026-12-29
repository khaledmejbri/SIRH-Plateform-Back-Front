package com.hr.referentiel.service;

import lombok.extern.slf4j.Slf4j;
import com.hr.referentiel.client.WorkflowMoteurClient;
import com.hr.referentiel.dto.*;
import com.hr.referentiel.kafka.RhNotificationPublisher;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.entity.DemandeDocumentAdministratifRh;
import com.hr.referentiel.domain.StatutDocumentAdministratifDemandeRh;
import com.hr.referentiel.domain.ValeursInitialesReferentiel;
import com.hr.referentiel.service.ParametresCache.ParametreVue;
import com.hr.referentiel.repository.DemandeDocumentAdministratifRhRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.hr.referentiel.web.ReferentielMetierException;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
@Slf4j
public class DemandeDocumentAdministratifRhService {

	static final String REFERENTIEL_TYPE = "TYPE_DOCUMENT";

	/** Repli si un type n'a pas de SLA (ne devrait pas arriver : le SLA est obligatoire à la création). */
	static final int SLA_PAR_DEFAUT_HEURES = 24;

	public static final String REGLE_FIFO = "FIFO_PREMIER_ARRIVE_PREMIER_SERVI";

	/** Message retourné lorsque le traitement viole l'ordre FIFO sans justification. */
	public static final String MSG_VIOLATION_FIFO =
			"Des demandes antérieures sont encore en attente. "
					+ "Pour traiter cette demande hors ordre d'arrivée, veuillez fournir une justification obligatoire "
					+ "(champ justification_derogation_fifo).";

	/** D-F06.a : demandes « ouvertes » qui bloquent une nouvelle demande du même type (inclut MOTEUR). */
	static final List<StatutDocumentAdministratifDemandeRh> STATUTS_OUVERTS = List.of(
			StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE,
			StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH,
			StatutDocumentAdministratifDemandeRh.EN_COURS,
			StatutDocumentAdministratifDemandeRh.A_COMPLETER);

	/** File FIFO historique (exclut les demandes pilotées par le moteur). */
	static final List<StatutDocumentAdministratifDemandeRh> STATUTS_FILE_FIFO = List.of(
			StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE,
			StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH);

	private static final ZoneId FUSEAU_TUNIS = ZoneId.of("Africa/Tunis");
	private static final DateTimeFormatter FORMAT_JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	private final DemandeDocumentAdministratifRhRepository repository;
	private final CollaborateurConnecteService collaborateurConnecteService;
	private final ParametreService parametreService;
	private final RhNotificationPublisher notificationPublisher;
	private final NumeroLisibleService numeroLisibleService;
	private final WorkflowActivationService workflowActivationService;
	private final WorkflowDemarrageService workflowDemarrageService;
	private final WorkflowMoteurClient moteurClient;
	private final WorkflowVariablesBuilder variablesBuilder;
	private final ReglesDocumentsService reglesDocumentsService;
	private final TransactionTemplate txLecture;
	private final TransactionTemplate txEcriture;

	/** Constructeur historique conservé pour les tests existants. */
	public DemandeDocumentAdministratifRhService(DemandeDocumentAdministratifRhRepository repository,
			CollaborateurConnecteService collaborateurConnecteService,
			ParametreService parametreService,
			RhNotificationPublisher notificationPublisher,
			NumeroLisibleService numeroLisibleService) {
		this(repository, collaborateurConnecteService, parametreService, notificationPublisher, numeroLisibleService,
				null, null, null, null, null, null);
	}

	/** Constructeur intermédiaire conservé pour les tests existants (lot W6). */
	public DemandeDocumentAdministratifRhService(
			DemandeDocumentAdministratifRhRepository repository,
			CollaborateurConnecteService collaborateurConnecteService,
			ParametreService parametreService,
			RhNotificationPublisher notificationPublisher,
			NumeroLisibleService numeroLisibleService,
			WorkflowActivationService workflowActivationService,
			WorkflowDemarrageService workflowDemarrageService,
			WorkflowMoteurClient moteurClient,
			WorkflowVariablesBuilder variablesBuilder,
			PlatformTransactionManager txManager) {
		this(repository, collaborateurConnecteService, parametreService, notificationPublisher, numeroLisibleService,
				workflowActivationService, workflowDemarrageService, moteurClient, variablesBuilder, txManager, null);
	}

	@Autowired
	public DemandeDocumentAdministratifRhService(
			DemandeDocumentAdministratifRhRepository repository,
			CollaborateurConnecteService collaborateurConnecteService,
			ParametreService parametreService,
			RhNotificationPublisher notificationPublisher,
			NumeroLisibleService numeroLisibleService,
			WorkflowActivationService workflowActivationService,
			WorkflowDemarrageService workflowDemarrageService,
			WorkflowMoteurClient moteurClient,
			WorkflowVariablesBuilder variablesBuilder,
			PlatformTransactionManager txManager,
			ReglesDocumentsService reglesDocumentsService) {
		this.repository = repository;
		this.collaborateurConnecteService = collaborateurConnecteService;
		this.parametreService = parametreService;
		this.notificationPublisher = notificationPublisher;
		this.numeroLisibleService = numeroLisibleService;
		this.workflowActivationService = workflowActivationService;
		this.workflowDemarrageService = workflowDemarrageService;
		this.moteurClient = moteurClient;
		this.variablesBuilder = variablesBuilder;
		this.reglesDocumentsService = reglesDocumentsService;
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

	public DemandeDocumentAdministratifRhResponse soumettre(DemandeDocumentAdministratifCreationRequest req, Jwt jwt) {
		boolean modeMoteur = workflowActivationService != null
				&& WorkflowActivationService.MODE_MOTEUR.equals(workflowActivationService.mode("DOCUMENT"));

		// Matérialisation des variables scalaires en session ouverte puis résolution REGLES_DOCUMENTS hors transaction (B2, D-P44).
		record ContexteSoumission(UUID demandeurId, String typeCode, Map<String, Object> variables) {
		}
		ContexteSoumission ctx = executerLecture(() -> {
			Collaborateur demandeur = collaborateurConnecteService.exigerCollaborateur(jwt);
			ParametreVue type = exigerTypeActif(req.getTypeDocument());
			Map<String, Object> vars = reglesDocumentsService != null
					? reglesDocumentsService.materialiserVariables(demandeur, type.code())
					: Map.of();
			return new ContexteSoumission(demandeur.getId(), type.code(), vars);
		});
		PolitiqueDocuments politique = resoudrePolitiqueAvecVariables(
				ctx.demandeurId(), ctx.typeCode(), ctx.variables());

		record ResultatCreation(UUID id, DemandeDocumentAdministratifRhResponse reponse) {
		}
		ResultatCreation creee = executerEcriture(() -> {
			Collaborateur demandeur = collaborateurConnecteService.exigerCollaborateur(jwt);
			ParametreVue type = exigerTypeActif(req.getTypeDocument());
			collaborateurConnecteService.verrouiller(demandeur);
			if (politique.bloquerDoublonEnCours()) {
				repository.findFirstByDemandeurIdAndTypeDocumentAndStatutInOrderByCreeLeAsc(
						demandeur.getId(), type.code(), STATUTS_OUVERTS).ifPresent(ouverte -> {
							throw ReferentielMetierException.conflict("DEMANDE_DOCUMENT_DEJA_EN_COURS",
									messageDoublon(ouverte));
						});
			}
			Instant creation = Instant.now().truncatedTo(ChronoUnit.MICROS);
			if (politique.delaiCarencesJours() > 0) {
				String messageCarence = verifierCarence(demandeur.getId(), type.code(), creation, politique);
				if (messageCarence != null) {
					throw ReferentielMetierException.unprocessable("DELAI_CARENCE_DOCUMENT", messageCarence);
				}
			}
			int sla = politique.slaHeures() != null
					? politique.slaHeures()
					: (type.slaHeures() != null ? type.slaHeures() : SLA_PAR_DEFAUT_HEURES);
			Instant echeance = creation.plus(sla, ChronoUnit.HOURS);

			DemandeDocumentAdministratifRh d = new DemandeDocumentAdministratifRh();
			d.setCreeLe(creation);
			d.setNumero(numeroLisibleService.attribuer(PrefixeNumero.DOC, creation));
			d.setDemandeur(demandeur);
			d.setTypeDocument(type.code());
			d.setDelaiSlaHeures(sla);
			d.setDateEcheanceTraitement(echeance);
			if (req.getCommentaireDemandeur() != null) {
				d.setCommentaireDemandeur(req.getCommentaireDemandeur().trim());
			}
			if (modeMoteur) {
				d.setStatut(StatutDocumentAdministratifDemandeRh.EN_COURS);
				d.setWorkflowMode(WorkflowActivationService.MODE_MOTEUR);
				d.setWorkflowEtat(WorkflowDemarrageService.ETAT_A_DEMARRER);
			} else {
				d.setStatut(StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE);
				d.setWorkflowMode(WorkflowActivationService.MODE_HERITE);
				d.setWorkflowEtat(null);
			}
			d = repository.save(d);
			parametreService.marquerUtilisee(REFERENTIEL_TYPE, type.code());

			if (!modeMoteur) {
				try {
					notificationPublisher.notifierDemandeDocumentRecue(demandeur, libelleNotification(type.code()),
							d.getId(), d.getNumero());
				} catch (Exception e) {
					log.error("Erreur lors de l'envoi de la notification Kafka (Nouvelle demande)", e);
				}
			}
			return new ResultatCreation(d.getId(), toResponse(d, politique));
		});

		if (modeMoteur && workflowDemarrageService != null) {
			workflowDemarrageService.demarrerDocument(creee.id());
			return executerLecture(() -> repository.findByIdAvecDemandeur(creee.id())
					.or(() -> repository.findById(creee.id()))
					.map(d -> toResponse(d, politique))
					.orElse(creee.reponse()));
		}
		return creee.reponse();
	}

	/**
	 * D-F06.c / D-P44 : pré-contrôle pour l'appli (ne remplace pas le contrôle du POST).
	 * Résout {@code REGLES_DOCUMENTS} hors transaction (B2, M1). Type inconnu → 400.
	 */
	public CheckRestrictionDocumentResponse verifierRestriction(String typeDocument, Jwt jwt) {
		record ContexteRestriction(UUID demandeurId, String typeCode, Map<String, Object> variables) {
		}
		ContexteRestriction ctx = executerLecture(() -> {
			Collaborateur demandeur = collaborateurConnecteService.exigerCollaborateur(jwt);
			String type = parserType(typeDocument);
			Map<String, Object> vars = reglesDocumentsService != null
					? reglesDocumentsService.materialiserVariables(demandeur, type)
					: Map.of();
			return new ContexteRestriction(demandeur.getId(), type, vars);
		});
		PolitiqueDocuments politique = resoudrePolitiqueAvecVariables(
				ctx.demandeurId(), ctx.typeCode(), ctx.variables());

		return executerLecture(() -> {
			if (politique.bloquerDoublonEnCours()) {
				Optional<DemandeDocumentAdministratifRh> ouverte =
						repository.findFirstByDemandeurIdAndTypeDocumentAndStatutInOrderByCreeLeAsc(
								ctx.demandeurId(), ctx.typeCode(), STATUTS_OUVERTS);
				if (ouverte.isPresent()) {
					return new CheckRestrictionDocumentResponse(false, messageDoublon(ouverte.get()));
				}
			}
			if (politique.delaiCarencesJours() > 0) {
				String messageCarence = verifierCarence(
						ctx.demandeurId(), ctx.typeCode(), Instant.now().truncatedTo(ChronoUnit.MICROS), politique);
				if (messageCarence != null) {
					return new CheckRestrictionDocumentResponse(false, messageCarence);
				}
			}
			return new CheckRestrictionDocumentResponse(true, null);
		});
	}

	private String verifierCarence(UUID demandeurId, String typeCode, Instant maintenant, PolitiqueDocuments politique) {
		Instant seuil = maintenant.minus(politique.delaiCarencesJours(), ChronoUnit.DAYS);
		List<DemandeDocumentAdministratifRh> recentes = repository.findRecentesParStatut(
				demandeurId, typeCode, StatutDocumentAdministratifDemandeRh.DISPONIBLE, seuil);
		if (recentes == null || recentes.isEmpty()) {
			return null;
		}
		DemandeDocumentAdministratifRh derniere = recentes.get(0);
		Instant dateRef = derniere.getModifieLe() != null ? derniere.getModifieLe() : derniere.getCreeLe();
		String dateTxt = dateRef != null
				? FORMAT_JOUR.format(dateRef.atZone(FUSEAU_TUNIS))
				: "récemment";
		return "Un délai de carence de " + politique.delaiCarencesJours()
				+ " jour(s) s'applique pour ce type de document (dernière délivrance le "
				+ dateTxt + ").";
	}

	private String parserType(String code) {
		return parametreService.lire(REFERENTIEL_TYPE, code)
				.map(ParametreVue::code)
				.orElseThrow(() -> new IllegalArgumentException("Type de document inconnu."));
	}

	/** Type existant (400 {@code TYPE_DOCUMENT_INVALIDE} sinon) et actif (422 {@code TYPE_DOCUMENT_INACTIF} sinon). */
	private ParametreVue exigerTypeActif(String code) {
		ParametreVue v = parametreService.lire(REFERENTIEL_TYPE, code).orElseThrow(() ->
				ReferentielMetierException.badRequest("TYPE_DOCUMENT_INVALIDE", "Type de document inconnu."));
		if (!v.actif()) {
			throw ReferentielMetierException.unprocessable("TYPE_DOCUMENT_INACTIF",
					"Le type de document « " + v.libelle() + " » n'est plus proposé.");
		}
		return v;
	}

	/** Libellé courant du type de document ; repli lisible si le code n'a plus de ligne. */
	private String libelleType(String code) {
		String l = parametreService.libelleOuDefaut(REFERENTIEL_TYPE, code);
		return l != null ? l : ValeursInitialesReferentiel.libelleParDefaut(code);
	}

	/** Libellé pour une phrase (« attestation de travail »), sans perdre un sigle (« attestation CNSS »). */
	private String libelleNotification(String code) {
		return ParametreService.enMinuscule(libelleType(code));
	}

	private String libelleStatut(StatutDocumentAdministratifDemandeRh statut) {
		String l = parametreService.libelleOuDefaut("STATUT_DOCUMENT", statut.name());
		return l != null ? l : statut.getLibelle();
	}

	private String messageDoublon(DemandeDocumentAdministratifRh ouverte) {
		return "Vous avez déjà une demande de " + libelleNotification(ouverte.getTypeDocument())
				+ " en cours (déposée le " + FORMAT_JOUR.format(ouverte.getCreeLe().atZone(FUSEAU_TUNIS)) + ").";
	}

	@Transactional(readOnly = true)
	public List<DemandeDocumentAdministratifRhResponse> mesDemandes(Jwt jwt) {
		Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
		return repository.findByDemandeurIdOrderByCreeLeDesc(c.getId()).stream()
				.map(this::toResponse)
				.collect(Collectors.toList());
	}

	public List<DemandeDocumentAdministratifRhResponse> fileAttentePourRh(String q) {
		String numero = NumeroLisibleService.normaliserRecherche(q);
		if (reglesDocumentsService == null) {
			return executerLecture(() -> chargerFileAttente(numero).stream()
					.map(this::toResponse)
					.collect(Collectors.toList()));
		}
		// Phase 1 (lecture) : matérialiser les variables uniquement pour les demandes EN_ATTENTE_FILE (M1-bis).
		Map<String, Map<String, Object>> variablesParCle = executerLecture(() ->
				materialiserVariablesEnAttente(chargerFileAttente(numero)));
		if (variablesParCle.isEmpty()) {
			return executerLecture(() -> chargerFileAttente(numero).stream()
					.map(this::toResponse)
					.collect(Collectors.toList()));
		}
		// Phase 2 (hors transaction) : 1 seul appel batch HTTP vers svc-workflow (0 N+1 HTTP).
		Map<String, PolitiqueDocuments> politiques = reglesDocumentsService.resoudreLotAvecVariables(variablesParCle);
		// Phase 3 (lecture) : mapper les réponses dans une session ouverte (0 LazyInitializationException).
		return executerLecture(() -> chargerFileAttente(numero).stream()
				.map(d -> toResponse(d, politiquePour(d, politiques)))
				.collect(Collectors.toList()));
	}

	/**
	 * D-N01 : liste back-office de tous les statuts (la file d'attente reste à part), filtrable par demandeur (fiche),
	 * statut et numéro DOC- exact. Plus récentes d'abord. Un demandeur inconnu donne une liste vide.
	 */
	public List<DemandeDocumentAdministratifRhResponse> listerPourRh(UUID collaborateurId,
			StatutDocumentAdministratifDemandeRh statut, String q) {
		String numero = NumeroLisibleService.normaliserRecherche(q);
		if (reglesDocumentsService == null) {
			return executerLecture(() -> chargerListePourRh(collaborateurId, statut, numero).stream()
					.map(this::toResponse)
					.collect(Collectors.toList()));
		}
		Map<String, Map<String, Object>> variablesParCle = executerLecture(() ->
				materialiserVariablesEnAttente(chargerListePourRh(collaborateurId, statut, numero)));
		if (variablesParCle.isEmpty()) {
			return executerLecture(() -> chargerListePourRh(collaborateurId, statut, numero).stream()
					.map(this::toResponse)
					.collect(Collectors.toList()));
		}
		Map<String, PolitiqueDocuments> politiques = reglesDocumentsService.resoudreLotAvecVariables(variablesParCle);
		return executerLecture(() -> chargerListePourRh(collaborateurId, statut, numero).stream()
				.map(d -> toResponse(d, politiquePour(d, politiques)))
				.collect(Collectors.toList()));
	}

	public DemandeDocumentAdministratifRhResponse obtenir(UUID id, Jwt jwt, boolean rh) {
		if (reglesDocumentsService == null) {
			return executerLecture(() -> {
				DemandeDocumentAdministratifRh d = chargerEtVerifierAccesDocument(id, jwt, rh);
				return toResponse(d);
			});
		}
		Map<String, Map<String, Object>> variablesParCle = executerLecture(() -> {
			DemandeDocumentAdministratifRh d = chargerEtVerifierAccesDocument(id, jwt, rh);
			return materialiserVariablesEnAttente(List.of(d));
		});
		if (variablesParCle.isEmpty()) {
			return executerLecture(() -> toResponse(chargerEtVerifierAccesDocument(id, jwt, rh)));
		}
		Map<String, PolitiqueDocuments> politiques = reglesDocumentsService.resoudreLotAvecVariables(variablesParCle);
		return executerLecture(() -> {
			DemandeDocumentAdministratifRh d = chargerEtVerifierAccesDocument(id, jwt, rh);
			return toResponse(d, politiquePour(d, politiques));
		});
	}

	private List<DemandeDocumentAdministratifRh> chargerFileAttente(String numero) {
		List<DemandeDocumentAdministratifRh> lignes = repository.findByStatutInOrderByCreeLeAsc(STATUTS_FILE_FIFO)
				.stream()
				.filter(d -> !WorkflowActivationService.MODE_MOTEUR.equals(d.getWorkflowMode()))
				.collect(Collectors.toList());
		if (numero != null) {
			// D-L02 : recherche par numéro exact dans la file (les demandes clôturées n'y figurent pas)
			lignes = lignes.stream().filter(d -> numero.equals(d.getNumero())).collect(Collectors.toList());
		}
		return lignes;
	}

	private List<DemandeDocumentAdministratifRh> chargerListePourRh(
			UUID collaborateurId, StatutDocumentAdministratifDemandeRh statut, String numero) {
		List<DemandeDocumentAdministratifRh> lignes = collaborateurId != null
				? repository.findByDemandeurIdOrderByCreeLeDesc(collaborateurId)
				: repository.findAll(org.springframework.data.domain.Sort.by(
						org.springframework.data.domain.Sort.Direction.DESC, "creeLe"));
		return lignes.stream()
				.filter(d -> statut == null || d.getStatut() == statut)
				.filter(d -> numero == null || numero.equals(d.getNumero()))
				.collect(Collectors.toList());
	}

	private DemandeDocumentAdministratifRh chargerEtVerifierAccesDocument(UUID id, Jwt jwt, boolean rh) {
		DemandeDocumentAdministratifRh d = repository.findByIdAvecDemandeur(id)
				.or(() -> repository.findById(id))
				.orElseThrow(() -> ReferentielMetierException.notFound("DEMANDE_INTROUVABLE", "Demande introuvable."));
		if (!rh) {
			Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
			if (!d.getDemandeur().getId().equals(c.getId())) {
				throw new org.springframework.security.access.AccessDeniedException("Accès refusé.");
			}
		}
		return d;
	}

	private Map<String, Map<String, Object>> materialiserVariablesEnAttente(
			List<DemandeDocumentAdministratifRh> lignes) {
		Map<String, Map<String, Object>> out = new java.util.LinkedHashMap<>();
		for (DemandeDocumentAdministratifRh d : lignes) {
			if (d.getId() != null && d.getStatut() == StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE) {
				out.put(d.getId().toString(),
						reglesDocumentsService.materialiserVariables(d.getDemandeur(), d.getTypeDocument()));
			}
		}
		return out;
	}

	private static PolitiqueDocuments politiquePour(
			DemandeDocumentAdministratifRh d, Map<String, PolitiqueDocuments> politiques) {
		if (d.getId() == null || politiques == null || politiques.isEmpty()) {
			return PolitiqueDocuments.STANDARD;
		}
		return politiques.getOrDefault(d.getId().toString(), PolitiqueDocuments.STANDARD);
	}

	@Transactional(readOnly = true)
	public DemandeDocumentSuiviResponse suivi(UUID id, Jwt jwt, boolean rh) {
		DemandeDocumentAdministratifRh d = repository.findById(id)
				.orElseThrow(() -> ReferentielMetierException.notFound("DEMANDE_INTROUVABLE", "Demande introuvable."));
		if (!rh) {
			Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
			if (!d.getDemandeur().getId().equals(c.getId())) {
				throw new org.springframework.security.access.AccessDeniedException("Accès refusé.");
			}
		}
		boolean enRetard = d.getStatut() != StatutDocumentAdministratifDemandeRh.DISPONIBLE
				&& d.getStatut() != StatutDocumentAdministratifDemandeRh.REJETEE
				&& d.getStatut() != StatutDocumentAdministratifDemandeRh.ANNULEE
				&& Instant.now().isAfter(d.getDateEcheanceTraitement());
		if (WorkflowActivationService.MODE_MOTEUR.equals(d.getWorkflowMode())) {
			return suiviMoteur(d, enRetard);
		}
		Integer rang = rangDansFile(d);
		int devant = rang != null ? rang - 1 : 0;
		DemandeDocumentSuiviResponse suivi = new DemandeDocumentSuiviResponse(
				d.getId(),
				d.getTypeDocument(),
				d.getStatut(),
				REGLE_FIFO,
				rang,
				d.getStatut() == StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE ? devant : null,
				d.getDelaiSlaHeures(),
				d.getDateEcheanceTraitement(),
				enRetard,
				etapesDocument(d.getStatut()));
		suivi.setNumero(d.getNumero());
		suivi.setTypeDocumentLibelle(libelleType(d.getTypeDocument()));
		suivi.setStatutLibelle(parametreService.libelleOuInconnu("STATUT_DOCUMENT", d.getStatut().name()));
		suivi.setWorkflowMode(d.getWorkflowMode());
		return suivi;
	}

	private DemandeDocumentSuiviResponse suiviMoteur(DemandeDocumentAdministratifRh d, boolean enRetard) {
		StatutDocumentAdministratifDemandeRh s = d.getStatut();
		boolean enCours = s == StatutDocumentAdministratifDemandeRh.EN_COURS
				|| s == StatutDocumentAdministratifDemandeRh.A_COMPLETER;
		List<WorkflowEtapeResponse> etapes = new ArrayList<>();
		etapes.add(new WorkflowEtapeResponse("DEPOT", "Demande enregistrée", true, false));
		if (enCours) {
			String lib = d.getWorkflowEtapeLibelle() != null && !d.getWorkflowEtapeLibelle().isBlank()
					? d.getWorkflowEtapeLibelle()
					: "En cours de traitement";
			etapes.add(new WorkflowEtapeResponse("ETAPE_COURANTE", lib, false, true));
		}
		String clLibelle = switch (s) {
			case DISPONIBLE -> "Document disponible";
			case REJETEE -> "Demande refusée";
			case ANNULEE -> "Demande annulée";
			default -> "Décision finale";
		};
		etapes.add(new WorkflowEtapeResponse("CLOTURE", clLibelle, !enCours, false));

		DemandeDocumentSuiviResponse suivi = new DemandeDocumentSuiviResponse(
				d.getId(), d.getTypeDocument(), d.getStatut(), null, null, null,
				d.getDelaiSlaHeures(), d.getDateEcheanceTraitement(), enRetard, etapes);
		suivi.setNumero(d.getNumero());
		suivi.setTypeDocumentLibelle(libelleType(d.getTypeDocument()));
		suivi.setStatutLibelle(parametreService.libelleOuInconnu("STATUT_DOCUMENT", d.getStatut().name()));
		suivi.setWorkflowMode(d.getWorkflowMode());
		suivi.setWorkflowInstanceId(d.getWorkflowInstanceId());
		suivi.setEtapeCouranteLibelle(d.getWorkflowEtapeLibelle());
		suivi.setEcheanceLe(d.getWorkflowEcheanceLe());
		if (s == StatutDocumentAdministratifDemandeRh.A_COMPLETER && d.getCommentaireRh() != null) {
			suivi.setMessageExplication("Complément demandé : " + d.getCommentaireRh());
		} else if (s == StatutDocumentAdministratifDemandeRh.REJETEE && d.getCommentaireRh() != null) {
			suivi.setMessageExplication(d.getCommentaireRh());
		}
		return suivi;
	}

	@Transactional
	public DemandeDocumentAdministratifRhResponse prendreProchaineDeLaFile() {
		if (repository.existsByStatut(StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH)) {
			throw new IllegalArgumentException("Vous devez terminer le traitement en cours avant de prendre une nouvelle demande.");
		}

		List<DemandeDocumentAdministratifRh> file = repository
				.findQueueForUpdate(StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE)
				.stream()
				.filter(d -> !WorkflowActivationService.MODE_MOTEUR.equals(d.getWorkflowMode()))
				.toList();
		if (file.isEmpty()) {
			throw new IllegalArgumentException("Aucune demande en file d'attente.");
		}
		DemandeDocumentAdministratifRh d = file.get(0);
		d.setStatut(StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH);
		return toResponse(repository.save(d));
	}

	public DemandeDocumentAdministratifRhResponse marquerDisponible(UUID id, DemandeDocumentDisponibleRequest req, Jwt jwt) {
		// Résolution de la politique REGLES_DOCUMENTS hors transaction (D-P44).
		PolitiqueDocuments politique = resoudrePolitiquePourDemande(id);

		return executerEcriture(() -> {
			DemandeDocumentAdministratifRh d = repository.findById(id)
					.orElseThrow(() -> ReferentielMetierException.notFound("DEMANDE_INTROUVABLE", "Demande introuvable."));
			verifierPasSousWorkflow(d);
			if (d.getStatut() != StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH
					&& d.getStatut() != StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE) {
				throw ReferentielMetierException.conflict("DEMANDE_DEJA_DECIDEE",
						"Cette demande est déjà décidée : statut « " + libelleStatut(d.getStatut()) + " ».");
			}

			// ── Validation FIFO ──────────────────────────────────────────────
			validerOrdreFifo(d, req.getJustificationDerogationFifo(), jwt, politique);

			d.setStatut(StatutDocumentAdministratifDemandeRh.DISPONIBLE);
			d.setReferenceLivrable(req.getReferenceLivrable().trim());
			if (req.getCommentaireRh() != null) {
				d.setCommentaireRh(req.getCommentaireRh().trim());
			}
			DemandeDocumentAdministratifRh saved = repository.save(d);

			try {
				notificationPublisher.notifierDocumentDisponible(d.getDemandeur(), libelleNotification(d.getTypeDocument()),
						req.getReferenceLivrable(), d.getId(), d.getNumero());
			} catch (Exception e) {
				log.error("Erreur lors de l'envoi de la notification Kafka (Document disponible)", e);
			}

			return toResponse(saved, politique);
		});
	}

	public DemandeDocumentAdministratifRhResponse rejeter(UUID id, DocumentRejetRhRequest req, Jwt jwt) {
		// Résolution de la politique REGLES_DOCUMENTS hors transaction (D-P44).
		PolitiqueDocuments politique = resoudrePolitiquePourDemande(id);

		return executerEcriture(() -> {
			DemandeDocumentAdministratifRh d = repository.findById(id)
					.orElseThrow(() -> ReferentielMetierException.notFound("DEMANDE_INTROUVABLE", "Demande introuvable."));
			verifierPasSousWorkflow(d);
			if (d.getStatut() != StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH
					&& d.getStatut() != StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE) {
				throw ReferentielMetierException.conflict("DEMANDE_DEJA_DECIDEE",
						"Cette demande est déjà décidée : statut « " + libelleStatut(d.getStatut()) + " ».");
			}

			// ── Validation FIFO ──────────────────────────────────────────────
			validerOrdreFifo(d, req.getJustificationDerogationFifo(), jwt, politique);

			d.setStatut(StatutDocumentAdministratifDemandeRh.REJETEE);
			d.setCommentaireRh(req.getMotif().trim());
			return toResponse(repository.save(d), politique);
		});
	}

	/** Complément fourni par le demandeur (protocole hors-transaction D-W5-12 / D-W6-07). */
	public DemandeDocumentAdministratifRhResponse fournirComplement(UUID id, DemandeComplementRequest req, Jwt jwt) {
		if (txLecture == null || moteurClient == null) {
			throw ReferentielMetierException.serviceUnavailable("SERVICE_INDISPONIBLE",
					"Service de workflow non configuré.");
		}
		String commentaire = req.commentaire().trim();
		record ContexteComplement(UUID instanceId, WorkflowMoteurClient.ActeurInterne acteur) {
		}
		ContexteComplement ctx = txLecture.execute(status -> {
			DemandeDocumentAdministratifRh d = repository.findByIdAvecDemandeur(id)
					.or(() -> repository.findById(id))
					.orElseThrow(() -> ReferentielMetierException.notFound("DEMANDE_INTROUVABLE", "Demande introuvable."));
			Collaborateur c = collaborateurConnecteService.exigerCollaborateur(jwt);
			if (!d.getDemandeur().getId().equals(c.getId())) {
				throw new AccessDeniedException("Seul le demandeur peut fournir un complément sur sa demande.");
			}
			if (!WorkflowActivationService.MODE_MOTEUR.equals(d.getWorkflowMode())
					|| d.getStatut() != StatutDocumentAdministratifDemandeRh.A_COMPLETER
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

		record ResultatComplementTx(DemandeDocumentAdministratifRhResponse reponse, Map<String, Object> variables) {
		}
		ResultatComplementTx res = txEcriture.execute(status -> {
			DemandeDocumentAdministratifRh d = repository.findByIdForUpdate(id)
					.orElseThrow(() -> ReferentielMetierException.notFound("DEMANDE_INTROUVABLE", "Demande introuvable."));
			if (d.getStatut() == StatutDocumentAdministratifDemandeRh.A_COMPLETER) {
				d.setStatut(StatutDocumentAdministratifDemandeRh.EN_COURS);
			}
			if (d.getCommentaireDemandeur() == null || d.getCommentaireDemandeur().isBlank()) {
				d.setCommentaireDemandeur(commentaire);
			}
			repository.save(d);
			Map<String, Object> vars = variablesBuilder != null ? variablesBuilder.construireDocument(d) : null;
			return new ResultatComplementTx(toResponse(d), vars);
		});

		if (res != null && res.variables() != null) {
			moteurClient.majVariables(ctx.instanceId(), res.variables());
		}
		return res != null ? res.reponse() : null;
	}

	private static void verifierPasSousWorkflow(DemandeDocumentAdministratifRh d) {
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

	// ─── FIFO Validation ─────────────────────────────────────────────────────

	/**
	 * Vérifie l'ordre FIFO avant de traiter une demande.
	 *
	 * <p>Règle métier : la plus ancienne demande en attente doit toujours être traitée en premier.
	 * Si la demande courante n'est pas la plus ancienne, le RH doit fournir une justification
	 * obligatoire pour déroger à l'ordre FIFO (cas prioritaire exceptionnel).</p>
	 *
	 * @param demande                 la demande que le RH tente de traiter
	 * @param justificationDerogation justification de la dérogation FIFO (nullable)
	 * @param jwt                     le token du RH effectuant l'action
	 * @throws IllegalStateException si l'ordre FIFO est violé sans justification
	 */
	private PolitiqueDocuments resoudrePolitique(Collaborateur demandeur, String typeDocument) {
		if (reglesDocumentsService == null) {
			return PolitiqueDocuments.STANDARD;
		}
		return reglesDocumentsService.resoudre(demandeur, typeDocument);
	}

	private PolitiqueDocuments resoudrePolitiqueAvecVariables(
			UUID demandeurId, String typeDocument, Map<String, Object> variables) {
		if (reglesDocumentsService == null) {
			return PolitiqueDocuments.STANDARD;
		}
		return reglesDocumentsService.resoudreAvecVariables(demandeurId, typeDocument, variables);
	}

	private PolitiqueDocuments resoudrePolitiquePourDemande(UUID id) {
		if (reglesDocumentsService == null) {
			return PolitiqueDocuments.STANDARD;
		}
		record ContexteDemande(UUID demandeurId, String typeDocument, Map<String, Object> variables) {
		}
		ContexteDemande ctx = executerLecture(() -> repository.findByIdAvecDemandeur(id)
				.or(() -> repository.findById(id))
				.map(d -> new ContexteDemande(
						d.getDemandeur() != null ? d.getDemandeur().getId() : null,
						d.getTypeDocument(),
						reglesDocumentsService.materialiserVariables(d.getDemandeur(), d.getTypeDocument())))
				.orElse(null));
		if (ctx == null) {
			return PolitiqueDocuments.STANDARD;
		}
		return reglesDocumentsService.resoudreAvecVariables(ctx.demandeurId(), ctx.typeDocument(), ctx.variables());
	}

	void validerOrdreFifo(DemandeDocumentAdministratifRh demande, String justificationDerogation, Jwt jwt) {
		validerOrdreFifo(demande, justificationDerogation, jwt,
				resoudrePolitique(demande.getDemandeur(), demande.getTypeDocument()));
	}

	void validerOrdreFifo(
			DemandeDocumentAdministratifRh demande,
			String justificationDerogation,
			Jwt jwt,
			PolitiqueDocuments politique) {
		PolitiqueDocuments p = politique != null ? politique : PolitiqueDocuments.STANDARD;

		// Mode LIBRE : aucun blocage FIFO (D-P44).
		if (PolitiqueDocuments.MODE_LIBRE.equals(p.modeFileTraitement())) {
			return;
		}

		// Demande déjà prise en traitement (via prendre-prochaine ou reprise) :
		// elle est la tête de file active — pas de dérogation à re-demander pour clôturer (D-F04).
		if (demande.getStatut() == StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH) {
			return;
		}

		boolean parType = PolitiqueDocuments.PORTEE_PAR_TYPE_DOCUMENT.equals(p.porteeFileFifo());

		// Si le RH tente de traiter une nouvelle demande alors qu'il y en a déjà une en cours, on bloque.
		if (demande.getStatut() == StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE) {
			boolean dejaEnCours = parType
					? repository.existsByTypeDocumentAndStatut(
							demande.getTypeDocument(), StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH)
					: repository.existsByStatut(StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH);
			if (dejaEnCours) {
				throw new IllegalStateException("Vous devez terminer le traitement en cours avant de prendre une nouvelle demande.");
			}
		}

		Optional<DemandeDocumentAdministratifRh> plusAncienne = parType
				? repository.findFirstByTypeDocumentAndStatutOrderByCreeLeAsc(
						demande.getTypeDocument(), StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE)
				: repository.findFirstByStatutOrderByCreeLeAsc(
						StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE);

		// S'il n'y a aucune demande en attente, ou si la demande courante EST la plus ancienne → OK
		if (plusAncienne.isEmpty() || plusAncienne.get().getId().equals(demande.getId())) {
			return;
		}

		// Mode FIFO_STRICT : rejet 409 même si une justification est fournie (D-P44).
		if (PolitiqueDocuments.MODE_FIFO_STRICT.equals(p.modeFileTraitement())) {
			throw ReferentielMetierException.conflict("VIOLATION_FIFO_STRICT",
					"Le traitement doit strictement respecter l'ordre chronologique d'arrivée (FIFO strict).");
		}

		// La demande n'est pas la prochaine dans l'ordre FIFO
		// → une justification est obligatoire (D-F03)
		if (justificationDerogation == null || justificationDerogation.isBlank()) {
			throw new IllegalStateException(MSG_VIOLATION_FIFO);
		}

		// Justification fournie → enregistrer la dérogation
		demande.setJustificationDerogationFifo(justificationDerogation.trim());

		Collaborateur rhActeur = null;
		if (jwt != null) {
			try {
				rhActeur = collaborateurConnecteService.exigerCollaborateur(jwt);
				demande.setDerogationFifoPar(rhActeur.getId());
			} catch (Exception e) {
				log.warn("Impossible d'identifier le RH acteur pour la dérogation FIFO", e);
			}
		}

		log.info("Dérogation FIFO autorisée pour la demande {} — justification : {}",
				demande.getId(), justificationDerogation.trim());

		// Envoi de la notification au DRH (supérieur du RH) si activé par la politique
		if (rhActeur != null && p.notifierDrhSiDerogation()) {
			try {
				notificationPublisher.notifierDerogationFifo(
						rhActeur,
						libelleNotification(demande.getTypeDocument()),
						justificationDerogation.trim(),
						demande.getDemandeur(),
						demande.getId(),
						demande.getNumero()
				);
			} catch (Exception e) {
				log.error("Erreur lors de l'envoi de la notification au DRH pour dérogation FIFO", e);
			}
		}
	}

	// ─── Workflow Steps ──────────────────────────────────────────────────────

	private static List<WorkflowEtapeResponse> etapesDocument(StatutDocumentAdministratifDemandeRh s) {
		List<WorkflowEtapeResponse> list = new ArrayList<>();
		list.add(new WorkflowEtapeResponse("TRANSMISE_RRH", "Demande transmise à la RH (file unique)", true, false));

		boolean fileTerminee = s == StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH
				|| s == StatutDocumentAdministratifDemandeRh.DISPONIBLE
				|| s == StatutDocumentAdministratifDemandeRh.REJETEE
				|| s == StatutDocumentAdministratifDemandeRh.EN_COURS
				|| s == StatutDocumentAdministratifDemandeRh.A_COMPLETER
				|| s == StatutDocumentAdministratifDemandeRh.ANNULEE;
		boolean fileEnCours = s == StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE;
		list.add(new WorkflowEtapeResponse("FILE_ATTENTE",
				"En file d'attente — ordre chronologique (premier arrivé, premier servi)", fileTerminee, fileEnCours));

		boolean traitTerminee = s == StatutDocumentAdministratifDemandeRh.DISPONIBLE
				|| s == StatutDocumentAdministratifDemandeRh.REJETEE
				|| s == StatutDocumentAdministratifDemandeRh.ANNULEE;
		boolean traitEnCours = s == StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH
				|| s == StatutDocumentAdministratifDemandeRh.EN_COURS
				|| s == StatutDocumentAdministratifDemandeRh.A_COMPLETER;
		list.add(new WorkflowEtapeResponse("TRAITEMENT_RH", "Traitement par la RH", traitTerminee, traitEnCours));

		boolean cloture = s == StatutDocumentAdministratifDemandeRh.DISPONIBLE
				|| s == StatutDocumentAdministratifDemandeRh.REJETEE
				|| s == StatutDocumentAdministratifDemandeRh.ANNULEE;
		String libelle = s == StatutDocumentAdministratifDemandeRh.DISPONIBLE ? "Document disponible"
				: s == StatutDocumentAdministratifDemandeRh.REJETEE ? "Demande refusée par la RH"
				: s == StatutDocumentAdministratifDemandeRh.ANNULEE ? "Demande annulée" : "Clôture";
		list.add(new WorkflowEtapeResponse("CLOTURE", libelle, cloture, false));

		return list;
	}

	// ─── Response Mapping ────────────────────────────────────────────────────

	/**
	 * Position dans la file unique (SCRUM-5) : la demande en traitement occupe la tête (rang 1),
	 * les demandes en attente suivent par {@code cree_le}. Null une fois la demande clôturée.
	 */
	private Integer rangDansFile(DemandeDocumentAdministratifRh d) {
		if (d.getStatut() == StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH) {
			return 1;
		}
		if (d.getStatut() == StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE) {
			long enTraitement = repository.countByStatut(StatutDocumentAdministratifDemandeRh.EN_TRAITEMENT_RH);
			long avant = repository.countByStatutAndCreeLeBefore(
					StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE, d.getCreeLe());
			return (int) (enTraitement + avant) + 1;
		}
		return null;
	}

	private DemandeDocumentAdministratifRhResponse toResponse(DemandeDocumentAdministratifRh d) {
		return toResponse(d, PolitiqueDocuments.STANDARD);
	}

	private DemandeDocumentAdministratifRhResponse toResponse(
			DemandeDocumentAdministratifRh d, PolitiqueDocuments politique) {
		PolitiqueDocuments p = politique != null ? politique : PolitiqueDocuments.STANDARD;
		Integer rang = rangDansFile(d);
		// « Prochaine » = selon le mode/portée effectifs (M1, D-P44).
		boolean estProchaineFifo;
		if (d.getStatut() != StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE) {
			estProchaineFifo = false;
		} else if (PolitiqueDocuments.MODE_LIBRE.equals(p.modeFileTraitement())) {
			estProchaineFifo = true;
		} else if (PolitiqueDocuments.PORTEE_PAR_TYPE_DOCUMENT.equals(p.porteeFileFifo())) {
			estProchaineFifo = repository.countByTypeDocumentAndStatutAndCreeLeBefore(
					d.getTypeDocument(), StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE, d.getCreeLe()) == 0;
		} else {
			estProchaineFifo = repository.countByStatutAndCreeLeBefore(
					StatutDocumentAdministratifDemandeRh.EN_ATTENTE_FILE, d.getCreeLe()) == 0;
		}

		boolean enRetard = d.getStatut() != StatutDocumentAdministratifDemandeRh.DISPONIBLE
				&& d.getStatut() != StatutDocumentAdministratifDemandeRh.REJETEE
				&& d.getStatut() != StatutDocumentAdministratifDemandeRh.ANNULEE
				&& Instant.now().isAfter(d.getDateEcheanceTraitement());

		DemandeDocumentAdministratifRhResponse r = new DemandeDocumentAdministratifRhResponse(
				d.getId(),
				d.getDemandeur().getId(),
				d.getTypeDocument(),
				d.getStatut(),
				REGLE_FIFO,
				d.getDelaiSlaHeures(),
				d.getDateEcheanceTraitement(),
				d.getCommentaireDemandeur(),
				d.getCommentaireRh(),
				d.getReferenceLivrable(),
				d.getCreeLe(),
				d.getModifieLe(),
				rang,
				enRetard,
				estProchaineFifo,
				d.getJustificationDerogationFifo(),
				d.getDerogationFifoPar());
		r.setNumero(d.getNumero());
		r.setTypeDocumentLibelle(libelleType(d.getTypeDocument()));
		r.setStatutLibelle(parametreService.libelleOuInconnu("STATUT_DOCUMENT", d.getStatut().name()));
		Collaborateur demandeur = d.getDemandeur();
		r.setDemandeurNom((demandeur.getPrenom() + " " + demandeur.getNom()).trim());
		r.setDemandeurMatricule(demandeur.getMatricule());
		r.setDemandeurUnite(demandeur.getUnite() != null ? demandeur.getUnite().getLibelle() : null);
		r.setWorkflowMode(d.getWorkflowMode());
		r.setWorkflowInstanceId(d.getWorkflowInstanceId());
		r.setEtapeCouranteLibelle(d.getWorkflowEtapeLibelle());
		r.setEcheanceLe(d.getWorkflowEcheanceLe());
		return r;
	}
}
