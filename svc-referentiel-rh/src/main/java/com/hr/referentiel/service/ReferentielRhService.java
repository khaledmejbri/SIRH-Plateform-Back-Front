package com.hr.referentiel.service;

import com.hr.referentiel.config.CacheConfig;
import com.hr.referentiel.domain.ProfilAccesCollaborateur;
import com.hr.referentiel.domain.TypeNoeudOrganisation;
import com.hr.referentiel.dto.*;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.entity.UniteOrganisation;
import com.hr.referentiel.kafka.CollaborateurCompteDemandeEvent;
import com.hr.referentiel.repository.CollaborateurRepository;
import com.hr.referentiel.repository.UniteOrganisationRepository;
import com.hr.referentiel.kafka.CollaborateurCompteDemandePublisher;
import com.hr.referentiel.web.ReferentielMetierException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ReferentielRhService {

	private final UniteOrganisationRepository uniteRepository;
	private final CollaborateurRepository collaborateurRepository;
	private final CollaborateurConnecteService collaborateurConnecteService;
	private final FamilleMetierService familleMetierService;
	private final ObjectProvider<CollaborateurCompteDemandePublisher> collaborateurCompteDemandePublisher;
	private final Clock clock;

	/** Constructeur historique conservé pour les tests existants. */
	public ReferentielRhService(UniteOrganisationRepository uniteRepository,
			CollaborateurRepository collaborateurRepository,
			CollaborateurConnecteService collaborateurConnecteService,
			FamilleMetierService familleMetierService,
			ObjectProvider<CollaborateurCompteDemandePublisher> collaborateurCompteDemandePublisher) {
		this(uniteRepository, collaborateurRepository, collaborateurConnecteService,
				familleMetierService, collaborateurCompteDemandePublisher, Clock.systemUTC());
	}

	@Autowired
	public ReferentielRhService(UniteOrganisationRepository uniteRepository,
			CollaborateurRepository collaborateurRepository,
			CollaborateurConnecteService collaborateurConnecteService,
			FamilleMetierService familleMetierService,
			ObjectProvider<CollaborateurCompteDemandePublisher> collaborateurCompteDemandePublisher,
			Clock clock) {
		this.uniteRepository = uniteRepository;
		this.collaborateurRepository = collaborateurRepository;
		this.collaborateurConnecteService = collaborateurConnecteService;
		this.familleMetierService = familleMetierService;
		this.collaborateurCompteDemandePublisher = collaborateurCompteDemandePublisher;
		this.clock = clock != null ? clock : Clock.systemUTC();
		this.hierarchieTypeRules = new HierarchieTypeRules(uniteRepository);
	}

	private final HierarchieTypeRules hierarchieTypeRules;

	@Cacheable(value = CacheConfig.CACHE_UNITES, key = "T(com.hr.referentiel.config.CacheConfig).cle('liste_actives')")
	@Transactional(readOnly = true)
	public List<UniteResponse> listerUnitesActives() {
		return uniteRepository.findByActifTrueOrderByCodeAsc().stream()
				.map(this::toUniteResponse)
				.collect(Collectors.toList());
	}

	@Cacheable(value = CacheConfig.CACHE_UNITES, key = "T(com.hr.referentiel.config.CacheConfig).cle(#id)")
	@Transactional(readOnly = true)
	public Optional<UniteResponse> obtenirUnite(UUID id) {
		return uniteRepository.findById(id).map(this::toUniteResponse);
	}

	@Transactional
	@CacheEvict(value = CacheConfig.CACHE_UNITES, allEntries = true)
	public UniteResponse creerUnite(UniteCreationRequest req) {
		if (uniteRepository.findByCodeIgnoreCase(req.getCode().trim()).isPresent()) {
			throw new IllegalArgumentException("Ce code d'unité existe déjà : " + req.getCode());
		}
		UniteOrganisation u = new UniteOrganisation();
		u.setCode(req.getCode().trim());
		u.setLibelle(req.getLibelle().trim());
		u.setActif(req.getActif() == null || req.getActif());
		UniteOrganisation parent = null;
		if (req.getParentIdentifiant() != null) {
			parent = uniteRepository.findById(req.getParentIdentifiant())
					.orElseThrow(() -> ReferentielMetierException.notFound("UNITE_INTROUVABLE", "Unité parente introuvable."));
		}
		// D-H04 : sans type → Département à la racine (à rattacher), Service sous un parent
		String saisi = trimToNull(req.getTypeNoeud());
		TypeNoeudOrganisation type = saisi != null ? hierarchieTypeRules.exigerType(saisi)
				: parent == null ? TypeNoeudOrganisation.DEPARTEMENT : TypeNoeudOrganisation.SERVICE;
		u.setParent(hierarchieTypeRules.resoudreParentCreation(type, parent));
		u.setTypeNoeud(type.getLibelle());
		u.setTitrePoste(trimToNull(req.getTitrePoste()));
		return toUniteResponse(uniteRepository.save(u));
	}

	@Transactional
	@CacheEvict(value = CacheConfig.CACHE_UNITES, allEntries = true)
	public Optional<UniteResponse> mettreAJourUnite(UUID id, UniteMiseAJourRequest req) {
		return uniteRepository.findById(id).map(u -> {
			if (req.getLibelle() != null) {
				u.setLibelle(req.getLibelle().trim());
			}
			if (req.getActif() != null) {
				u.setActif(req.getActif());
			}
			if (req.getParentIdentifiant() != null) {
				if (req.getParentIdentifiant().equals(id)) {
					throw new IllegalArgumentException("Une unité ne peut pas être sa propre parente.");
				}
				UniteOrganisation parent = uniteRepository.findById(req.getParentIdentifiant())
						.orElseThrow(() -> ReferentielMetierException.notFound("UNITE_INTROUVABLE", "Unité parente introuvable."));
				hierarchieTypeRules.verifierRattachement(u, parent);
				u.setParent(parent);
			}
			if (req.getTypeNoeud() != null) {
				TypeNoeudOrganisation type = hierarchieTypeRules.exigerType(req.getTypeNoeud());
				hierarchieTypeRules.verifierChangementType(u, type);
				u.setTypeNoeud(type.getLibelle());
			}
			if (req.getTitrePoste() != null) {
				u.setTitrePoste(trimToNull(req.getTitrePoste()));
			}
			return toUniteResponse(uniteRepository.save(u));
		});
	}

	// Spring Cache déballe l'Optional : #result est le CollaborateurResponse (ou null si absent),
	// donc « #result.isEmpty() » levait une SpelEvaluationException (403 vide) dès que la fiche existait.
	@Cacheable(value = CacheConfig.CACHE_COLLABORATEUR_ID, key = "T(com.hr.referentiel.config.CacheConfig).cle(#id)", unless = "#result == null")
	@Transactional(readOnly = true)
	public Optional<CollaborateurResponse> obtenirCollaborateur(UUID id) {
		return collaborateurRepository.findDetailById(id).map(this::toCollaborateurResponse);
	}

	@Transactional(readOnly = true)
	public CollaborateurResponse obtenirMonCollaborateur(org.springframework.security.oauth2.jwt.Jwt jwt) {
		return avecLibelles(toCollaborateurResponse(collaborateurConnecteService.exigerCollaborateur(jwt)));
	}

	/**
	 * D-P04 : valideur d'un pointage manuel = même règle que les demandes M01 (D-H03).
	 */
	@Transactional(readOnly = true)
	public ValideurPointageResponse obtenirMonValideurPointage(org.springframework.security.oauth2.jwt.Jwt jwt) {
		Collaborateur moi = collaborateurConnecteService.exigerCollaborateur(jwt);
		Collaborateur valideur = SuperieurHierarchieRules.resoudreValideurM01(moi);
		return new ValideurPointageResponse(
				moi.getId(),
				moi.getCompteUtilisateurId(),
				nomComplet(moi),
				valideur != null ? valideur.getId() : null,
				valideur != null ? valideur.getCompteUtilisateurId() : null,
				valideur != null ? nomComplet(valideur) : null);
	}

	@Cacheable(value = CacheConfig.CACHE_COLLABORATEUR_MATRICULE, key = "T(com.hr.referentiel.config.CacheConfig).cle(#matricule.toLowerCase())", unless = "#result == null")
	@Transactional(readOnly = true)
	public Optional<CollaborateurResponse> obtenirCollaborateurParMatricule(String matricule) {
		return collaborateurRepository.findDetailByMatricule(matricule.trim())
				.map(this::toCollaborateurResponse);
	}

	@Transactional
	@CacheEvict(value = { CacheConfig.CACHE_COLLABORATEUR_ID, CacheConfig.CACHE_COLLABORATEUR_MATRICULE }, allEntries = true)
	public CollaborateurResponse creerCollaborateur(CollaborateurCreationRequest req) {
		if (collaborateurRepository.existsByMatriculeIgnoreCase(req.getMatricule().trim())) {
			throw ReferentielMetierException.conflict(
					"MATRICULE_EXISTANT", com.hr.referentiel.web.ReferentielExceptionHandler.MESSAGE_MATRICULE_EXISTANT);
		}
		UniteOrganisation unite = uniteRepository.findById(req.getUniteIdentifiant())
				.orElseThrow(() -> ReferentielMetierException.notFound("UNITE_INTROUVABLE", "Unité introuvable."));
		Collaborateur c = new Collaborateur();
		c.setMatricule(req.getMatricule().trim());
		c.setPrenom(req.getPrenom().trim());
		c.setNom(req.getNom().trim());
		c.setCourrielProfessionnel(req.getCourrielProfessionnel() != null
				? req.getCourrielProfessionnel().trim()
				: null);
		c.setPosteLibelle(trimToNull(req.getPosteLibelle()));
		c.setFonction(trimToNull(req.getFonction()));
		c.setQualificationAffectation(trimToNull(req.getQualificationAffectation()));
		c.setQualite(trimToNull(req.getQualite()));
		c.setAffectation(trimToNull(req.getAffectation()));
		c.setDepartementLibelle(trimToNull(req.getDepartementLibelle()));
		c.setDateRecrutement(req.getDateRecrutement());
		c.setStatut(req.getStatut().trim());
		ProfilAccesCollaborateur profil = parseProfilAcces(req.getProfilAcces());
		c.setProfilAcces(profil.name());
		appliquerProfilMetier(c, req.getFamilleMetierCode(), req.getNiveauSeniorite(), false);
		c.setUnite(unite);
		// H3-T1 / H3-R05 : superieur dérivé du manager du nœud ; saisie manuelle ignorée
		c.setSuperieur(SuperieurHierarchieRules.resoudreSuperieurFiche(c, unite));

		final boolean liaisonManuelleCompte = req.getCompteUtilisateurId() != null;
		if (liaisonManuelleCompte) {
			if (req.getMotDePasseInitial() != null && !req.getMotDePasseInitial().isBlank()) {
				throw new IllegalArgumentException(
						"Ne pas envoyer mot_de_passe_initial lorsque compte_utilisateur_id est renseigné.");
			}
			c.setCompteUtilisateurId(req.getCompteUtilisateurId());
		} else {
			c.setCompteUtilisateurId(null);
		}

		Collaborateur saved = collaborateurRepository.save(c);

		if (!liaisonManuelleCompte) {
			CollaborateurCompteDemandeEvent event = new CollaborateurCompteDemandeEvent(
					saved.getId(),
					saved.getMatricule(),
					saved.getCourrielProfessionnel(),
					saved.getPrenom(),
					saved.getNom(),
					profil.name(),
					null,
					CollaborateurCompteDemandeEvent.OPERATION_CREATION,
					null,
					true);
			registerKafkaCompteDemandeAfterCommit(saved.getId().toString(), event);
		}

		return avecLibelles(toCollaborateurResponse(saved));
	}

	/**
	 * Ajoute les libellés courants de la famille et du niveau à une réponse (D-R02.c, ADR-UAT-lot3 § 4) : appelé
	 * APRÈS le cache de 5 min des fiches, qui ne contient que des codes ; un renommage est ainsi visible en 30 s.
	 */
	public CollaborateurResponse avecLibelles(CollaborateurResponse r) {
		return r.avecLibelles(familleMetierService.libelleOuNull(r.getFamilleMetierCode()),
				familleMetierService.libelleNiveauOuNull(r.getNiveauSeniorite()));
	}

	/** Réponse complète (libellés famille et niveau) d'une fiche : liste filtrée et export (ADR partie 2, V5 et V6). */
	public CollaborateurResponse versReponse(Collaborateur c) {
		return avecLibelles(toCollaborateurResponse(c));
	}

	private void registerKafkaCompteDemandeAfterCommit(String key, CollaborateurCompteDemandeEvent event) {
		CollaborateurCompteDemandePublisher publisher = collaborateurCompteDemandePublisher.getIfAvailable();
		if (publisher == null) {
			throw new IllegalStateException(
					"Kafka n'est pas configuré (spring.kafka.bootstrap-servers) : impossible de demander la création du compte identité.");
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				publisher.publishAsyncAfterCommit(key, event);
			}
		});
	}

	private static ProfilAccesCollaborateur parseProfilAcces(String raw) {
		return ProfilAccesCollaborateur.parse(raw);
	}

	@Transactional
	@CacheEvict(value = { CacheConfig.CACHE_COLLABORATEUR_ID, CacheConfig.CACHE_COLLABORATEUR_MATRICULE }, allEntries = true)
	public Optional<CollaborateurResponse> mettreAJourCollaborateur(UUID id, CollaborateurMiseAJourRequest req) {
		return collaborateurRepository.findById(id).map(c -> {
			String profilAvant = c.getProfilAcces();
			if (req.getPrenom() != null) {
				c.setPrenom(req.getPrenom().trim());
			}
			if (req.getNom() != null) {
				c.setNom(req.getNom().trim());
			}
			if (req.getCourrielProfessionnel() != null) {
				c.setCourrielProfessionnel(req.getCourrielProfessionnel().trim());
			}
			if (req.getPosteLibelle() != null) {
				c.setPosteLibelle(trimToNull(req.getPosteLibelle()));
			}
			if (req.getFonction() != null) {
				c.setFonction(trimToNull(req.getFonction()));
			}
			if (req.getQualificationAffectation() != null) {
				c.setQualificationAffectation(trimToNull(req.getQualificationAffectation()));
			}
			if (req.getQualite() != null) {
				c.setQualite(trimToNull(req.getQualite()));
			}
			if (req.getAffectation() != null) {
				c.setAffectation(trimToNull(req.getAffectation()));
			}
			if (req.getDepartementLibelle() != null) {
				c.setDepartementLibelle(trimToNull(req.getDepartementLibelle()));
			}
			if (req.getDateRecrutement() != null) {
				c.setDateRecrutement(req.getDateRecrutement());
			}
			if (req.getStatut() != null) {
				c.setStatut(req.getStatut().trim());
			}
			if (req.getProfilAcces() != null && !req.getProfilAcces().isBlank()) {
				c.setProfilAcces(parseProfilAcces(req.getProfilAcces()).name());
			}
			if (req.getFamilleMetierCode() != null || req.getNiveauSeniorite() != null) {
				appliquerProfilMetier(c, req.getFamilleMetierCode(), req.getNiveauSeniorite(), true);
			}
			if (req.getUniteIdentifiant() != null) {
				UniteOrganisation unite = uniteRepository.findById(req.getUniteIdentifiant())
						.orElseThrow(() -> ReferentielMetierException.notFound("UNITE_INTROUVABLE", "Unité introuvable."));
				c.setUnite(unite);
			}
			// H3-T2 / H3-R05 : toujours dériver ; ignore superieur_identifiant divergent
			if (c.getUnite() != null) {
				Collaborateur cible = SuperieurHierarchieRules.resoudreSuperieurFiche(c, c.getUnite());
				SuperieurHierarchieRules.appliquerSiChange(c, cible);
			}
			if (req.getCompteUtilisateurId() != null) {
				c.setCompteUtilisateurId(req.getCompteUtilisateurId());
			}
			Collaborateur saved = collaborateurRepository.save(c);
			publierMajRolesSiProfilChange(saved, profilAvant);
			return avecLibelles(toCollaborateurResponse(saved));
		});
	}

	/**
	 * Resynchronise les rôles JWT si {@code profil_acces} a réellement changé et qu'un compte
	 * est déjà lié. Fiche sans compte : no-op. Même profil : pas d'événement Kafka.
	 */
	private void publierMajRolesSiProfilChange(Collaborateur saved, String profilAvant) {
		if (saved.getCompteUtilisateurId() == null) {
			return;
		}
		if (Objects.equals(profilAvant, saved.getProfilAcces())) {
			return;
		}
		CollaborateurCompteDemandeEvent event = new CollaborateurCompteDemandeEvent(
				saved.getId(),
				saved.getMatricule(),
				saved.getCourrielProfessionnel(),
				saved.getPrenom(),
				saved.getNom(),
				saved.getProfilAcces(),
				null,
				CollaborateurCompteDemandeEvent.OPERATION_MAJ_ROLES,
				saved.getCompteUtilisateurId());
		registerKafkaCompteDemandeAfterCommit(saved.getId().toString(), event);
	}

	/**
	 * Population ACTIF pour activation campagne M07 (E4) — snapshot matching serveur.
	 * Précharge toutes les unités en une seule requête afin d'éviter tout N+1 (B4 / D-P45).
	 */
	@Transactional(readOnly = true)
	public List<CollaborateurEvaluationSnapshotResponse> listerActifsPourEvaluation() {
		List<UniteOrganisation> toutesUnites = uniteRepository.findAll();
		Map<UUID, UniteOrganisation> unitesParId = indexerUnites(toutesUnites);
		Set<UUID> managersActifs = extraireManagersActifs(toutesUnites);
		LocalDate aujourdhui = LocalDate.now(clock.withZone(FormatJours.TUNIS));
		return collaborateurRepository.findAllActifsWithUnite().stream()
				.map(c -> {
					Collaborateur sup = c.getSuperieur();
					UniteOrganisation u = resoudreUnite(c.getUnite(), unitesParId);
					String direction = VariablesReglesCollaborateur.libelleDuType(
							u, TypeNoeudOrganisation.DIRECTION, unitesParId);
					String departement = departementDe(c, u, unitesParId);
					String service = VariablesReglesCollaborateur.libelleDuType(
							u, TypeNoeudOrganisation.SERVICE, unitesParId);
					Long anciennete = VariablesReglesCollaborateur.calculerAncienneteMois(
							c.getDateRecrutement(), aujourdhui);
					boolean estManager = c.getId() != null && managersActifs.contains(c.getId());
					return new CollaborateurEvaluationSnapshotResponse(
							c.getId(),
							c.getStatut(),
							c.getFamilleMetierCode(),
							c.getNiveauSeniorite(),
							sup != null ? sup.getId() : null,
							c.getProfilAcces(),
							c.getCompteUtilisateurId(),
							nomComplet(c),
							c.getPosteLibelle(),
							sup != null ? sup.getCompteUtilisateurId() : null,
							sup != null ? nomComplet(sup) : null,
							familleMetierService.libelleOuNull(c.getFamilleMetierCode()),
							familleMetierService.libelleNiveauOuNull(c.getNiveauSeniorite()),
							direction,
							departement,
							service,
							VariablesReglesCollaborateur.canoniserTypeNoeud(u),
							anciennete != null ? anciennete.intValue() : null,
							estManager);
				})
				.toList();
	}

	/**
	 * Fiche d'un collaborateur pour le snapshot d'une alerte d'écart M07 (appel interne, sans cache).
	 * Enrichie des 9 attributs collaborateur attendus par {@code svc-evaluation} (B5 / D-P45).
	 */
	@Transactional(readOnly = true)
	public Optional<FicheEvaluationResponse> obtenirFicheEvaluation(UUID ficheId) {
		return collaborateurRepository.findDetailById(ficheId).map(c -> {
			List<UniteOrganisation> toutesUnites = uniteRepository.findAll();
			Map<UUID, UniteOrganisation> unitesParId = indexerUnites(toutesUnites);
			Set<UUID> managersActifs = extraireManagersActifs(toutesUnites);
			LocalDate aujourdhui = LocalDate.now(clock.withZone(FormatJours.TUNIS));
			UniteOrganisation u = resoudreUnite(c.getUnite(), unitesParId);
			String direction = VariablesReglesCollaborateur.libelleDuType(
					u, TypeNoeudOrganisation.DIRECTION, unitesParId);
			String departement = departementDe(c, u, unitesParId);
			String service = VariablesReglesCollaborateur.libelleDuType(
					u, TypeNoeudOrganisation.SERVICE, unitesParId);
			Long anciennete = VariablesReglesCollaborateur.calculerAncienneteMois(
					c.getDateRecrutement(), aujourdhui);
			boolean estManager = c.getId() != null && managersActifs.contains(c.getId());
			return new FicheEvaluationResponse(
					c.getId(),
					c.getCompteUtilisateurId(),
					c.getMatricule(),
					nomComplet(c),
					c.getUnite() != null ? c.getUnite().getId() : null,
					c.getUnite() != null ? c.getUnite().getLibelle() : null,
					c.getStatut(),
					c.getFamilleMetierCode(),
					c.getNiveauSeniorite(),
					direction,
					departement,
					service,
					c.getProfilAcces(),
					VariablesReglesCollaborateur.canoniserTypeNoeud(u),
					anciennete != null ? anciennete.intValue() : null,
					estManager);
		});
	}

	private static Map<UUID, UniteOrganisation> indexerUnites(List<UniteOrganisation> toutesUnites) {
		if (toutesUnites == null || toutesUnites.isEmpty()) {
			return Map.of();
		}
		Map<UUID, UniteOrganisation> parId = new HashMap<>(toutesUnites.size() * 2);
		for (UniteOrganisation u : toutesUnites) {
			if (u != null && u.getId() != null) {
				parId.put(u.getId(), u);
			}
		}
		return parId;
	}

	private static Set<UUID> extraireManagersActifs(List<UniteOrganisation> toutesUnites) {
		if (toutesUnites == null || toutesUnites.isEmpty()) {
			return Set.of();
		}
		Set<UUID> ids = new HashSet<>();
		for (UniteOrganisation u : toutesUnites) {
			if (u != null && u.isActif() && u.getManager() != null && u.getManager().getId() != null) {
				ids.add(u.getManager().getId());
			}
		}
		return ids;
	}

	private static UniteOrganisation resoudreUnite(
			UniteOrganisation brute,
			Map<UUID, UniteOrganisation> unitesParId) {
		if (brute == null || brute.getId() == null) {
			return brute;
		}
		return unitesParId.getOrDefault(brute.getId(), brute);
	}

	private static String departementDe(
			Collaborateur c,
			UniteOrganisation u,
			Map<UUID, UniteOrganisation> unitesParId) {
		String departement = VariablesReglesCollaborateur.libelleDuType(
				u, TypeNoeudOrganisation.DEPARTEMENT, unitesParId);
		if (departement == null && c.getDepartementLibelle() != null && !c.getDepartementLibelle().isBlank()) {
			return c.getDepartementLibelle();
		}
		return departement;
	}

	private static String nomComplet(Collaborateur c) {
		String complet = ((c.getPrenom() != null ? c.getPrenom() : "") + " "
				+ (c.getNom() != null ? c.getNom() : "")).trim();
		return complet.isEmpty() ? null : complet;
	}

	/**
	 * @param partialUpdate si true, null = ne pas toucher ; blank string = effacer
	 *
	 * <p>Famille et niveau doivent exister et être actifs, sauf s'ils sont déjà portés par la fiche (D-R07 : une valeur
	 * désactivée reste valable pour les fiches qui la portent, un formulaire qui renvoie la valeur inchangée n'échoue
	 * pas). La valeur retenue pose la marque « déjà utilisée » du paramètre.
	 */
	private void appliquerProfilMetier(Collaborateur c, String familleCode, String niveauRaw, boolean partialUpdate) {
		if (familleCode != null) {
			String trimmed = familleCode.trim();
			if (trimmed.isEmpty()) {
				c.setFamilleMetierCode(null);
			} else if (!trimmed.equalsIgnoreCase(c.getFamilleMetierCode())) {
				c.setFamilleMetierCode(familleMetierService.exigerActive(trimmed));
			}
		} else if (!partialUpdate) {
			c.setFamilleMetierCode(null);
		}

		if (niveauRaw != null) {
			String trimmed = niveauRaw.trim();
			if (trimmed.isEmpty()) {
				c.setNiveauSeniorite(null);
			} else if (!trimmed.equalsIgnoreCase(c.getNiveauSeniorite())) {
				c.setNiveauSeniorite(familleMetierService.exigerNiveauActif(trimmed));
			}
		} else if (!partialUpdate) {
			c.setNiveauSeniorite(null);
		}
	}

	private UniteResponse toUniteResponse(UniteOrganisation u) {
		String type = u.getTypeNoeud();
		if (type == null || type.isBlank()) {
			type = u.getParent() == null ? "Département" : "Unité";
		}
		return new UniteResponse(
				u.getId(),
				u.getCode(),
				u.getLibelle(),
				u.getParent() != null ? u.getParent().getId() : null,
				type,
				u.getTitrePoste(),
				u.isActif(),
				u.getCreeLe(),
				u.getModifieLe());
	}

	private CollaborateurResponse toCollaborateurResponse(Collaborateur c) {
		CollaborateurResponse r = new CollaborateurResponse();
		r.setIdentifiant(c.getId());
		r.setMatricule(c.getMatricule());
		r.setPrenom(c.getPrenom());
		r.setNom(c.getNom());
		r.setCourrielProfessionnel(c.getCourrielProfessionnel());
		r.setPosteLibelle(c.getPosteLibelle());
		r.setFonction(c.getFonction());
		r.setQualificationAffectation(c.getQualificationAffectation());
		r.setQualite(c.getQualite());
		r.setAffectation(c.getAffectation());
		r.setDepartementLibelle(c.getDepartementLibelle());
		r.setDateRecrutement(c.getDateRecrutement());
		r.setStatut(c.getStatut());
		r.setUnite(toUniteResponse(c.getUnite()));
		r.setSuperieurIdentifiant(c.getSuperieur() != null ? c.getSuperieur().getId() : null);
		r.setCompteUtilisateurId(c.getCompteUtilisateurId());
		r.setProfilAcces(c.getProfilAcces());
		r.setFamilleMetierCode(c.getFamilleMetierCode());
		r.setNiveauSeniorite(c.getNiveauSeniorite());
		r.setCreeLe(c.getCreeLe());
		r.setModifieLe(c.getModifieLe());
		return r;
	}

	private static String trimToNull(String s) {
		if (s == null) {
			return null;
		}
		String t = s.trim();
		return t.isEmpty() ? null : t;
	}
}
