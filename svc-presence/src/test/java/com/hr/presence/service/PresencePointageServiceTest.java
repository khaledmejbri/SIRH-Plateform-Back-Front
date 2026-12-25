package com.hr.presence.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.presence.config.PresenceProperties;
import com.hr.presence.domain.PointageStatut;
import com.hr.presence.domain.QrCredentialStatut;
import com.hr.presence.dto.CreatePointageRequest;
import com.hr.presence.dto.PointageResponse;
import com.hr.presence.entity.PresencePointage;
import com.hr.presence.entity.PresenceQrCredential;
import com.hr.presence.entity.PresenceSite;
import com.hr.presence.repository.PresencePointageRepository;
import com.hr.presence.repository.PresenceQrCredentialRepository;
import com.hr.presence.repository.PresenceSiteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PresencePointageServiceTest {

	@Mock
	private PresencePointageRepository pointageRepository;
	@Mock
	private PresenceSiteRepository siteRepository;
	@Mock
	private PresenceQrCredentialRepository qrRepository;
	@Mock
	private PresenceQrService qrService;
	@Mock
	private VerificationFacialePointageService verificationFaciale;
	@Mock
	private FenetreHoraireService fenetreHoraire;
	@Mock
	private com.hr.presence.client.ReferentielClient referentielClient;
	@Mock
	private AlerteEchecsPointageService alerteEchecs;
	@Mock
	private EligibiliteManuelLecture eligibiliteManuel;

	private QrTokenService qrTokenService;
	private QrDynamiqueService qrDynamique;
	private PresencePointageService pointageService;

	private PresenceSite site;
	private PresenceQrCredential credential;
	private String validToken;
	private Instant now;

	@BeforeEach
	void setUp() {
		PresenceProperties props = new PresenceProperties();
		props.getQr().setHmacSecret("test-secret-hmac-presence");
		props.getGeofence().setDefaultRadiusMetres(50);
		props.getGeofence().setMaxAccuracyMetres(100);
		qrTokenService = new QrTokenService(props, new ObjectMapper());
		qrDynamique = new QrDynamiqueService(props);

		pointageService = new PresencePointageService(
				pointageRepository,
				siteRepository,
				qrRepository,
				qrTokenService,
				new HaversineService(),
				props,
				qrService,
				qrDynamique,
				verificationFaciale,
				fenetreHoraire,
				referentielClient,
				alerteEchecs,
				ParametresTestSupport.depuis(props),
				eligibiliteManuel,
				java.time.Clock.systemUTC());

		now = Instant.now();
		UUID siteId = UUID.randomUUID();
		site = new PresenceSite();
		site.setId(siteId);
		site.setCode("HQ");
		site.setLibelle("HQ");
		site.setLatitude(36.8065);
		site.setLongitude(10.1815);
		site.setRayonMetres(50);
		site.setActif(true);

		UUID jti = UUID.randomUUID();
		credential = new PresenceQrCredential();
		credential.setId(UUID.randomUUID());
		credential.setSite(site);
		credential.setQrVersion(1);
		credential.setJti(jti);
		credential.setValidFrom(now.minus(1, ChronoUnit.HOURS));
		credential.setValidUntil(now.plus(90, ChronoUnit.DAYS));
		credential.setStatut(QrCredentialStatut.ACTIF);

		validToken = qrTokenService.buildToken(siteId, 1, jti, credential.getValidFrom(), credential.getValidUntil());

		// Site sans horaire par défaut (D-P11.b) : aucun contrôle horaire, comportement antérieur.
		org.mockito.Mockito.lenient().when(fenetreHoraire.evaluer(any(), any(), any(), any()))
				.thenReturn(new FenetreHoraireService.SansHoraire());
		// Réglage INACTIVE : l'étape visage n'a aucun effet (comportement antérieur).
		org.mockito.Mockito.lenient().when(verificationFaciale.preparer(any(), any(), any())).thenAnswer(inv ->
				VerificationFacialePointageService.Preparation.inactive(inv.getArgument(0)));
		org.mockito.Mockito.lenient().when(verificationFaciale.decider(any(), any(), any()))
				.thenReturn(VerificationFacialePointageService.Decision.sansControle());
		org.mockito.Mockito.lenient().when(pointageRepository.save(any(PresencePointage.class))).thenAnswer(inv -> {
			PresencePointage p = inv.getArgument(0);
			if (p.getId() == null) {
				p.setId(UUID.randomUUID());
			}
			return p;
		});
		org.mockito.Mockito.lenient().when(pointageRepository.saveAndFlush(any(PresencePointage.class))).thenAnswer(inv -> {
			PresencePointage p = inv.getArgument(0);
			if (p.getId() == null) {
				p.setId(UUID.randomUUID());
			}
			return p;
		});
	}

	@Test
	void happyPath_valide() {
		when(qrRepository.findByJti(credential.getJti())).thenReturn(Optional.of(credential));
		when(siteRepository.findById(site.getId())).thenReturn(Optional.of(site));

		CreatePointageRequest req = new CreatePointageRequest(
				validToken, "ENTREE", 36.8065, 10.1815, 10.0, now, "device-1", null, null);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
		assertThat(resp.siteId()).isEqualTo(site.getId());
		assertThat(resp.distanceMetres()).isNotNull().isLessThanOrEqualTo(50.0);
	}

	@Test
	void horsZone_50_1m() {
		when(qrRepository.findByJti(credential.getJti())).thenReturn(Optional.of(credential));
		when(siteRepository.findById(site.getId())).thenReturn(Optional.of(site));

		// D-P42 : à 70 m avec précision 10 m, distanceEffective ≈ 60 m > 50 m (seuil trop loin)
		double latFar = 36.8065 + (70.0 / 111_320.0);
		CreatePointageRequest req = new CreatePointageRequest(
				validToken, "ENTREE", latFar, 10.1815, 10.0, now, null, null, null);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		assertThat(resp.distanceMetres()).isGreaterThan(50.0);
		// D-P37 / D-L01.c : virgule décimale française et message « trop loin » au-delà du seuil (50 m)
		assertThat(resp.motifRejet())
				.matches("Vous êtes trop loin du point de pointage \\(\\d+,\\d m pour une zone de 50 m\\)\\.");
		verify(alerteEchecs).apresRefusTropLoin(any(PresencePointage.class), org.mockito.ArgumentMatchers.eq(site),
				org.mockito.ArgumentMatchers.eq(50), org.mockito.ArgumentMatchers.eq(50));
	}

	@Test
	void qrInvalide_signature() {
		CreatePointageRequest req = new CreatePointageRequest(
				"p1.abc.def", "ENTREE", 36.8065, 10.1815, 10.0, now, null, null, null);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_QR_INVALIDE);
		ArgumentCaptor<PresencePointage> captor = ArgumentCaptor.forClass(PresencePointage.class);
		verify(pointageRepository).saveAndFlush(captor.capture());
		assertThat(captor.getValue().getStatut()).isEqualTo(PointageStatut.REJETE_QR_INVALIDE);
	}

	@Test
	void qrExpire() {
		credential.setValidUntil(now.minus(1, ChronoUnit.DAYS));
		credential.setStatut(QrCredentialStatut.EXPIRE);
		String expiredToken = qrTokenService.buildToken(
				site.getId(), 1, credential.getJti(),
				now.minus(100, ChronoUnit.DAYS), credential.getValidUntil());

		when(qrRepository.findByJti(credential.getJti())).thenReturn(Optional.of(credential));

		CreatePointageRequest req = new CreatePointageRequest(
				expiredToken, "SORTIE", 36.8065, 10.1815, 5.0, now, null, null, null);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_QR_EXPIRE);
	}

	@Test
	void idempotence_rejoueMemeReponse() {
		PresencePointage existing = new PresencePointage();
		existing.setId(UUID.randomUUID());
		existing.setCollaborateurId("collab-1");
		existing.setStatut(PointageStatut.VALIDE);
		existing.setType(com.hr.presence.domain.PointageType.ENTREE);
		existing.setServerTs(now);
		existing.setSiteId(site.getId());
		existing.setLatitude(36.8065);
		existing.setLongitude(10.1815);
		existing.setIdempotencyKey("idem-1");

		when(pointageRepository.findByCollaborateurIdAndIdempotencyKey("collab-1", "idem-1"))
				.thenReturn(Optional.of(existing));

		CreatePointageRequest req = new CreatePointageRequest(
				validToken, "ENTREE", 36.8065, 10.1815, 10.0, now, null, "idem-1", null);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.id()).isEqualTo(existing.getId());
		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
	}

	// --- D-P01 (SCRUM-35) ---

	private CreatePointageRequest requete(double lat, Double precision, Boolean simulee) {
		return new CreatePointageRequest(validToken, "ENTREE", lat, 10.1815, precision, now, "device-1", null, simulee);
	}

	private void qrEtSiteValides() {
		when(qrRepository.findByJti(credential.getJti())).thenReturn(Optional.of(credential));
		when(siteRepository.findById(site.getId())).thenReturn(Optional.of(site));
	}

	@Test
	void precisionAbsente_rejetee() {
		qrEtSiteValides();

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, null, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_PRECISION_GPS);
		assertThat(resp.motifRejet()).contains("précision non fournie");
	}

	@Test
	void precisionSuperieureAuRayon_rejetee() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.EXTERIEUR);
		site.setRayonMetres(20);
		qrEtSiteValides();

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 35.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_PRECISION_GPS);
		assertThat(resp.accuracyMetres()).isEqualTo(35.0);
	}

	@Test
	void precisionEgaleAuRayon_acceptee() {
		site.setRayonMetres(20);
		qrEtSiteValides();

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 20.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
	}

	@Test
	void horsZone_rayonExterieur20m() {
		site.setRayonMetres(20);
		qrEtSiteValides();
		// D-P42 : à 35 m avec précision 8 m, distanceEffective ≈ 27 m > 20 m
		double lat35m = 36.8065 + (35.0 / 111_320.0);

		PointageResponse resp = pointageService.pointer("collab-1", requete(lat35m, 8.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
	}

	@Test
	void positionSimulee_rejeteeEtTracee() {
		qrEtSiteValides();

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 5.0, true));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_POSITION_SIMULEE);
		ArgumentCaptor<PresencePointage> captor = ArgumentCaptor.forClass(PresencePointage.class);
		verify(pointageRepository).saveAndFlush(captor.capture());
		assertThat(captor.getValue().getPositionSimulee()).isTrue();
	}

	// --- D-P05 (SCRUM-39) : borne écran ---

	private void siteEnModeEcran(int version) {
		site.setModeQr(com.hr.presence.domain.ModeQr.ECRAN);
		site.setBorneJetonHash("hash");
		site.setBorneVersion(version);
		when(siteRepository.findById(site.getId())).thenReturn(Optional.of(site));
	}

	private CreatePointageRequest requeteQr(String qr) {
		return new CreatePointageRequest(qr, "ENTREE", 36.8065, 10.1815, 8.0, now, "device-1", null, false);
	}

	@Test
	void borneEcran_qrCourant_valide() {
		siteEnModeEcran(2);
		String qr = qrDynamique.construire(site.getId(), 2, QrDynamiqueService.fenetre(Instant.now()));

		PointageResponse resp = pointageService.pointer("collab-1", requeteQr(qr));

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
	}

	@Test
	void borneEcran_photoDeDeuxMinutes_expire() {
		siteEnModeEcran(2);
		String qr = qrDynamique.construire(site.getId(), 2, QrDynamiqueService.fenetre(Instant.now().minusSeconds(120)));

		PointageResponse resp = pointageService.pointer("collab-1", requeteQr(qr));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_QR_EXPIRE);
	}

	@Test
	void borneRemplacee_qrDeLAncienneBorne_revoque() {
		siteEnModeEcran(3);
		String qr = qrDynamique.construire(site.getId(), 2, QrDynamiqueService.fenetre(Instant.now()));

		PointageResponse resp = pointageService.pointer("collab-1", requeteQr(qr));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_QR_REVOQUE);
	}

	@Test
	void qrPapier_surSiteEnModeEcran_refuse() {
		when(qrRepository.findByJti(credential.getJti())).thenReturn(Optional.of(credential));
		siteEnModeEcran(1);

		PointageResponse resp = pointageService.pointer("collab-1", requeteQr(validToken));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_QR_INVALIDE);
		assertThat(resp.motifRejet()).contains("borne écran");
	}

	@Test
	void qrDynamique_surSitePapier_refuse() {
		when(siteRepository.findById(site.getId())).thenReturn(Optional.of(site));
		String qr = qrDynamique.construire(site.getId(), 0, QrDynamiqueService.fenetre(Instant.now()));

		PointageResponse resp = pointageService.pointer("collab-1", requeteQr(qr));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_QR_REVOQUE);
	}

	// --- D-P08 / D-P10 : intégration de l'étape visage (la table de décision est testée à part) ---

	@Test
	void blocageFacial_409_aucunPointagePersiste() {
		Instant fin = now.plusSeconds(600);
		org.mockito.Mockito.doThrow(new com.hr.presence.web.PointageBloqueException("bloqué", fin))
				.when(verificationFaciale).controlerBlocage(any(), any());

		org.assertj.core.api.Assertions.assertThatThrownBy(() -> pointageService.pointer("collab-1", requete(36.8065, 5.0, false)))
				.isInstanceOf(com.hr.presence.web.PointageBloqueException.class)
				.satisfies(e -> assertThat(((com.hr.presence.web.PointageBloqueException) e).getBloqueJusqua()).isEqualTo(fin));
		org.mockito.Mockito.verify(pointageRepository, org.mockito.Mockito.never()).save(any(PresencePointage.class));
		org.mockito.Mockito.verifyNoInteractions(qrRepository);
	}

	@Test
	void rejeuIdempotent_renvoieLaReponseDOrigine_memePendantLeBlocage() {
		PresencePointage existing = new PresencePointage();
		existing.setId(UUID.randomUUID());
		existing.setCollaborateurId("collab-1");
		existing.setStatut(PointageStatut.REJETE_VISAGE_NON_RECONNU);
		existing.setType(com.hr.presence.domain.PointageType.ENTREE);
		existing.setServerTs(now);
		existing.setIdempotencyKey("idem-2");
		when(pointageRepository.findByCollaborateurIdAndIdempotencyKey("collab-1", "idem-2")).thenReturn(Optional.of(existing));

		CreatePointageRequest req = new CreatePointageRequest(
				validToken, "ENTREE", 36.8065, 10.1815, 10.0, now, "device-1", "idem-2", null);
		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.id()).isEqualTo(existing.getId());
		org.mockito.Mockito.verify(verificationFaciale, org.mockito.Mockito.never()).controlerBlocage(any(), any());
	}

	@Test
	void identiteIncoherente_avantLeRejeuIdempotent() {
		when(verificationFaciale.preparer(any(), any(), any()))
				.thenThrow(new com.hr.presence.web.PresenceMetierException("IDENTITE_INCOHERENTE", "x", 403));
		CreatePointageRequest req = new CreatePointageRequest(
				validToken, "ENTREE", 36.8065, 10.1815, 10.0, now, "device-1", "idem-3", null);

		org.assertj.core.api.Assertions.assertThatThrownBy(() -> pointageService.pointer("collab-1", req))
				.isInstanceOf(com.hr.presence.web.PresenceMetierException.class);
		org.mockito.Mockito.verifyNoInteractions(pointageRepository);
	}

	@Test
	void rejetQr_neOuvrePasLEtapeVisage() {
		CreatePointageRequest req = new CreatePointageRequest(
				"p1.abc.def", "ENTREE", 36.8065, 10.1815, 10.0, now, "device-1", null, null);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_QR_INVALIDE);
		org.mockito.Mockito.verify(verificationFaciale, org.mockito.Mockito.never()).decider(any(), any(), any());
	}

	@Test
	void rejetGps_neOuvrePasLEtapeVisage() {
		site.setRayonMetres(20);
		qrEtSiteValides();
		// D-P42 : à 35 m avec précision 8 m, distanceEffective ≈ 27 m > 20 m
		double lat35m = 36.8065 + (35.0 / 111_320.0);

		PointageResponse resp = pointageService.pointer("collab-1", requete(lat35m, 8.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		org.mockito.Mockito.verify(verificationFaciale, org.mockito.Mockito.never()).decider(any(), any(), any());
	}

	@Test
	void rejetVisage_persisteEtRenvoieLeCompteur() {
		qrEtSiteValides();
		Instant fin = now.plusSeconds(900);
		when(verificationFaciale.decider(any(), any(), any())).thenReturn(new VerificationFacialePointageService.Decision(
				PointageStatut.REJETE_VISAGE_NON_RECONNU, "Visage non reconnu", null, (short) 60, Boolean.TRUE, "mfn-1",
				com.hr.presence.domain.PlateformeMobile.ANDROID, 3, fin));

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 5.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_VISAGE_NON_RECONNU);
		assertThat(resp.scoreFacial()).isEqualTo(60);
		assertThat(resp.echecsConsecutifs()).isEqualTo(3);
		assertThat(resp.bloqueJusqua()).isEqualTo(fin);
		ArgumentCaptor<PresencePointage> captor = ArgumentCaptor.forClass(PresencePointage.class);
		verify(pointageRepository).save(captor.capture());
		assertThat(captor.getValue().getStatut()).isEqualTo(PointageStatut.REJETE_VISAGE_NON_RECONNU);
		assertThat(captor.getValue().getDistanceMetres()).isNotNull();
	}

	@Test
	void pointageVerifie_indicateurEtScoreStockes() {
		qrEtSiteValides();
		when(verificationFaciale.decider(any(), any(), any())).thenReturn(new VerificationFacialePointageService.Decision(
				PointageStatut.VALIDE, null, com.hr.presence.domain.VerificationFaciale.VERIFIEE, (short) 97, Boolean.TRUE,
				"mfn-1", com.hr.presence.domain.PlateformeMobile.IOS, 0, null));

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 5.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
		assertThat(resp.verificationFaciale()).isEqualTo(com.hr.presence.domain.VerificationFaciale.VERIFIEE);
		assertThat(resp.scoreFacial()).isEqualTo(97);
		ArgumentCaptor<PresencePointage> captor = ArgumentCaptor.forClass(PresencePointage.class);
		verify(pointageRepository).save(captor.capture());
		assertThat(captor.getValue().getScoreFacial()).isEqualTo((short) 97);
		assertThat(captor.getValue().getPlateforme()).isEqualTo(com.hr.presence.domain.PlateformeMobile.IOS);
	}

	@Test
	void reglageInactif_reponseSansChampFacial() {
		qrEtSiteValides();

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 5.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
		assertThat(resp.verificationFaciale()).isNull();
		assertThat(resp.scoreFacial()).isNull();
		assertThat(resp.echecsConsecutifs()).isNull();
		assertThat(resp.bloqueJusqua()).isNull();
	}

	// --- D-P11 / D-P12 (SCRUM-48, SCRUM-49) : horaire du site ---

	@Test
	void horsHoraire_rejeteSansEtapeVisage_niCompteur() {
		qrEtSiteValides();
		when(fenetreHoraire.evaluer(any(), any(), any(), any()))
				.thenReturn(new FenetreHoraireService.HorsFenetre("Pointage ouvert de 05:00 à 16:00"));

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 5.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_HORAIRE);
		assertThat(resp.motifRejet()).isEqualTo("Pointage ouvert de 05:00 à 16:00");
		assertThat(resp.siteId()).isEqualTo(site.getId());
		org.mockito.Mockito.verify(verificationFaciale, org.mockito.Mockito.never()).decider(any(), any(), any());
	}

	@Test
	void horsHoraire_siteFerme_messageDedie() {
		qrEtSiteValides();
		when(fenetreHoraire.evaluer(any(), any(), any(), any()))
				.thenReturn(new FenetreHoraireService.HorsFenetre("Site fermé aujourd'hui"));

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 5.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_HORAIRE);
		assertThat(resp.motifRejet()).isEqualTo("Site fermé aujourd'hui");
	}

	@Test
	void dansLaFenetre_poseLInstantaneDeLHoraire() {
		qrEtSiteValides();
		java.time.LocalDate journee = java.time.LocalDate.of(2026, 11, 3);
		Instant debut = Instant.parse("2026-11-03T05:00:00Z");
		Instant fin = Instant.parse("2026-11-03T14:00:00Z");
		when(fenetreHoraire.evaluer(any(), any(), any(), any()))
				.thenReturn(new FenetreHoraireService.DansFenetre(journee, debut, fin));

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 5.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
		assertThat(resp.journee()).isEqualTo(journee);
		ArgumentCaptor<PresencePointage> captor = ArgumentCaptor.forClass(PresencePointage.class);
		verify(pointageRepository).save(captor.capture());
		assertThat(captor.getValue().getHoraireDebutTs()).isEqualTo(debut);
		assertThat(captor.getValue().getHoraireFinTs()).isEqualTo(fin);
	}

	@Test
	void siteSansHoraire_aucunRejetNiInstantane() {
		qrEtSiteValides();

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 5.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
		assertThat(resp.journee()).isNull();
	}

	@Test
	void qrInvalide_passeAvantLHoraire() {
		CreatePointageRequest req = new CreatePointageRequest(
				"p1.abc.def", "ENTREE", 36.8065, 10.1815, 10.0, now, null, null, null);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_QR_INVALIDE);
		org.mockito.Mockito.verifyNoInteractions(fenetreHoraire);
	}

	@Test
	void horsZone_passeAvantLHoraire() {
		site.setRayonMetres(20);
		qrEtSiteValides();
		// D-P42 : à 35 m avec précision 8 m, distanceEffective ≈ 27 m > 20 m
		double lat35m = 36.8065 + (35.0 / 111_320.0);

		PointageResponse resp = pointageService.pointer("collab-1", requete(lat35m, 8.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		org.mockito.Mockito.verifyNoInteractions(fenetreHoraire);
	}

	@Test
	void faussePosition_passeAvantLHoraire() {
		qrEtSiteValides();

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 5.0, true));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_POSITION_SIMULEE);
		org.mockito.Mockito.verifyNoInteractions(fenetreHoraire);
	}

	private PresencePointage pointageDe(UUID collaborateur, UUID siteId) {
		PresencePointage p = new PresencePointage();
		p.setId(UUID.randomUUID());
		p.setCollaborateurId(collaborateur.toString());
		p.setSiteId(siteId);
		p.setStatut(PointageStatut.VALIDE);
		p.setType(com.hr.presence.domain.PointageType.ENTREE);
		p.setServerTs(now);
		return p;
	}

	@SuppressWarnings("unchecked")
	private void donnerPage(PresencePointage... lignes) {
		when(pointageRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class),
				any(org.springframework.data.domain.Pageable.class)))
				.thenReturn(new org.springframework.data.domain.PageImpl<>(java.util.List.of(lignes)));
	}

	@Test
	void listerAdminRenvoieNomsMatriculeEtSite() {
		UUID collab = UUID.randomUUID();
		donnerPage(pointageDe(collab, site.getId()));
		when(siteRepository.findAllById(any())).thenReturn(java.util.List.of(site));
		when(referentielClient.resoudreCollaborateurs(java.util.List.of(collab))).thenReturn(java.util.List.of(
				new com.hr.presence.client.ReferentielClient.CollaborateurResolu(
						collab, null, "M042", "Sarra Khemiri", true, null, null, null, null)));

		PointageResponse r = pointageService.listerAdmin(null, null, null, null, null, null, null, 0, 20)
				.content().get(0);

		assertThat(r.collaborateurNom()).isEqualTo("Sarra Khemiri");
		assertThat(r.collaborateurMatricule()).isEqualTo("M042");
		assertThat(r.siteCode()).isEqualTo("HQ");
		assertThat(r.siteLibelle()).isEqualTo("HQ");
	}

	@Test
	void listerAdminReferentielIndisponibleLaisseNomsNulsSansErreur() {
		UUID collab = UUID.randomUUID();
		donnerPage(pointageDe(collab, site.getId()));
		when(siteRepository.findAllById(any())).thenReturn(java.util.List.of(site));
		when(referentielClient.resoudreCollaborateurs(any())).thenThrow(
				com.hr.presence.web.PresenceMetierException.indisponible("REFERENTIEL_INDISPONIBLE", "KO"));

		PointageResponse r = pointageService.listerAdmin(null, null, null, null, null, null, null, 0, 20)
				.content().get(0);

		assertThat(r.collaborateurNom()).isNull();
		assertThat(r.collaborateurMatricule()).isNull();
		assertThat(r.siteCode()).isEqualTo("HQ");
	}

	@Test
	void listerAdminFicheInconnueDuReferentielLaisseNomsNuls() {
		donnerPage(pointageDe(UUID.randomUUID(), site.getId()));
		when(siteRepository.findAllById(any())).thenReturn(java.util.List.of(site));
		when(referentielClient.resoudreCollaborateurs(any())).thenReturn(java.util.List.of());

		PointageResponse r = pointageService.listerAdmin(null, null, null, null, null, null, null, 0, 20)
				.content().get(0);

		assertThat(r.collaborateurNom()).isNull();
	}

	@Test
	void listerAdminUnSeulAppelGroupePourLaPage() {
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		donnerPage(pointageDe(a, site.getId()), pointageDe(b, site.getId()), pointageDe(a, site.getId()));
		when(siteRepository.findAllById(any())).thenReturn(java.util.List.of(site));
		when(referentielClient.resoudreCollaborateurs(any())).thenReturn(java.util.List.of());

		pointageService.listerAdmin(null, null, null, null, null, null, null, 0, 20);

		verify(referentielClient, org.mockito.Mockito.times(1)).resoudreCollaborateurs(java.util.List.of(a, b));
		verify(siteRepository, org.mockito.Mockito.times(1)).findAllById(java.util.List.of(site.getId()));
	}

	@Test
	@SuppressWarnings("unchecked")
	void listerAdminFiltreParCollaborateurTransmisAuDepot() {
		UUID collab = UUID.randomUUID();
		when(pointageRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class),
				any(org.springframework.data.domain.Pageable.class)))
				.thenReturn(new org.springframework.data.domain.PageImpl<>(java.util.List.of()));

		var page = pointageService.listerAdmin(null, null, null, null, null, null, collab, 0, 20);

		assertThat(page.content()).isEmpty();
		verify(pointageRepository).findAll(any(org.springframework.data.jpa.domain.Specification.class),
				any(org.springframework.data.domain.Pageable.class));
		// le filtre s'élargit au compte du collaborateur (lignes anciennes), le référentiel est interrogé une fois
		verify(referentielClient).affectations(java.util.List.of(collab));
	}

	@Test
	void historiqueMoi_renvoieLeLibelleParametreDuStatut() {
		PresenceParametresService parametres = org.mockito.Mockito.mock(PresenceParametresService.class);
		when(parametres.libellesStatutsPointage()).thenReturn(java.util.Map.of(PointageStatut.REJETE_QR_INVALIDE, "QR non reconnu"));
		PresencePointageService service = new PresencePointageService(pointageRepository, siteRepository, qrRepository,
				qrTokenService, new HaversineService(), new PresenceProperties(), qrService, qrDynamique, verificationFaciale,
				fenetreHoraire, referentielClient, alerteEchecs, parametres, eligibiliteManuel, java.time.Clock.systemUTC());
		PresencePointage p = new PresencePointage();
		p.setId(UUID.randomUUID());
		p.setStatut(PointageStatut.REJETE_QR_INVALIDE);
		p.setServerTs(Instant.now());
		when(pointageRepository.findByCollaborateurIdOrderByServerTsDesc(any(), any(org.springframework.data.domain.Pageable.class)))
				.thenReturn(new org.springframework.data.domain.PageImpl<>(java.util.List.of(p)));

		var page = service.historiqueMoi(UUID.randomUUID().toString(), 0, 20);

		assertThat(page.content()).hasSize(1);
		assertThat(page.content().get(0).statutLibelle()).isEqualTo("QR non reconnu");
		assertThat(page.content().get(0).statut()).isEqualTo(PointageStatut.REJETE_QR_INVALIDE);
	}

	// ---- D-P20 : l'alerte d'échecs est bien appelée depuis le service de pointage (dette connue) ----

	@Test
	void refusHorsZone_appelleLAlerteDEchecsAvecLeRefusEnregistre() {
		when(qrRepository.findByJti(credential.getJti())).thenReturn(Optional.of(credential));
		when(siteRepository.findById(site.getId())).thenReturn(Optional.of(site));
		// D-P42 : à 70 m avec précision 10 m, distanceEffective ≈ 60 m > 50 m
		double latFar = 36.8065 + (70.0 / 111_320.0);

		pointageService.pointer("collab-1", new CreatePointageRequest(
				validToken, "ENTREE", latFar, 10.1815, 10.0, now, null, null, null));

		ArgumentCaptor<PresencePointage> refus = ArgumentCaptor.forClass(PresencePointage.class);
		verify(alerteEchecs).apresRefus(refus.capture());
		assertThat(refus.getValue().getStatut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		assertThat(refus.getValue().getCollaborateurId()).isEqualTo("collab-1");
	}

	@Test
	void pointageValide_nAppellePasLAlerteDEchecs() {
		when(qrRepository.findByJti(credential.getJti())).thenReturn(Optional.of(credential));
		when(siteRepository.findById(site.getId())).thenReturn(Optional.of(site));

		pointageService.pointer("collab-1", new CreatePointageRequest(
				validToken, "ENTREE", 36.8065, 10.1815, 10.0, now, null, null, null));

		org.mockito.Mockito.verifyNoInteractions(alerteEchecs);
	}

	// ---- D-P22.a : manuel_possible / manuel_impossible_motif ----

	@Test
	void refus_porteLEligibiliteAuPointageManuelCalculeeParLeServeur() {
		when(qrRepository.findByJti(credential.getJti())).thenReturn(Optional.of(credential));
		when(siteRepository.findById(site.getId())).thenReturn(Optional.of(site));
		when(eligibiliteManuel.pour(any())).thenAnswer(inv -> {
			java.util.Collection<PresencePointage> l = inv.getArgument(0);
			return java.util.Map.of(l.iterator().next().getId(), new EligibiliteManuelLecture.Etat(true, null));
		});
		// D-P42 : à 70 m avec précision 10 m, distanceEffective ≈ 60 m > 50 m
		double latFar = 36.8065 + (70.0 / 111_320.0);

		PointageResponse resp = pointageService.pointer("collab-1", new CreatePointageRequest(
				validToken, "ENTREE", latFar, 10.1815, 10.0, now, null, null, null));

		assertThat(resp.manuelPossible()).isTrue();
		assertThat(resp.manuelImpossibleMotif()).isNull();
	}

	@Test
	void refusNonRattrapable_porteLeMotifEnClair() {
		when(eligibiliteManuel.pour(any())).thenAnswer(inv -> {
			java.util.Collection<PresencePointage> l = inv.getArgument(0);
			return java.util.Map.of(l.iterator().next().getId(),
					new EligibiliteManuelLecture.Etat(false, "code QR non reconnu, pointez avec le code QR du site"));
		});

		PointageResponse resp = pointageService.pointer("collab-1", new CreatePointageRequest(
				"p1.abc.def", "ENTREE", 36.8065, 10.1815, 10.0, now, null, null, null));

		assertThat(resp.manuelPossible()).isFalse();
		assertThat(resp.manuelImpossibleMotif()).contains("code QR non reconnu");
	}

	@Test
	void pointageValide_neporteNiPossibleNiMotif() {
		when(qrRepository.findByJti(credential.getJti())).thenReturn(Optional.of(credential));
		when(siteRepository.findById(site.getId())).thenReturn(Optional.of(site));

		PointageResponse resp = pointageService.pointer("collab-1", new CreatePointageRequest(
				validToken, "ENTREE", 36.8065, 10.1815, 10.0, now, null, null, null));

		assertThat(resp.manuelPossible()).isNull();
		assertThat(resp.manuelImpossibleMotif()).isNull();
	}

	@Test
	void historique_ajouteLEligibiliteAuxSeulsRefus() {
		PresencePointage refus = new PresencePointage();
		refus.setId(UUID.randomUUID());
		refus.setStatut(PointageStatut.REJETE_HORS_ZONE);
		refus.setType(com.hr.presence.domain.PointageType.ENTREE);
		refus.setServerTs(now);
		PresencePointage valide = new PresencePointage();
		valide.setId(UUID.randomUUID());
		valide.setStatut(PointageStatut.VALIDE);
		valide.setType(com.hr.presence.domain.PointageType.SORTIE);
		valide.setServerTs(now);
		when(pointageRepository.findByCollaborateurIdOrderByServerTsDesc(any(), any()))
				.thenReturn(new org.springframework.data.domain.PageImpl<>(java.util.List.of(refus, valide)));
		when(eligibiliteManuel.pour(any())).thenReturn(java.util.Map.of(refus.getId(),
				new EligibiliteManuelLecture.Etat(false, "délai de demande dépassé (2 heures après le pointage refusé du 10/11 à 08:02)")));

		var page = pointageService.historiqueMoi("collab-1", 0, 20);

		assertThat(page.content().get(0).manuelPossible()).isFalse();
		assertThat(page.content().get(0).manuelImpossibleMotif()).startsWith("délai de demande dépassé");
		assertThat(page.content().get(1).manuelPossible()).isNull();
	}

	// ---- Événement PointageValideCreeEvent (notifications dynamiques RO) ----

	@Test
	void pointageValideCreeEvent_emisUniquementSurNouveauValide_jamaisSurRejeuNiRejet() {
		org.springframework.context.ApplicationEventPublisher publisher =
				org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class);
		PresenceProperties props = new PresenceProperties();
		props.getQr().setHmacSecret("test-secret-hmac-presence");
		PresencePointageService serviceAvecEvents = new PresencePointageService(
				pointageRepository, siteRepository, qrRepository, qrTokenService, new HaversineService(),
				props, qrService, qrDynamique, verificationFaciale, fenetreHoraire, referentielClient,
				alerteEchecs, ParametresTestSupport.depuis(props), eligibiliteManuel,
				java.time.Clock.systemUTC(), publisher);

		qrEtSiteValides();
		// 1. Nouveau VALIDE -> publie PointageValideCreeEvent
		PointageResponse ok = serviceAvecEvents.pointer("collab-1", requete(36.8065, 5.0, false));
		assertThat(ok.statut()).isEqualTo(PointageStatut.VALIDE);
		ArgumentCaptor<PointageValideCreeEvent> evCaptor = ArgumentCaptor.forClass(PointageValideCreeEvent.class);
		verify(publisher).publishEvent(evCaptor.capture());
		assertThat(evCaptor.getValue().siteId()).isEqualTo(site.getId());
		assertThat(evCaptor.getValue().siteLibelle()).isEqualTo("HQ");
		assertThat(evCaptor.getValue().collaborateurId()).isEqualTo("collab-1");

		// 2. Rejeu idempotent -> jamais publié
		org.mockito.Mockito.reset(publisher);
		PresencePointage existing = new PresencePointage();
		existing.setId(UUID.randomUUID());
		existing.setCollaborateurId("collab-1");
		existing.setStatut(PointageStatut.VALIDE);
		existing.setType(com.hr.presence.domain.PointageType.ENTREE);
		existing.setServerTs(now);
		when(pointageRepository.findByCollaborateurIdAndIdempotencyKey("collab-1", "idem-evt"))
				.thenReturn(Optional.of(existing));
		serviceAvecEvents.pointer("collab-1", new CreatePointageRequest(
				validToken, "ENTREE", 36.8065, 10.1815, 5.0, now, "device-1", "idem-evt", false));
		org.mockito.Mockito.verifyNoInteractions(publisher);

		// 3. Rejet GPS / QR -> jamais publié
		double latFar = 36.8065 + (120.0 / 111_320.0);
		PointageResponse horsZone = serviceAvecEvents.pointer("collab-1", requete(latFar, 5.0, false));
		assertThat(horsZone.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		org.mockito.Mockito.verifyNoInteractions(publisher);

		// 4. Rejet facial -> jamais publié
		when(verificationFaciale.decider(any(), any(), any())).thenReturn(new VerificationFacialePointageService.Decision(
				PointageStatut.REJETE_VISAGE_NON_RECONNU, "Visage non reconnu", null, (short) 50, Boolean.TRUE,
				"mfn-1", com.hr.presence.domain.PlateformeMobile.ANDROID, 1, null));
		PointageResponse rejetFacial = serviceAvecEvents.pointer("collab-1", requete(36.8065, 5.0, false));
		assertThat(rejetFacial.statut()).isEqualTo(PointageStatut.REJETE_VISAGE_NON_RECONNU);
		org.mockito.Mockito.verifyNoInteractions(publisher);
	}

	// ---- D-P37 : rayon minimal 5 m, 2 niveaux hors périmètre (proche vs trop loin), alerte RO ----

	@Test
	void rayon5m_dansLePerimetre_valide() {
		site.setRayonMetres(5);
		qrEtSiteValides();
		double lat3m = 36.8065 + (3.0 / 111_320.0);

		PointageResponse resp = pointageService.pointer("collab-1", requete(lat3m, 4.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
		assertThat(resp.distanceMetres()).isLessThanOrEqualTo(5.0);
		org.mockito.Mockito.verifyNoInteractions(alerteEchecs);
	}

	@Test
	void rayon5m_precisionSuperieureA5m_rejetePrecisionGps() {
		site.setRayonMetres(5);
		qrEtSiteValides();

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 8.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_PRECISION_GPS);
		assertThat(resp.motifRejet()).contains("±8 m > 5 m");
		verify(alerteEchecs).apresRefus(any(PresencePointage.class));
		verify(alerteEchecs, org.mockito.Mockito.never()).apresRefusTropLoin(any(), any(),
				org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
	}

	@Test
	void precisionNegativeOuNaN_rejetePrecisionGps() {
		qrEtSiteValides();

		PointageResponse neg = pointageService.pointer("collab-1", requete(36.8065, -2.0, false));
		assertThat(neg.statut()).isEqualTo(PointageStatut.REJETE_PRECISION_GPS);
		assertThat(neg.motifRejet()).contains("précision invalide");

		PointageResponse nan = pointageService.pointer("collab-1", requete(36.8065, Double.NaN, false));
		assertThat(nan.statut()).isEqualTo(PointageStatut.REJETE_PRECISION_GPS);
		assertThat(nan.motifRejet()).contains("précision non fournie");
	}

	@Test
	void horsPerimetreProche_10mPourRayon5m_demandeDeSeRapprocher_sansAlerteTropLoin() {
		site.setRayonMetres(5);
		qrEtSiteValides();
		double lat10m = 36.8065 + (10.0 / 111_320.0);

		PointageResponse resp = pointageService.pointer("collab-1", requete(lat10m, 4.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		assertThat(resp.distanceMetres()).isBetween(8.0, 12.0);
		assertThat(resp.motifRejet())
				.contains("Vous êtes hors du périmètre de pointage")
				.contains("pour une zone de 5 m")
				.contains("Rapprochez-vous du point de pointage");
		verify(alerteEchecs).apresRefus(any(PresencePointage.class));
		verify(alerteEchecs, org.mockito.Mockito.never()).apresRefusTropLoin(any(), any(),
				org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
	}

	@Test
	void horsPerimetreBorne50m_exactementSousSeuil_pasDAlerteTropLoin() {
		site.setRayonMetres(5);
		qrEtSiteValides();
		// ~49 m : strictement > 5 m mais <= 50 m (seuil trop loin par défaut)
		double lat49m = 36.8065 + (49.0 / 111_320.0);

		PointageResponse resp = pointageService.pointer("collab-1", requete(lat49m, 4.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		assertThat(resp.motifRejet()).contains("Rapprochez-vous du point de pointage");
		verify(alerteEchecs, org.mockito.Mockito.never()).apresRefusTropLoin(any(), any(),
				org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
	}

	@Test
	void horsPerimetreTropLoin_2_5km_formateEnKmEtAlerteRo() {
		site.setRayonMetres(30);
		qrEtSiteValides();
		double lat2500m = 36.8065 + (2500.0 / 111_320.0);

		PointageResponse resp = pointageService.pointer("collab-1", requete(lat2500m, 10.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		assertThat(resp.motifRejet())
				.contains("Vous êtes trop loin du point de pointage")
				.contains("km pour une zone de 30 m");
		verify(alerteEchecs).apresRefus(any(PresencePointage.class));
		verify(alerteEchecs).apresRefusTropLoin(any(PresencePointage.class),
				org.mockito.ArgumentMatchers.eq(site),
				org.mockito.ArgumentMatchers.eq(30),
				org.mockito.ArgumentMatchers.eq(50));
	}

	@Test
	void siteRayon80m_superieurAuSeuil50m_seuilEffectifEst80m() {
		site.setRayonMetres(80);
		qrEtSiteValides();
		// ~95 m : > max(80, 50) = 80 m -> trop loin + alerte RO avec seuilEffectif=80
		double lat95m = 36.8065 + (95.0 / 111_320.0);

		PointageResponse resp = pointageService.pointer("collab-1", requete(lat95m, 10.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		assertThat(resp.motifRejet()).contains("Vous êtes trop loin du point de pointage");
		verify(alerteEchecs).apresRefusTropLoin(any(PresencePointage.class),
				org.mockito.ArgumentMatchers.eq(site),
				org.mockito.ArgumentMatchers.eq(80),
				org.mockito.ArgumentMatchers.eq(80));
	}

	@Test
	void rejeuIdempotent_refusTropLoin_neRappellePasLAlerteRo() {
		PresencePointage existing = new PresencePointage();
		existing.setId(UUID.randomUUID());
		existing.setCollaborateurId("collab-1");
		existing.setStatut(PointageStatut.REJETE_HORS_ZONE);
		existing.setType(com.hr.presence.domain.PointageType.ENTREE);
		existing.setServerTs(now);
		existing.setSiteId(site.getId());
		existing.setDistanceMetres(1800.0);
		existing.setMotifRejet("Vous êtes trop loin du point de pointage (1,8 km pour une zone de 5 m).");
		existing.setIdempotencyKey("idem-trop-loin");
		when(pointageRepository.findByCollaborateurIdAndIdempotencyKey("collab-1", "idem-trop-loin"))
				.thenReturn(Optional.of(existing));

		CreatePointageRequest req = new CreatePointageRequest(
				validToken, "ENTREE", 36.82, 10.1815, 5.0, now, "device-1", "idem-trop-loin", false);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.id()).isEqualTo(existing.getId());
		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		org.mockito.Mockito.verifyNoInteractions(alerteEchecs);
	}

	// ─── D-P38 : Pointage QR hybride Intérieur + Extérieur ───────────────────

	@Test
	void dP38_siteInterieurPapier_precisionWifi80mPourRayon20m_acceptee() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.INTERIEUR);
		site.setRayonMetres(20);
		qrEtSiteValides();

		// Fix Wi-Fi indoor à ± 80 m (<= 100 m) et distance 0 m <= 20 m -> VALIDE
		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 80.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
	}

	@Test
	void dP38_siteInterieurPapier_precisionSuperieure100m_rejetee() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.INTERIEUR);
		site.setRayonMetres(20);
		qrEtSiteValides();

		PointageResponse resp = pointageService.pointer("collab-1", requete(36.8065, 120.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_PRECISION_GPS);
	}

	@Test
	void dP38_borneEcranInterieur_sansSignalGps_valideeParQrDynamique30s() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.INTERIEUR);
		siteEnModeEcran(2);
		String dyn = qrDynamique.construire(site.getId(), 2, QrDynamiqueService.fenetre(Instant.now()));
		CreatePointageRequest req = new CreatePointageRequest(
				dyn, "ENTREE", null, null, null, now, "device-1", null, false);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
		assertThat(resp.distanceMetres()).isNull();
	}

	@Test
	void dP38_borneEcranInterieur_precisionFaible150m_valideeParQrDynamique30s() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.INTERIEUR);
		siteEnModeEcran(2);
		String dyn = qrDynamique.construire(site.getId(), 2, QrDynamiqueService.fenetre(Instant.now()));
		CreatePointageRequest req = new CreatePointageRequest(
				dyn, "ENTREE", 36.8065, 10.1815, 150.0, now, "device-1", null, false);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
		assertThat(resp.distanceMetres()).isNull();
	}

	@Test
	void dP38_borneEcranInterieur_bonGpsMaisLoin500m_rejeteeHorsZoneEtAlerteRo() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.INTERIEUR);
		site.setRayonMetres(50);
		siteEnModeEcran(2);
		String dyn = qrDynamique.construire(site.getId(), 2, QrDynamiqueService.fenetre(Instant.now()));
		double lat500m = 36.8065 + (500.0 / 111_320.0);
		CreatePointageRequest req = new CreatePointageRequest(
				dyn, "ENTREE", lat500m, 10.1815, 15.0, now, "device-1", null, false);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		verify(alerteEchecs).apresRefusTropLoin(any(PresencePointage.class),
				org.mockito.ArgumentMatchers.eq(site),
				org.mockito.ArgumentMatchers.eq(50),
				org.mockito.ArgumentMatchers.eq(50));
	}

	@Test
	void dP38_borneEcranInterieur_positionSimulee_toujoursRejetee() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.INTERIEUR);
		siteEnModeEcran(2);
		String dyn = qrDynamique.construire(site.getId(), 2, QrDynamiqueService.fenetre(Instant.now()));
		CreatePointageRequest req = new CreatePointageRequest(
				dyn, "ENTREE", null, null, null, now, "device-1", null, true);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_POSITION_SIMULEE);
	}

	@Test
	void dP38_siteExterieurBorneEcran_sansSignalGps_resteRejetee() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.EXTERIEUR);
		site.setRayonMetres(20);
		siteEnModeEcran(2);
		String dyn = qrDynamique.construire(site.getId(), 2, QrDynamiqueService.fenetre(Instant.now()));
		CreatePointageRequest req = new CreatePointageRequest(
				dyn, "ENTREE", null, null, null, now, "device-1", null, false);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_PRECISION_GPS);
	}

	// ─── D-P42 : Compensation d'incertitude GPS combinée strictement bornée ──

	@Test
	void dP42_interieurPapier_distance34_1m_ancrage12m_accuracy18m_valideEtDistanceBrutePersistee() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.INTERIEUR);
		site.setRayonMetres(25);
		site.setPrecisionAncrageMetres(12.0);
		qrEtSiteValides();
		double lat34m1 = 36.8065 + (34.1 / 111_320.0);

		PointageResponse resp = pointageService.pointer("collab-1", requete(lat34m1, 18.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
		assertThat(resp.distanceMetres()).isBetween(33.5, 34.7);
		ArgumentCaptor<PresencePointage> captor = ArgumentCaptor.forClass(PresencePointage.class);
		verify(pointageRepository).save(captor.capture());
		assertThat(captor.getValue().getDistanceMetres()).isBetween(33.5, 34.7);
	}

	@Test
	void dP42_exterieurPapier_distance34_1m_ancrage8m_accuracy18m_margePlafonnee15m_valide() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.EXTERIEUR);
		site.setRayonMetres(25);
		site.setPrecisionAncrageMetres(8.0);
		qrEtSiteValides();
		double lat34m1 = 36.8065 + (34.1 / 111_320.0);

		// Marge plafonnée à min(25 * 0.6, 15) = 15 m → distEff ≈ 19,1 m <= 25 m → VALIDE
		PointageResponse resp = pointageService.pointer("collab-1", requete(lat34m1, 18.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
		assertThat(resp.distanceMetres()).isBetween(33.5, 34.7);
	}

	@Test
	void dP42_interieurPapier_fraude100m_accuracyDegradee80m_margePlafonnee35m_rejeteEtAlerteRo() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.INTERIEUR);
		site.setRayonMetres(25);
		qrEtSiteValides();
		double lat100m = 36.8065 + (100.0 / 111_320.0);

		// Marge plafonnée à 35 m → distEff ≈ 65 m > max(25, 50) = 50 m → trop loin + alerte RO
		PointageResponse resp = pointageService.pointer("collab-1", requete(lat100m, 80.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		assertThat(resp.distanceMetres()).isBetween(98.0, 102.0);
		verify(alerteEchecs).apresRefus(any(PresencePointage.class));
		verify(alerteEchecs).apresRefusTropLoin(any(PresencePointage.class),
				org.mockito.ArgumentMatchers.eq(site),
				org.mockito.ArgumentMatchers.eq(25),
				org.mockito.ArgumentMatchers.eq(50));
	}

	@Test
	void dP42_exterieurPapier_fraude60m_accuracy12m_rejeteHorsZoneEtAlerteEchecs() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.EXTERIEUR);
		site.setRayonMetres(25);
		qrEtSiteValides();
		double lat60m = 36.8065 + (60.0 / 111_320.0);

		// Marge = 12 m → distEff ≈ 48 m : > rayon 25 m (REJETE_HORS_ZONE + apresRefus), mais <= seuilTropLoin 50 m
		PointageResponse resp = pointageService.pointer("collab-1", requete(lat60m, 12.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		assertThat(resp.distanceMetres()).isBetween(58.5, 61.5);
		verify(alerteEchecs).apresRefus(any(PresencePointage.class));
		verify(alerteEchecs, org.mockito.Mockito.never()).apresRefusTropLoin(any(), any(),
				org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
	}

	@Test
	void dP42_interieurEcran_deriveIndoor45m_accuracy20m_valideParSeuilAntiFraude100m() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.INTERIEUR);
		site.setRayonMetres(25);
		siteEnModeEcran(2);
		String dyn = qrDynamique.construire(site.getId(), 2, QrDynamiqueService.fenetre(Instant.now()));
		double lat45m = 36.8065 + (45.0 / 111_320.0);
		CreatePointageRequest req = new CreatePointageRequest(
				dyn, "ENTREE", lat45m, 10.1815, 20.0, now, "device-1", null, false);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.VALIDE);
		assertThat(resp.distanceMetres()).isBetween(44.0, 46.0);
		org.mockito.Mockito.verifyNoInteractions(alerteEchecs);
	}

	@Test
	void dP42_interieurEcran_fraudeWhatsapp180m_accuracy15m_rejeteEtAlerteRo() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.INTERIEUR);
		site.setRayonMetres(25);
		siteEnModeEcran(2);
		String dyn = qrDynamique.construire(site.getId(), 2, QrDynamiqueService.fenetre(Instant.now()));
		double lat180m = 36.8065 + (180.0 / 111_320.0);
		CreatePointageRequest req = new CreatePointageRequest(
				dyn, "ENTREE", lat180m, 10.1815, 15.0, now, "device-1", null, false);

		PointageResponse resp = pointageService.pointer("collab-1", req);

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		assertThat(resp.distanceMetres()).isBetween(178.0, 182.0);
		verify(alerteEchecs).apresRefus(any(PresencePointage.class));
		verify(alerteEchecs).apresRefusTropLoin(any(PresencePointage.class),
				org.mockito.ArgumentMatchers.eq(site),
				org.mockito.ArgumentMatchers.eq(25),
				org.mockito.ArgumentMatchers.eq(50));
	}

	@Test
	void dP42_exterieur_rayon5m_distance10m_accuracy4m_margePlafonnee3m_rejeteSansAlerteTropLoin() {
		site.setTypeLieu(com.hr.presence.domain.TypeLieu.EXTERIEUR);
		site.setRayonMetres(5);
		qrEtSiteValides();
		double lat10m = 36.8065 + (10.0 / 111_320.0);

		// Marge plafonnée à 0.6 × 5 = 3 m → distEff ≈ 7 m > 5 m (REJETE_HORS_ZONE) et <= 50 m (sans alerte trop loin)
		PointageResponse resp = pointageService.pointer("collab-1", requete(lat10m, 4.0, false));

		assertThat(resp.statut()).isEqualTo(PointageStatut.REJETE_HORS_ZONE);
		assertThat(resp.distanceMetres()).isBetween(9.5, 10.5);
		verify(alerteEchecs).apresRefus(any(PresencePointage.class));
		verify(alerteEchecs, org.mockito.Mockito.never()).apresRefusTropLoin(any(), any(),
				org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
	}
}
