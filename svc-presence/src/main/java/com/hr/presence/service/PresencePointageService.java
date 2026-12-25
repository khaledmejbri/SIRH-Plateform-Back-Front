package com.hr.presence.service;

import com.hr.commun.societe.SocieteContexte;
import com.hr.presence.client.ReferentielClient;
import com.hr.presence.config.PresenceProperties;
import com.hr.presence.domain.ModeQr;
import com.hr.presence.domain.PointageStatut;
import com.hr.presence.domain.PointageType;
import com.hr.presence.domain.QrCredentialStatut;
import com.hr.presence.domain.VerificationFaciale;
import com.hr.presence.dto.CreatePointageRequest;
import com.hr.presence.dto.PageResponse;
import com.hr.presence.dto.PointageResponse;
import com.hr.presence.entity.PresencePointage;
import com.hr.presence.entity.PresenceQrCredential;
import com.hr.presence.entity.PresenceSite;
import com.hr.presence.repository.PresencePointageRepository;
import com.hr.presence.repository.PresenceQrCredentialRepository;
import com.hr.presence.repository.PresenceSiteRepository;
import com.hr.presence.web.PresenceMetierException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class PresencePointageService {

	private static final Logger log = LoggerFactory.getLogger(PresencePointageService.class);

	private final PresencePointageRepository pointageRepository;
	private final PresenceSiteRepository siteRepository;
	private final PresenceQrCredentialRepository qrRepository;
	private final QrTokenService qrTokenService;
	private final HaversineService haversineService;
	private final PresenceProperties properties;
	private final PresenceQrService qrService;
	private final QrDynamiqueService qrDynamiqueService;
	private final VerificationFacialePointageService verificationFaciale;
	private final FenetreHoraireService fenetreHoraire;
	private final ReferentielClient referentielClient;
	private final AlerteEchecsPointageService alerteEchecs;
	private final PresenceParametresService parametres;
	private final EligibiliteManuelLecture eligibiliteManuel;
	private final Clock clock;
	private final ApplicationEventPublisher applicationEventPublisher;

	/** QR résolu : site et credential statique (null pour une borne écran), ou rejet déjà enregistré. */
	private record QrResolu(PresenceSite site, UUID credentialId, PointageResponse rejet) {
		static QrResolu rejete(PointageResponse rejet) {
			return new QrResolu(null, null, rejet);
		}
	}

	public PresencePointageService(
			PresencePointageRepository pointageRepository,
			PresenceSiteRepository siteRepository,
			PresenceQrCredentialRepository qrRepository,
			QrTokenService qrTokenService,
			HaversineService haversineService,
			PresenceProperties properties,
			PresenceQrService qrService,
			QrDynamiqueService qrDynamiqueService,
			VerificationFacialePointageService verificationFaciale,
			FenetreHoraireService fenetreHoraire,
			ReferentielClient referentielClient,
			AlerteEchecsPointageService alerteEchecs,
			PresenceParametresService parametres,
			EligibiliteManuelLecture eligibiliteManuel,
			Clock clock) {
		this(pointageRepository, siteRepository, qrRepository, qrTokenService, haversineService, properties,
				qrService, qrDynamiqueService, verificationFaciale, fenetreHoraire, referentielClient,
				alerteEchecs, parametres, eligibiliteManuel, clock, null);
	}

	@Autowired
	public PresencePointageService(
			PresencePointageRepository pointageRepository,
			PresenceSiteRepository siteRepository,
			PresenceQrCredentialRepository qrRepository,
			QrTokenService qrTokenService,
			HaversineService haversineService,
			PresenceProperties properties,
			PresenceQrService qrService,
			QrDynamiqueService qrDynamiqueService,
			VerificationFacialePointageService verificationFaciale,
			FenetreHoraireService fenetreHoraire,
			ReferentielClient referentielClient,
			AlerteEchecsPointageService alerteEchecs,
			PresenceParametresService parametres,
			EligibiliteManuelLecture eligibiliteManuel,
			Clock clock,
			ApplicationEventPublisher applicationEventPublisher) {
		this.pointageRepository = pointageRepository;
		this.siteRepository = siteRepository;
		this.qrRepository = qrRepository;
		this.qrTokenService = qrTokenService;
		this.haversineService = haversineService;
		this.properties = properties;
		this.qrService = qrService;
		this.qrDynamiqueService = qrDynamiqueService;
		this.verificationFaciale = verificationFaciale;
		this.fenetreHoraire = fenetreHoraire;
		this.referentielClient = referentielClient;
		this.alerteEchecs = alerteEchecs;
		this.parametres = parametres;
		this.eligibiliteManuel = eligibiliteManuel;
		this.clock = clock;
		this.applicationEventPublisher = applicationEventPublisher;
	}

	@Transactional
	public PointageResponse pointer(String collaborateurDemande, CreatePointageRequest request) {
		Instant serverTs = clock.instant();
		// Étape visage, premier temps (D-P08.a) : preuve mal formée (400), identité (403) ; puis rejeu d'idempotence, puis blocage (409).
		// Rien n'est persisté ni compté ; sans contrôle exigé (INACTIVE, ou avant la date), aucun effet.
		VerificationFacialePointageService.Preparation visage =
				verificationFaciale.preparer(collaborateurDemande, request, serverTs);
		String collaborateurId = visage.collaborateurId();

		if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank()) {
			Optional<PresencePointage> existing = pointageRepository
					.findByCollaborateurIdAndIdempotencyKey(collaborateurId, request.idempotencyKey().trim());
			if (existing.isPresent()) {
				return avecManuel(existing.get(), toResponse(existing.get()));
			}
		}
		// Blocage en cours : 409 avant tout QR / GPS, mais après identité et rejeu d'idempotence.
		verificationFaciale.controlerBlocage(visage, serverTs);

		PointageType type = parseType(request.type());

		QrResolu qr = QrDynamiqueService.estDynamique(request.qrToken())
				? resoudreQrDynamique(collaborateurId, type, request, serverTs)
				: resoudreQrStatique(collaborateurId, type, request, serverTs);
		if (qr.rejet() != null) {
			return qr.rejet();
		}
		PresenceSite site = qr.site();
		UUID credentialId = qr.credentialId();

		if (!site.hasEmplacement()) {
			return persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_EMPLACEMENT_ABSENT, "Emplacement GPS du site non configuré",
					site.getId(), credentialId, null);
		}
		return verifierPosition(collaborateurId, type, request, serverTs, site, credentialId, visage);
	}

	/** Borne écran (D-P05) : signature, borne non remplacée, fenêtre de 30 s ± 1. */
	private QrResolu resoudreQrDynamique(
			String collaborateurId, PointageType type, CreatePointageRequest request, Instant serverTs) {
		QrDynamiqueService.Resultat r = qrDynamiqueService.verifier(request.qrToken(), serverTs);
		if (r.verdict() == QrDynamiqueService.Verdict.INVALIDE) {
			return QrResolu.rejete(persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_QR_INVALIDE, "Jeton QR invalide ou signature incorrecte", null, null, null));
		}
		PresenceSite site = siteRepository.findById(r.siteId()).orElse(null);
		if (site == null || !site.isActif()) {
			return QrResolu.rejete(persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_SITE_INACTIF, "Site de pointage inactif ou introuvable", r.siteId(), null, null));
		}
		if (site.getModeQr() != ModeQr.ECRAN || site.getBorneJetonHash() == null
				|| site.getBorneVersion() != r.borneVersion()) {
			return QrResolu.rejete(persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_QR_REVOQUE, "Cette borne a été remplacée ou désactivée par les RH",
					site.getId(), null, null));
		}
		if (r.verdict() == QrDynamiqueService.Verdict.EXPIRE) {
			return QrResolu.rejete(persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_QR_EXPIRE,
					"QR de la borne expiré : scannez le QR actuellement affiché à l'écran",
					site.getId(), null, null));
		}
		return new QrResolu(site, null, null);
	}

	/** QR papier statique 90 j (vague Must) ; refusé sur un site équipé d'une borne écran (D-P05). */
	private QrResolu resoudreQrStatique(
			String collaborateurId, PointageType type, CreatePointageRequest request, Instant serverTs) {
		Optional<QrTokenService.QrClaims> claimsOpt = qrTokenService.parseAndVerify(request.qrToken());
		if (claimsOpt.isEmpty()) {
			return QrResolu.rejete(persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_QR_INVALIDE, "Jeton QR invalide ou signature incorrecte",
					null, null, null));
		}

		QrTokenService.QrClaims claims = claimsOpt.get();
		Optional<PresenceQrCredential> credOpt = qrRepository.findByJti(claims.jti());
		if (credOpt.isEmpty()) {
			return QrResolu.rejete(persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_QR_INVALIDE, "Credential QR inconnu",
					claims.siteId(), null, null));
		}

		PresenceQrCredential credential = credOpt.get();
		qrService.expireIfNeeded(credential);

		if (credential.getStatut() == QrCredentialStatut.REVOQUE) {
			return QrResolu.rejete(persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_QR_REVOQUE, "Ce code QR a été révoqué",
					claims.siteId(), credential.getId(), null));
		}
		if (credential.getStatut() == QrCredentialStatut.EXPIRE
				|| claims.exp().isBefore(serverTs)
				|| credential.getValidUntil().isBefore(serverTs)) {
			if (credential.getStatut() == QrCredentialStatut.ACTIF) {
				credential.setStatut(QrCredentialStatut.EXPIRE);
				qrRepository.save(credential);
			}
			return QrResolu.rejete(persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_QR_EXPIRE, "Ce code QR a expiré",
					claims.siteId(), credential.getId(), null));
		}
		if (credential.getStatut() != QrCredentialStatut.ACTIF
				|| credential.getQrVersion() != claims.qrVersion()
				|| !credential.getSite().getId().equals(claims.siteId())) {
			return QrResolu.rejete(persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_QR_INVALIDE, "Credential QR non actif pour ce site",
					claims.siteId(), credential.getId(), null));
		}

		PresenceSite site = siteRepository.findById(claims.siteId())
				.orElse(null);
		if (site == null || !site.isActif()) {
			return QrResolu.rejete(persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_SITE_INACTIF, "Site de pointage inactif ou introuvable",
					claims.siteId(), credential.getId(), null));
		}
		if (site.getModeQr() == ModeQr.ECRAN) {
			return QrResolu.rejete(persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_QR_INVALIDE,
					"Ce site utilise une borne écran : scannez le QR affiché à l'écran",
					site.getId(), credential.getId(), null));
		}
		return new QrResolu(site, credential.getId(), null);
	}

	/** Règles GPS D-P01 / D-P37 / D-P38 (hybride extérieur strict + intérieur tolérant et borne écran 30 s). */
	private PointageResponse verifierPosition(String collaborateurId, PointageType type, CreatePointageRequest request,
			Instant serverTs, PresenceSite site, UUID credentialId,
			VerificationFacialePointageService.Preparation visage) {

		if (Boolean.TRUE.equals(request.positionSimulee())) {
			log.warn("Position simulée détectée collab={} siteId={} device={}",
					collaborateurId, site.getId(), request.deviceId());
			return persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_POSITION_SIMULEE,
					"Position GPS simulée détectée : désactivez toute application de localisation fictive",
					site.getId(), credentialId, null);
		}

		int rayon = site.getRayonMetres() > 0
				? site.getRayonMetres()
				: properties.getGeofence().defaultRadius(site.getTypeLieu());

		boolean estInterieur = site.getTypeLieu() == com.hr.presence.domain.TypeLieu.INTERIEUR;
		boolean estBorneInterieur = estInterieur && site.getModeQr() == ModeQr.ECRAN;

		// D-P01 / D-P37 : EXTERIEUR reste strict (précision ≤ rayon).
		// D-P38 : INTERIEUR tolère la précision Wi-Fi / Fused jusqu'à max(rayon, maxAccuracyInterieurMetres) (défaut 100 m).
		double precisionMax = estInterieur
				? Math.min(Math.max(rayon, properties.getGeofence().getMaxAccuracyInterieurMetres()),
						properties.getGeofence().getMaxAccuracyMetres())
				: Math.min(rayon, properties.getGeofence().getMaxAccuracyMetres());

		boolean coordsValides = request.latitude() != null && request.longitude() != null
				&& Double.isFinite(request.latitude()) && Double.isFinite(request.longitude());
		boolean precisionValide = request.accuracyMetres() != null && Double.isFinite(request.accuracyMetres())
				&& request.accuracyMetres() >= 0 && request.accuracyMetres() <= precisionMax;

		Double distance = null;
		if (!coordsValides) {
			if (!estBorneInterieur) {
				return persistRejet(collaborateurId, type, request, serverTs,
						PointageStatut.REJETE_PRECISION_GPS,
						"Position GPS invalide, activez la localisation et réessayez",
						site.getId(), credentialId, null);
			}
			// D-P38 : borne écran dynamique 30 s en intérieur acceptée même si le signal GPS est bloqué.
			log.info("Pointage borne écran intérieur sans signal GPS collab={} siteId={}", collaborateurId, site.getId());
		} else if (!precisionValide) {
			if (!estBorneInterieur) {
				String detail = request.accuracyMetres() == null || !Double.isFinite(request.accuracyMetres())
						? "précision non fournie"
						: (request.accuracyMetres() < 0
								? "précision invalide"
								: String.format(Locale.FRANCE, "±%.0f m > %.0f m", request.accuracyMetres(), precisionMax));
				return persistRejet(collaborateurId, type, request, serverTs,
						PointageStatut.REJETE_PRECISION_GPS,
						"Signal GPS trop faible (" + detail + "), rapprochez-vous d'une fenêtre ou passez à découvert et réessayez",
						site.getId(), credentialId, null);
			}
			// D-P38 : borne écran dynamique 30 s en intérieur acceptée malgré une précision indoor faible.
			log.info("Pointage borne écran intérieur avec précision GPS faible ({}) collab={} siteId={}",
					request.accuracyMetres(), collaborateurId, site.getId());
		} else {
			distance = haversineService.distanceMetres(
					site.getLatitude(), site.getLongitude(),
					request.latitude(), request.longitude());

			// D-P42 : compensation d'incertitude combinée strictement bornée (distance brute toujours persistée).
			double marge = haversineService.calculerMargeIncertitude(
					request.accuracyMetres(), site.getPrecisionAncrageMetres(), rayon,
					site.getTypeLieu(), estBorneInterieur, properties.getGeofence());
			double distanceEffective = haversineService.distanceEffective(distance, marge);
			double rayonEffectif = estBorneInterieur
					? Math.max(rayon, properties.getGeofence().getSeuilAntiFraudeBorneInterieurMetres())
					: rayon;
			double ancrageLog = (site.getPrecisionAncrageMetres() != null
					&& Double.isFinite(site.getPrecisionAncrageMetres())
					&& site.getPrecisionAncrageMetres() > 0)
					? site.getPrecisionAncrageMetres()
					: (estInterieur ? properties.getGeofence().getPrecisionAncrageDefautInterieurMetres() : 0.0);

			if (distanceEffective > rayonEffectif) {
				int seuilTropLoin = Math.max(rayon, properties.getGeofence().getSeuilTropLoinMetres());
				boolean tropLoin = distanceEffective > seuilTropLoin;
				String dist = LibellesPresence.distanceLisible(distance);
				String motif = tropLoin
						? "Vous êtes trop loin du point de pointage (" + dist + " pour une zone de " + rayon + " m)."
						: "Vous êtes hors du périmètre de pointage (" + dist + " pour une zone de " + rayon
								+ " m). Rapprochez-vous du point de pointage et réessayez.";
				log.info("Refus hors zone (D-P42) collab={} siteId={} distBrute={} acc={} ancrage={} marge={} distEff={} rayonEffectif={} typeLieu={} modeQr={}",
						collaborateurId, site.getId(), distance, request.accuracyMetres(), ancrageLog,
						marge, distanceEffective, rayonEffectif, site.getTypeLieu(), site.getModeQr());
				PresencePointage saved = persistRejetEntity(collaborateurId, type, request, serverTs,
						PointageStatut.REJETE_HORS_ZONE, motif, site.getId(), credentialId, distance);
				if (tropLoin) {
					alerteEchecs.apresRefusTropLoin(saved, site, rayon, seuilTropLoin);
				}
				return avecManuel(saved, toResponse(saved));
			}
			if (distance > rayon) {
				log.info("Compensation incertitude GPS (D-P42) collab={} siteId={} distBrute={} acc={} ancrage={} marge={} distEff={} rayon={} typeLieu={} modeQr={}",
						collaborateurId, site.getId(), distance, request.accuracyMetres(), ancrageLog,
						marge, distanceEffective, rayon, site.getTypeLieu(), site.getModeQr());
			}
		}

		// Horaire du site (D-P12.b) : après le GPS, avant le visage. Rejet neutre : ni étape visage, ni compteur D-P10.a.
		// Heure du serveur uniquement ; un site sans horaire garde le comportement antérieur (D-P11.b).
		FenetreHoraireService.Resultat horaire = fenetreHoraire.evaluer(site, collaborateurId, serverTs, type);
		if (horaire instanceof FenetreHoraireService.HorsFenetre horsFenetre) {
			return persistRejet(collaborateurId, type, request, serverTs,
					PointageStatut.REJETE_HORS_HORAIRE, horsFenetre.message(),
					site.getId(), credentialId, distance);
		}

		// Étape visage, second temps : QR, GPS et horaire sont valides, la table de décision tranche (D-P08, D-P10).
		VerificationFacialePointageService.Decision decision = verificationFaciale.decider(visage, request, serverTs);
		PresencePointage pointage = basePointage(collaborateurId, type, request, serverTs);
		pointage.setSiteId(site.getId());
		pointage.setQrCredentialId(credentialId);
		pointage.setStatut(PointageStatut.VALIDE);
		pointage.setDistanceMetres(distance);
		decision.appliquerA(pointage);
		if (horaire instanceof FenetreHoraireService.DansFenetre dansFenetre) {
			pointage.setJournee(dansFenetre.journee());
			pointage.setHoraireDebutTs(dansFenetre.horaireDebut());
			pointage.setHoraireFinTs(dansFenetre.horaireFin());
		}
		PresencePointage saved = pointageRepository.save(pointage);
		if (saved.getStatut() == PointageStatut.VALIDE && applicationEventPublisher != null) {
			applicationEventPublisher.publishEvent(new PointageValideCreeEvent(
					saved.getId(),
					saved.getCollaborateurId(),
					saved.getType(),
					saved.getServerTs(),
					site.getId(),
					site.getLibelle(),
					extraireSocieteCourante()
			));
		}
		log.info("Pointage {} collab={} siteId={} distance={}", saved.getStatut(), collaborateurId, site.getId(), distance);
		return toResponse(saved, decision.echecs(), decision.bloqueJusqua());
	}

	private static UUID extraireSocieteCourante() {
		Optional<UUID> ctx = SocieteContexte.couranteOuVide();
		if (ctx.isPresent() && !SocieteContexte.AUCUNE.equals(ctx.get())) {
			return ctx.get();
		}
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth instanceof JwtAuthenticationToken jwt) {
			Object claim = jwt.getToken().getClaims().get("societe_id");
			if (claim != null) {
				try {
					UUID id = UUID.fromString(String.valueOf(claim).trim());
					return SocieteContexte.AUCUNE.equals(id) ? null : id;
				} catch (IllegalArgumentException ignored) {
				}
			}
		}
		return null;
	}

	@Transactional(readOnly = true)
	public PageResponse<PointageResponse> historiqueMoi(String collaborateurId, int page, int size) {
		int pageSize = Math.clamp(size, 1, 50);
		Page<PresencePointage> result = pointageRepository.findByCollaborateurIdOrderByServerTsDesc(
				collaborateurId, PageRequest.of(Math.max(page, 0), pageSize));
		PageResponse<PointageResponse> resultatPage = avecLibellesStatut(toPage(result));
		// D-P22.a : éligibilité au pointage manuel calculée à la lecture (le délai s'écoule)
		Map<UUID, EligibiliteManuelLecture.Etat> manuel = eligibiliteManuel.pour(result.getContent());
		List<PointageResponse> avecManuel = resultatPage.content().stream()
				.map(r -> manuel.containsKey(r.id())
						? r.avecManuel(manuel.get(r.id()).possible(), manuel.get(r.id()).motif()) : r)
				.toList();
		return new PageResponse<>(avecManuel, resultatPage.page(), resultatPage.size(), resultatPage.totalElements(), resultatPage.totalPages());
	}

	/** Réponse d'un refus enrichie de l'éligibilité au pointage manuel (D-P22.a) ; inchangée pour un pointage accepté. */
	private PointageResponse avecManuel(PresencePointage p, PointageResponse reponse) {
		EligibiliteManuelLecture.Etat etat = eligibiliteManuel.pour(List.of(p)).get(p.getId());
		return etat == null ? reponse : reponse.avecManuel(etat.possible(), etat.motif());
	}

	// Sans transaction englobante : la page appelle le référentiel (noms, compte du collaborateur).
	public PageResponse<PointageResponse> listerAdmin(
			UUID siteId, PointageStatut statut, PointageType type, Instant from, Instant to,
			List<VerificationFaciale> verificationFaciale, UUID collaborateurId, int page, int size) {
		int pageSize = Math.clamp(size, 1, 50);
		Page<PresencePointage> result = pointageRepository.findAll(
				PresencePointageRepository.filtreAdminIdentites(siteId, statut, type, from, to, verificationFaciale,
						identitesDe(collaborateurId)),
				PageRequest.of(Math.max(page, 0), pageSize, Sort.by(Sort.Direction.DESC, "serverTs")));
		return enrichirIdentites(avecLibellesStatut(toPage(result)));
	}

	/** Ajoute le libellé courant du statut (paramètre D-R03) : un seul instantané pour toute la page. */
	private PageResponse<PointageResponse> avecLibellesStatut(PageResponse<PointageResponse> page) {
		if (page.content().isEmpty()) {
			return page;
		}
		Map<PointageStatut, String> libelles = parametres.libellesStatutsPointage();
		List<PointageResponse> lignes = page.content().stream()
				.map(l -> l.avecStatutLibelle(libelles.get(l.statut()))).toList();
		return new PageResponse<>(lignes, page.page(), page.size(), page.totalElements(), page.totalPages());
	}

	/** Fiche et, si le référentiel répond, compte du collaborateur filtré ; nul sans filtre. */
	private java.util.Set<String> identitesDe(UUID ficheId) {
		if (ficheId == null) {
			return null;
		}
		java.util.Set<String> identites = new java.util.LinkedHashSet<>();
		identites.add(ficheId.toString());
		try {
			for (ReferentielClient.Affectation a : referentielClient.affectations(List.of(ficheId))) {
				if (a.compteId() != null) {
					identites.add(a.compteId().toString());
				}
			}
		} catch (RuntimeException ex) {
			log.warn("Filtre collaborateur sans élargissement au compte : {}", ex.getMessage());
		}
		return identites;
	}

	/** Ajoute noms et sites : un appel groupé au référentiel et une requête sur les sites par page. */
	private PageResponse<PointageResponse> enrichirIdentites(PageResponse<PointageResponse> page) {
		List<PointageResponse> lignes = page.content();
		if (lignes.isEmpty()) {
			return page;
		}
		Map<String, ReferentielClient.CollaborateurResolu> collaborateurs = resoudreNoms(lignes);
		List<UUID> siteIds = lignes.stream().map(PointageResponse::siteId).filter(Objects::nonNull).distinct().toList();
		Map<UUID, PresenceSite> sites = new HashMap<>();
		if (!siteIds.isEmpty()) {
			siteRepository.findAllById(siteIds).forEach(s -> sites.put(s.getId(), s));
		}
		List<PointageResponse> enrichies = lignes.stream().map(l -> {
			ReferentielClient.CollaborateurResolu c = l.collaborateurId() == null ? null : collaborateurs.get(l.collaborateurId());
			PresenceSite s = l.siteId() == null ? null : sites.get(l.siteId());
			return l.avecIdentite(
					c != null ? c.nom() : null, c != null ? c.matricule() : null,
					s != null ? s.getCode() : null, s != null ? s.getLibelle() : null);
		}).toList();
		return new PageResponse<>(enrichies, page.page(), page.size(), page.totalElements(), page.totalPages());
	}

	/** Noms par identifiant de fiche ; référentiel indisponible : carte vide, la liste reste servie. */
	private Map<String, ReferentielClient.CollaborateurResolu> resoudreNoms(List<PointageResponse> lignes) {
		List<UUID> ids = lignes.stream().map(PointageResponse::collaborateurId)
				.map(PresencePointageService::versUuid).filter(Objects::nonNull).distinct().toList();
		Map<String, ReferentielClient.CollaborateurResolu> resolus = new HashMap<>();
		if (ids.isEmpty()) {
			return resolus;
		}
		try {
			referentielClient.resoudreCollaborateurs(ids).stream().filter(c -> c.collaborateurId() != null)
					.forEach(c -> resolus.put(c.collaborateurId().toString(), c));
		} catch (RuntimeException ex) {
			log.warn("Noms des collaborateurs non résolus pour la liste des pointages : {}", ex.getMessage());
		}
		return resolus;
	}

	private static UUID versUuid(String valeur) {
		if (valeur == null) {
			return null;
		}
		try {
			return UUID.fromString(valeur);
		} catch (IllegalArgumentException ex) {
			return null;
		}
	}

	private PointageResponse persistRejet(
			String collaborateurId,
			PointageType type,
			CreatePointageRequest request,
			Instant serverTs,
			PointageStatut statut,
			String motif,
			UUID siteId,
			UUID credentialId,
			Double distance) {
		PresencePointage saved = persistRejetEntity(
				collaborateurId, type, request, serverTs, statut, motif, siteId, credentialId, distance);
		return avecManuel(saved, toResponse(saved));
	}

	private PresencePointage persistRejetEntity(
			String collaborateurId,
			PointageType type,
			CreatePointageRequest request,
			Instant serverTs,
			PointageStatut statut,
			String motif,
			UUID siteId,
			UUID credentialId,
			Double distance) {
		PresencePointage pointage = basePointage(collaborateurId, type, request, serverTs);
		pointage.setSiteId(siteId);
		pointage.setQrCredentialId(credentialId);
		pointage.setStatut(statut);
		pointage.setMotifRejet(motif);
		pointage.setDistanceMetres(distance);
		PresencePointage saved = pointageRepository.saveAndFlush(pointage); // écrit avant le comptage D-P20 : une erreur de base ne survient pas pendant l'alerte
		log.info("Pointage {} collab={} motif={}", statut, collaborateurId, motif);
		// D-P20 : ne lève jamais d'exception, le refus reste enregistré et la réponse part quoi qu'il arrive
		alerteEchecs.apresRefus(saved);
		return saved;
	}

	private PresencePointage basePointage(
			String collaborateurId,
			PointageType type,
			CreatePointageRequest request,
			Instant serverTs) {
		PresencePointage p = new PresencePointage();
		p.setCollaborateurId(collaborateurId);
		p.setType(type);
		p.setServerTs(serverTs);
		p.setClientTs(request.clientTimestamp());
		p.setLatitude(request.latitude() != null ? request.latitude() : 0.0);
		p.setLongitude(request.longitude() != null ? request.longitude() : 0.0);
		p.setAccuracyMetres(request.accuracyMetres());
		p.setPositionSimulee(request.positionSimulee());
		p.setDeviceId(request.deviceId());
		if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank()) {
			p.setIdempotencyKey(request.idempotencyKey().trim());
		}
		return p;
	}

	private static PointageType parseType(String raw) {
		if (raw == null || raw.isBlank()) {
			throw PresenceMetierException.unprocessable("TYPE_OBLIGATOIRE", "type ENTREE, SORTIE, DEBUT_PAUSE ou FIN_PAUSE requis");
		}
		try {
			return PointageType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException e) {
			throw PresenceMetierException.unprocessable("TYPE_INVALIDE", "type doit être ENTREE, SORTIE, DEBUT_PAUSE ou FIN_PAUSE");
		}
	}

	private static PageResponse<PointageResponse> toPage(Page<PresencePointage> page) {
		List<PointageResponse> content = page.getContent().stream().map(PresencePointageService::toResponse).toList();
		return new PageResponse<>(content, page.getNumber(), page.getSize(),
				page.getTotalElements(), page.getTotalPages());
	}

	static PointageResponse toResponse(PresencePointage p) {
		return toResponse(p, null, null);
	}

	/** Réponse d'un pointage ; {@code echecs} et {@code bloqueJusqua} ne sont connus qu'à la création (D-P10). */
	static PointageResponse toResponse(PresencePointage p, Integer echecs, Instant bloqueJusqua) {
		return new PointageResponse(
				p.getId(),
				p.getStatut(),
				p.getType(),
				p.getServerTs(),
				p.getSiteId(),
				p.getDistanceMetres(),
				p.getAccuracyMetres(),
				p.getMotifRejet(),
				p.getCollaborateurId(),
				p.getVerificationFaciale(),
				p.getScoreFacial() != null ? p.getScoreFacial().intValue() : null,
				p.getVivaciteReussie(),
				echecs,
				bloqueJusqua,
				p.getJournee()
		);
	}
}
