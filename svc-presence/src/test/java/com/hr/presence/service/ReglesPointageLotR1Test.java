package com.hr.presence.service;

import com.hr.commun.societe.SocieteContexte;
import com.hr.presence.client.PresenceWorkflowMoteurClient;
import com.hr.presence.client.PresenceWorkflowMoteurClient.EvaluerLotReglesResponse;
import com.hr.presence.client.PresenceWorkflowMoteurClient.ResultatContexteRegle;
import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.Affectation;
import com.hr.presence.client.ReferentielClient.CollaborateurResolu;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.config.PresenceProperties;
import com.hr.presence.domain.EtatJourHeuresSup;
import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.domain.ModeQr;
import com.hr.presence.domain.PointageStatut;
import com.hr.presence.domain.PointageType;
import com.hr.presence.domain.TypeLieu;
import com.hr.presence.dto.CreatePointageRequest;
import com.hr.presence.dto.HeuresSupDtos.FenetreDuJourResponse;
import com.hr.presence.dto.PageResponse;
import com.hr.presence.dto.PointageResponse;
import com.hr.presence.dto.PolitiquePointageMobileDto;
import com.hr.presence.entity.PresenceCollaborateurRegime;
import com.hr.presence.entity.PresencePointage;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.entity.PresenceSite;
import com.hr.presence.kafka.PresenceEventPublisher;
import com.hr.presence.kafka.ReglesModifieesKafkaListener;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceHeuresSupDemandeRepository;
import com.hr.presence.repository.PresenceHeuresSupJourRepository;
import com.hr.presence.repository.PresenceHoraireSiteRepository;
import com.hr.presence.repository.PresencePointageRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import com.hr.presence.repository.PresenceSiteRepository;
import com.hr.presence.security.PresenceAccessService;
import com.hr.presence.service.TempsTravailCalcul.JourTravail;
import com.hr.presence.web.PresenceMetierException;
import com.hr.presence.web.PresenceMobileController;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests Lot R1 (D-P44) sur la promotion complète de {@code POINTAGE} :
 * {@link PolitiquePointage}, cache Caffeine + Kafka, 3 modes de calcul de journée,
 * pause auto anti double-déduction, grâce retard dynamique, notifications RO/RH,
 * garde {@code 422 PAUSE_DESACTIVEE} et DTO mobile {@code politique_pointage}.
 */
class ReglesPointageLotR1Test {

	private static final UUID SITE_ID = UUID.randomUUID();
	private static final int DUREE_MAX_H = 16;

	private static Instant t(int jour, int heure, int minute) {
		return LocalDateTime.of(2026, 11, jour, heure, minute).atZone(ClockConfig.ZONE_TUNIS).toInstant();
	}

	private static PresencePointage pt(PointageType type, Instant ts) {
		PresencePointage p = new PresencePointage();
		p.setId(UUID.randomUUID());
		p.setCollaborateurId("collab-1");
		p.setSiteId(SITE_ID);
		p.setType(type);
		p.setStatut(PointageStatut.VALIDE);
		p.setServerTs(ts);
		return p;
	}

	// ---- PolitiquePointage -------------------------------------------------------------------------------------

	@Test
	void politiquePointage_depuisActions_bornesEtToMobileDto() {
		assertThat(PolitiquePointage.depuisActions(null)).isEqualTo(PolitiquePointage.STANDARD);

		Map<String, Object> actions = new HashMap<>();
		actions.put("pauses_activees", false);
		actions.put("pause_auto_deduite_minutes", 999); // borné à 240
		actions.put("seuil_pause_auto_heures", "5.5");
		actions.put("mode_calcul_journee", "POINTAGE_UNIQUE_PRESENCE");
		actions.put("duree_journee_forfaitaire_heures", "7.5");
		actions.put("delai_grace_retard_minutes", 250); // borné à 180
		actions.put("notifier_ro", true);
		actions.put("notifier_rh", true);
		actions.put("notifier_types_pointage", List.of("ENTREE", "INCONNU"));
		actions.put("notifier_uniquement_si_retard", true);
		actions.put("canal_notification", "both");

		PolitiquePointage pol = PolitiquePointage.depuisActions(actions);
		assertThat(pol.pausesActivees()).isFalse();
		assertThat(pol.pauseAutoDeduiteMinutes()).isEqualTo(240);
		assertThat(pol.seuilPauseAutoHeures()).isEqualByComparingTo("5.5");
		assertThat(pol.modeCalculJournee()).isEqualTo("POINTAGE_UNIQUE_PRESENCE");
		assertThat(pol.dureeJourneeForfaitaireHeures()).isEqualByComparingTo("7.5");
		assertThat(pol.delaiGraceRetardMinutes()).isEqualTo(180);
		assertThat(pol.notifierRo()).isTrue();
		assertThat(pol.notifierRh()).isTrue();
		assertThat(pol.notifierTypesPointage()).containsExactly("ENTREE");
		assertThat(pol.notifierUniquementSiRetard()).isTrue();
		assertThat(pol.canalNotification()).isEqualTo("BOTH");

		PolitiquePointageMobileDto mobile = pol.toMobileDto();
		assertThat(mobile.pausesActivees()).isFalse();
		assertThat(mobile.sortieRequise()).isFalse();
		assertThat(mobile.modeCalculJournee()).isEqualTo("POINTAGE_UNIQUE_PRESENCE");
		assertThat(mobile.typesAutorises()).containsExactly("ENTREE");
		assertThat(mobile.pauseAutoDeduiteMinutes()).isEqualTo(240);

		// Mode standard -> ENTREE, SORTIE, DEBUT_PAUSE, FIN_PAUSE
		PolitiquePointageMobileDto std = PolitiquePointage.STANDARD.toMobileDto();
		assertThat(std.sortieRequise()).isTrue();
		assertThat(std.typesAutorises()).containsExactly("ENTREE", "SORTIE", "DEBUT_PAUSE", "FIN_PAUSE");
	}

	// ---- TempsTravailCalcul : 3 modes, pause auto, grâce retard -----------------------------------------------

	@Test
	void modePremiereEntreeDerniereSortie_ignorePointagesIntermediaires() {
		PolitiquePointage pol = new PolitiquePointage(
				false, 0, new BigDecimal("6"), PolitiquePointage.MODE_PREMIERE_DERNIERE,
				null, null, false, false, List.of("ENTREE"), false, "WEBSOCKET");

		List<JourTravail> jours = TempsTravailCalcul.regrouper(
				List.of(
						pt(PointageType.ENTREE, t(3, 8, 0)),
						pt(PointageType.ENTREE, t(3, 10, 0)), // doublon intermédiaire ignoré
						pt(PointageType.SORTIE, t(3, 12, 0)), // intermédiaire ignoré
						pt(PointageType.SORTIE, t(3, 17, 0))),
				id -> id, DUREE_MAX_H, Duration.ZERO, (c, s) -> pol, c -> null);

		assertThat(jours).hasSize(1);
		JourTravail j = jours.get(0);
		assertThat(j.paires()).hasSize(1);
		assertThat(j.orphelins()).isEmpty();
		assertThat(j.minutes()).isEqualTo(9 * 60);
		assertThat(TempsTravailCalcul.etat(j, t(4, 0, 0), 60, 0, DUREE_MAX_H)).isEqualTo(EtatJourHeuresSup.COMPLET);
	}

	@Test
	void modePointageUniquePresence_forfaitHoraireEtReference_completDesPremiereEntree() {
		// 1. Durée forfaitaire explicite (7.5 h)
		PolitiquePointage polForfait = new PolitiquePointage(
				false, 0, new BigDecimal("6"), PolitiquePointage.MODE_POINTAGE_UNIQUE,
				new BigDecimal("7.5"), null, false, false, List.of("ENTREE"), false, "WEBSOCKET");
		JourTravail jForfait = TempsTravailCalcul.regrouper(
				List.of(pt(PointageType.ENTREE, t(3, 8, 15))),
				id -> id, DUREE_MAX_H, Duration.ZERO, (c, s) -> polForfait, c -> new BigDecimal("8.00")).get(0);
		assertThat(jForfait.orphelins()).isEmpty();
		assertThat(jForfait.minutes()).isEqualTo(450);
		assertThat(TempsTravailCalcul.etat(jForfait, t(3, 8, 16), 60, 0, DUREE_MAX_H)).isEqualTo(EtatJourHeuresSup.COMPLET);

		// 2. Sans forfaitaire mais avec horaire 08:00-17:00 -> 9 h
		PolitiquePointage polAuto = new PolitiquePointage(
				false, 0, new BigDecimal("6"), PolitiquePointage.MODE_POINTAGE_UNIQUE,
				null, null, false, false, List.of("ENTREE"), false, "WEBSOCKET");
		PresencePointage entreeHoraire = pt(PointageType.ENTREE, t(3, 8, 10));
		entreeHoraire.setHoraireDebutTs(t(3, 8, 0));
		entreeHoraire.setHoraireFinTs(t(3, 17, 0));
		JourTravail jHoraire = TempsTravailCalcul.regrouper(
				List.of(entreeHoraire),
				id -> id, DUREE_MAX_H, Duration.ZERO, (c, s) -> polAuto, c -> new BigDecimal("8.00")).get(0);
		assertThat(jHoraire.orphelins()).isEmpty();
		assertThat(jHoraire.minutes()).isEqualTo(540);

		// 3. Sans forfaitaire ni horaire -> heures_jour_reference (10 h)
		JourTravail jRef = TempsTravailCalcul.regrouper(
				List.of(pt(PointageType.ENTREE, t(3, 8, 0))),
				id -> id, DUREE_MAX_H, Duration.ZERO, (c, s) -> polAuto, c -> new BigDecimal("10.00")).get(0);
		assertThat(jRef.orphelins()).isEmpty();
		assertThat(jRef.minutes()).isEqualTo(600);
	}

	@Test
	void pauseAutoDeduite_antiDoubleDeduction_etDelaiGraceRetardDynamique() {
		// Pause auto 30 min si >= 6 h, pauses activées
		PolitiquePointage pol = new PolitiquePointage(
				true, 30, new BigDecimal("6.00"), PolitiquePointage.MODE_PAIRES_STRICTES,
				null, 20, false, false, List.of("ENTREE"), false, "WEBSOCKET");

		// Cas 1 : pause pointée 15 min < pause auto 30 min -> déduit 30 min (pas 45 min !)
		PresencePointage e1 = pt(PointageType.ENTREE, t(3, 8, 18)); // horaire 08:00, grâce politique = 20 min -> 0 min retard !
		e1.setHoraireDebutTs(t(3, 8, 0));
		e1.setHoraireFinTs(t(3, 16, 18));
		JourTravail j1 = TempsTravailCalcul.regrouper(
				List.of(e1, pt(PointageType.DEBUT_PAUSE, t(3, 12, 0)), pt(PointageType.FIN_PAUSE, t(3, 12, 15)),
						pt(PointageType.SORTIE, t(3, 16, 18))),
				id -> id, DUREE_MAX_H, Duration.ofMinutes(5), (c, s) -> pol, c -> null).get(0);
		assertThat(j1.minutes()).isEqualTo(8 * 60 - 30);
		assertThat(j1.retardMinutes()).isEqualTo(0);

		// Cas 2 : pause pointée 45 min > pause auto 30 min -> déduit 45 min (pas 75 min !)
		JourTravail j2 = TempsTravailCalcul.regrouper(
				List.of(pt(PointageType.ENTREE, t(3, 8, 0)), pt(PointageType.DEBUT_PAUSE, t(3, 12, 0)),
						pt(PointageType.FIN_PAUSE, t(3, 12, 45)), pt(PointageType.SORTIE, t(3, 16, 0))),
				id -> id, DUREE_MAX_H, Duration.ofMinutes(5), (c, s) -> pol, c -> null).get(0);
		assertThat(j2.minutes()).isEqualTo(8 * 60 - 45);

		// Cas 3 : pauses désactivées (pausesActivees=false) + pause auto 30 min -> ignore la pause pointée de 60 min, déduit seulement 30 min
		PolitiquePointage polSansPauses = new PolitiquePointage(
				false, 30, new BigDecimal("6.00"), PolitiquePointage.MODE_PAIRES_STRICTES,
				null, null, false, false, List.of("ENTREE"), false, "WEBSOCKET");
		JourTravail j3 = TempsTravailCalcul.regrouper(
				List.of(pt(PointageType.ENTREE, t(3, 8, 0)), pt(PointageType.DEBUT_PAUSE, t(3, 12, 0)),
						pt(PointageType.FIN_PAUSE, t(3, 13, 0)), pt(PointageType.SORTIE, t(3, 16, 0))),
				id -> id, DUREE_MAX_H, Duration.ZERO, (c, s) -> polSansPauses, c -> null).get(0);
		assertThat(j3.minutes()).isEqualTo(8 * 60 - 30);
	}

	// ---- Cache Caffeine & Kafka invalidation ------------------------------------------------------------------

	@Test
	void cacheCaffeine_eviteAppelsHttp_modeInactif_etInvalidationKafka() {
		PresenceWorkflowMoteurClient wfClient = mock(PresenceWorkflowMoteurClient.class);
		ReglesMetierCachePresence cache = new ReglesMetierCachePresence();
		ReglesPointageService service = new ReglesPointageService(wfClient, null, null, null, null, cache);
		ReglesModifieesKafkaListener listener = new ReglesModifieesKafkaListener(cache);

		UUID collabId = UUID.randomUUID();
		PresenceSite site = new PresenceSite();
		site.setId(SITE_ID);
		site.setCode("SIEGE");
		site.setTypeLieu(TypeLieu.INTERIEUR);
		site.setModeQr(ModeQr.ECRAN);

		String cle = PolitiquePointage.cle(collabId, SITE_ID);
		when(wfClient.evaluerLotRegles(eq("POINTAGE"), anyList())).thenReturn(Optional.of(
				new EvaluerLotReglesResponse(true, "MOTEUR", "REGLES_POINTAGE", 1, "PREMIERE_CORRESPONDANCE",
						Map.of(cle, new ResultatContexteRegle(List.of("R1"), List.of("R1"), false,
								Map.of("pauses_activees", false))))));

		// 1er appel -> miss HTTP ; 2e appel -> hit cache (1 seul appel HTTP)
		assertThat(service.resoudrePourPointage(collabId, site, PointageType.ENTREE, 0).pausesActivees()).isFalse();
		assertThat(service.resoudrePourPointage(collabId, site, PointageType.ENTREE, 0).pausesActivees()).isFalse();
		verify(wfClient, times(1)).evaluerLotRegles(eq("POINTAGE"), anyList());

		// Invalidation Kafka -> prochain appel rappelle svc-workflow
		listener.onReglesModifiees(new ConsumerRecord<>("rh.workflow.regles.modifiees", 0, 1L, "k",
				"{\"objet_type\":\"POINTAGE\"}"));
		when(wfClient.evaluerLotRegles(eq("POINTAGE"), anyList())).thenReturn(Optional.of(
				new EvaluerLotReglesResponse(false, "HERITE", null, null, null, Map.of())));
		assertThat(service.resoudrePourPointage(collabId, site, PointageType.ENTREE, 0).pausesActivees()).isTrue();
		assertThat(service.resoudrePourPointage(collabId, site, PointageType.ENTREE, 0).pausesActivees()).isTrue();
		// Mode inactif mis en cache -> toujours 2 appels au total
		verify(wfClient, times(2)).evaluerLotRegles(eq("POINTAGE"), anyList());
	}

	// ---- NotificationPointageRoService : RO + RH + retard uniquement ------------------------------------------

	@Test
	void notificationUnifiee_roEtRh_uniquementSiRetard() {
		PresenceWorkflowMoteurClient wfClient = mock(PresenceWorkflowMoteurClient.class);
		ReglesPointageService reglesService = mock(ReglesPointageService.class);
		ReferentielClient refClient = mock(ReferentielClient.class);
		PresenceEventPublisher publisher = mock(PresenceEventPublisher.class);
		PresenceSiteRepository siteRepo = mock(PresenceSiteRepository.class);

		try (ExecutorService vt = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().factory())) {
			NotificationPointageRoService notif = new NotificationPointageRoService(wfClient, refClient, publisher, vt);
			notif.setReglesPointageService(reglesService);
			notif.setSiteRepository(siteRepo);

			UUID collabId = UUID.randomUUID();
			UUID roCompteId = UUID.randomUUID();
			when(refClient.resoudreCollaborateurCourt(collabId)).thenReturn(Optional.of(
					new CollaborateurResolu(collabId, UUID.randomUUID(), "M1", "Ali", true,
							null, null, UUID.randomUUID(), roCompteId)));
			when(reglesService.resoudrePourPointage(eq(collabId), any(), eq(PointageType.ENTREE), any()))
					.thenReturn(new PolitiquePointage(
							true, 0, new BigDecimal("6"), PolitiquePointage.MODE_PAIRES_STRICTES,
							null, 10, true, true, List.of("ENTREE"), true, "BOTH"));

			// À l'heure (retard = 5 min <= grâce 10 min) -> AUCUNE notification
			PointageValideCreeEvent aLHeure = new PointageValideCreeEvent(
					UUID.randomUUID(), collabId.toString(), PointageType.ENTREE,
					t(3, 8, 5), SITE_ID, "Siège", null, t(3, 8, 0), 5);
			notif.traiter(aLHeure);
			verify(publisher, never()).notifierAvecCanal(any(), any(), any(), any(), any());

			// En retard (8h15 > 8h00 + 10 min grâce) -> notifie RO ET RH sur BOTH
			PointageValideCreeEvent enRetard = new PointageValideCreeEvent(
					UUID.randomUUID(), collabId.toString(), PointageType.ENTREE,
					t(3, 8, 15), SITE_ID, "Siège", null, t(3, 8, 0), 15);
			notif.traiter(enRetard);
			verify(publisher).notifierAvecCanal(eq("BOTH"), eq(roCompteId.toString()), any(), any(), any());
			verify(publisher).notifierAvecCanal(eq("BOTH"), eq(PresenceEventPublisher.DESTINATAIRE_RH), any(), any(), any());
		}
	}

	// ---- Garde 422 PAUSE_DESACTIVEE & GET /politique-effective & FenetreDuJourResponse ------------------------

	@Test
	void mobileController_pauseDesactivee422_etPolitiqueEffective() {
		PresencePointageService pointageService = mock(PresencePointageService.class);
		FacialIdentiteService identiteService = mock(FacialIdentiteService.class);
		ReglesPointageService reglesService = mock(ReglesPointageService.class);
		QrTokenService qrTokenService = mock(QrTokenService.class);

		PresenceMobileController ctrl = new PresenceMobileController(pointageService, identiteService);
		ctrl.setReglesPointageService(reglesService);
		ctrl.setQrTokenService(qrTokenService);

		UUID ficheId = UUID.randomUUID();
		when(identiteService.resoudreFiche()).thenReturn(ficheId.toString());
		when(qrTokenService.parseAndVerify("qr-ok")).thenReturn(Optional.of(
				new QrTokenService.QrClaims(SITE_ID, 1, UUID.randomUUID(), Instant.now(), Instant.now())));
		PolitiquePointage sansPauses = new PolitiquePointage(
				false, 30, new BigDecimal("6"), PolitiquePointage.MODE_PAIRES_STRICTES,
				null, null, false, false, List.of("ENTREE"), false, "WEBSOCKET");
		when(reglesService.resoudrePourMobile(ficheId, SITE_ID)).thenReturn(sansPauses);

		CreatePointageRequest reqPause = new CreatePointageRequest(
				"qr-ok", "DEBUT_PAUSE", 36.8, 10.1, 5.0, Instant.now(), "dev", "idem-1", false);
		assertThatThrownBy(() -> ctrl.pointer(reqPause))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(422);
					assertThat(e.getCode()).isEqualTo("PAUSE_DESACTIVEE");
				});
		verify(pointageService, never()).pointer(any(), any());

		PolitiquePointageMobileDto dto = ctrl.politiqueEffective(SITE_ID);
		assertThat(dto.pausesActivees()).isFalse();
		assertThat(dto.pauseAutoDeduiteMinutes()).isEqualTo(30);
		assertThat(dto.typesAutorises()).containsExactly("ENTREE", "SORTIE");
	}

	@Test
	void fenetreMobileService_inclutPolitiquePointage() {
		PresenceSiteRepository siteRepo = mock(PresenceSiteRepository.class);
		PresenceHoraireSiteRepository horaireRepo = mock(PresenceHoraireSiteRepository.class);
		PresenceHeuresSupJourRepository jourRepo = mock(PresenceHeuresSupJourRepository.class);
		PresenceHeuresSupDemandeRepository demandeRepo = mock(PresenceHeuresSupDemandeRepository.class);
		QrTokenService qrToken = mock(QrTokenService.class);
		QrDynamiqueService qrDyn = mock(QrDynamiqueService.class);
		PresenceAccessService access = mock(PresenceAccessService.class);
		ReglesPointageService regles = mock(ReglesPointageService.class);

		PresenceSite site = new PresenceSite();
		site.setId(SITE_ID);
		site.setLibelle("Chantier");
		site.setActif(true);
		UUID collabId = UUID.randomUUID();
		when(siteRepo.findById(SITE_ID)).thenReturn(Optional.of(site));
		when(horaireRepo.findBySiteIdOrderByJourSemaine(SITE_ID)).thenReturn(List.of());
		when(qrToken.parseAndVerify("p1.ok")).thenReturn(Optional.of(
				new QrTokenService.QrClaims(SITE_ID, 1, UUID.randomUUID(), Instant.now(), Instant.now())));
		when(access.currentCompteId()).thenReturn(collabId.toString());
		when(regles.resoudrePourPointage(collabId, site, null, null)).thenReturn(new PolitiquePointage(
				false, 45, new BigDecimal("6"), PolitiquePointage.MODE_POINTAGE_UNIQUE,
				null, null, false, false, List.of("ENTREE"), false, "WEBSOCKET"));

		FenetreHoraireService fh = new FenetreHoraireService(horaireRepo, jourRepo, demandeRepo);
		FenetreMobileService service = new FenetreMobileService(
				siteRepo, horaireRepo, qrToken, qrDyn, fh, access, Clock.fixed(t(3, 10, 0), ClockConfig.ZONE_TUNIS));
		service.setReglesPointageService(regles);

		FenetreDuJourResponse resp = service.fenetreDuJour("p1.ok");
		assertThat(resp.politiquePointage()).isNotNull();
		assertThat(resp.politiquePointage().pausesActivees()).isFalse();
		assertThat(resp.politiquePointage().sortieRequise()).isFalse();
		assertThat(resp.politiquePointage().modeCalculJournee()).isEqualTo("POINTAGE_UNIQUE_PRESENCE");
		assertThat(resp.politiquePointage().pauseAutoDeduiteMinutes()).isEqualTo(45);
		assertThat(resp.politiquePointage().typesAutorises()).containsExactly("ENTREE");
	}

	// ---- Corrections revue Carbon High : B3, M2, M3, M4 --------------------------------------------------------

	@Test
	void b3_fenetreMobileAvecCompteIdDifferentDeFicheId_resoutRegimeCadre26j() {
		UUID compteId = UUID.randomUUID();
		UUID ficheId = UUID.randomUUID();
		PresenceSiteRepository siteRepo = mock(PresenceSiteRepository.class);
		PresenceHoraireSiteRepository horaireRepo = mock(PresenceHoraireSiteRepository.class);
		PresenceHeuresSupJourRepository jourRepo = mock(PresenceHeuresSupJourRepository.class);
		PresenceHeuresSupDemandeRepository demandeRepo = mock(PresenceHeuresSupDemandeRepository.class);
		QrTokenService qrToken = mock(QrTokenService.class);
		QrDynamiqueService qrDyn = mock(QrDynamiqueService.class);
		PresenceAccessService access = mock(PresenceAccessService.class);
		PresenceWorkflowMoteurClient wfClient = mock(PresenceWorkflowMoteurClient.class);
		PresenceRegimeTravailRepository regimeRepo = mock(PresenceRegimeTravailRepository.class);
		PresenceCollaborateurRegimeRepository affRepo = mock(PresenceCollaborateurRegimeRepository.class);
		ReferentielClient refClient = mock(ReferentielClient.class);

		PresenceSite site = new PresenceSite();
		site.setId(SITE_ID);
		site.setCode("SIEGE");
		site.setLibelle("Siège");
		site.setActif(true);
		when(siteRepo.findById(SITE_ID)).thenReturn(Optional.of(site));
		when(horaireRepo.findBySiteIdOrderByJourSemaine(SITE_ID)).thenReturn(List.of());
		when(qrToken.parseAndVerify("p1.ok")).thenReturn(Optional.of(
				new QrTokenService.QrClaims(SITE_ID, 1, UUID.randomUUID(), Instant.now(), Instant.now())));
		when(access.currentCompteId()).thenReturn(compteId.toString());

		PresenceRegimeTravail r48 = new PresenceRegimeTravail();
		r48.setId(UUID.randomUUID());
		r48.setCode("REGIME_48H");
		r48.setModeCalcul(ModeCalculRegime.HEBDOMADAIRE);
		r48.setHeuresJourReference(new BigDecimal("8.00"));
		r48.setEstDefaut(true);
		r48.setActif(true);

		PresenceRegimeTravail cadre = new PresenceRegimeTravail();
		cadre.setId(UUID.randomUUID());
		cadre.setCode("CADRE_26J");
		cadre.setModeCalcul(ModeCalculRegime.FORFAIT_JOURS);
		cadre.setForfaitJoursMensuel(26);
		cadre.setHeuresJourReference(new BigDecimal("8.00"));
		cadre.setEstDefaut(false);
		cadre.setActif(true);

		when(regimeRepo.findAll()).thenReturn(List.of(r48, cadre));
		when(refClient.affectations(List.of(compteId))).thenReturn(List.of(
				new Affectation(ficheId, compteId, "M-CADRE", "Cadre", "Dir", "Dep", "Svc")));

		PresenceCollaborateurRegime aff = new PresenceCollaborateurRegime();
		aff.setId(UUID.randomUUID());
		aff.setCollaborateurId(ficheId);
		aff.setRegimeId(cadre.getId());
		aff.setDateDebut(LocalDate.of(2026, 1, 1));
		when(affRepo.findAffectationsSurPeriode(eq(List.of(ficheId)), any(), any())).thenReturn(List.of(aff));

		String cleAttendue = PolitiquePointage.cle(ficheId, SITE_ID);
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<PresenceWorkflowMoteurClient.ContexteRegleTempsTravail>> captor =
				ArgumentCaptor.forClass(List.class);
		when(wfClient.evaluerLotRegles(eq("POINTAGE"), captor.capture())).thenReturn(Optional.of(
				new EvaluerLotReglesResponse(true, "MOTEUR", "REGLES_POINTAGE", 1, "PREMIERE_CORRESPONDANCE",
						Map.of(cleAttendue, new ResultatContexteRegle(List.of("CADRE"), List.of("Cadre"), false,
								Map.of("pauses_activees", false, "mode_calcul_journee", "POINTAGE_UNIQUE_PRESENCE"))))));

		Clock clock = Clock.fixed(t(3, 10, 0), ClockConfig.ZONE_TUNIS);
		ReglesPointageService regles = new ReglesPointageService(
				wfClient, regimeRepo, affRepo, siteRepo, refClient, new ReglesMetierCachePresence(), clock);
		FenetreHoraireService fh = new FenetreHoraireService(horaireRepo, jourRepo, demandeRepo);
		FenetreMobileService service = new FenetreMobileService(siteRepo, horaireRepo, qrToken, qrDyn, fh, access, clock);
		service.setReglesPointageService(regles);

		FenetreDuJourResponse resp = service.fenetreDuJour("p1.ok");
		assertThat(captor.getValue()).singleElement().satisfies(ctx -> {
			assertThat(ctx.cle()).isEqualTo(cleAttendue);
			assertThat(ctx.variables().get("regime_code")).isEqualTo("CADRE_26J");
			assertThat(ctx.variables().get("est_forfait_jours")).isEqualTo(true);
		});
		assertThat(resp.politiquePointage().pausesActivees()).isFalse();
		assertThat(resp.politiquePointage().modeCalculJournee()).isEqualTo("POINTAGE_UNIQUE_PRESENCE");
		assertThat(resp.politiquePointage().sortieRequise()).isFalse();
	}

	@Test
	void m2_qrInvalideEtRejeuIdempotent_laissentPasserVersPointageService() {
		PresencePointageService pointageService = mock(PresencePointageService.class);
		FacialIdentiteService identiteService = mock(FacialIdentiteService.class);
		ReglesPointageService reglesService = mock(ReglesPointageService.class);
		QrTokenService qrTokenService = mock(QrTokenService.class);

		PresenceMobileController ctrl = new PresenceMobileController(pointageService, identiteService);
		ctrl.setReglesPointageService(reglesService);
		ctrl.setQrTokenService(qrTokenService);

		UUID ficheId = UUID.randomUUID();
		when(identiteService.resoudreFiche()).thenReturn(ficheId.toString());

		// 1. QR invalide (siteId == null) -> ne renvoie PAS 422 PAUSE_DESACTIVEE, laisse pointageService rejeter/compter D-P20
		when(qrTokenService.parseAndVerify("qr-invalide")).thenReturn(Optional.empty());
		PointageResponse rejetQr = new PointageResponse(UUID.randomUUID(), PointageStatut.REJETE_QR_INVALIDE,
				PointageType.DEBUT_PAUSE, Instant.now(), null, null, null, "QR invalide",
				ficheId.toString(), null, null, null, null, null, null);
		when(pointageService.pointer(eq(ficheId.toString()), any())).thenReturn(rejetQr);

		CreatePointageRequest reqQrInvalide = new CreatePointageRequest(
				"qr-invalide", "DEBUT_PAUSE", 36.8, 10.1, 5.0, Instant.now(), "dev", "idem-bad", false);
		assertThat(ctrl.pointer(reqQrInvalide).statut()).isEqualTo(PointageStatut.REJETE_QR_INVALIDE);
		verifyNoInteractions(reglesService);

		// 2. Rejeu idempotent sur un site où pausesActivees=false -> laisse passer et retourne 200 VALIDE
		when(qrTokenService.parseAndVerify("qr-ok")).thenReturn(Optional.of(
				new QrTokenService.QrClaims(SITE_ID, 1, UUID.randomUUID(), Instant.now(), Instant.now())));
		when(pointageService.existeRejeuIdempotent(ficheId.toString(), "idem-replay")).thenReturn(true);
		PointageResponse valideReplay = new PointageResponse(UUID.randomUUID(), PointageStatut.VALIDE,
				PointageType.DEBUT_PAUSE, Instant.now(), SITE_ID, 1.0, 5.0, null,
				ficheId.toString(), null, null, null, null, null, null);
		when(pointageService.pointer(eq(ficheId.toString()), any())).thenReturn(valideReplay);

		CreatePointageRequest reqReplay = new CreatePointageRequest(
				"qr-ok", "DEBUT_PAUSE", 36.8, 10.1, 5.0, Instant.now(), "dev", "idem-replay", false);
		assertThat(ctrl.pointer(reqReplay).statut()).isEqualTo(PointageStatut.VALIDE);
		verifyNoInteractions(reglesService);
	}

	@Test
	void m3_cacheNormaliseAucuneEtPurgeDefautLorsInvalidationCiblee() {
		ReglesMetierCachePresence cache = new ReglesMetierCachePresence();
		String emp = "site_code=SIEGE";

		// "AUCUNE", SocieteContexte.AUCUNE et null partagent la même clé _DEFAUT_
		cache.stockerResultat("AUCUNE", "POINTAGE", emp, Map.of("pauses_activees", false));
		assertThat(cache.lireResultat(null, "POINTAGE", emp)).isPresent();
		assertThat(cache.lireResultat(SocieteContexte.AUCUNE.toString(), "POINTAGE", emp)).isPresent();

		cache.stockerResultat("soc-1", "POINTAGE", emp, Map.of("pauses_activees", false));
		cache.stockerResultat("soc-2", "POINTAGE", emp, Map.of("pauses_activees", true));

		// Invalidation ciblée soc-1 -> purge soc-1 ET _DEFAUT_, conserve soc-2 !
		cache.invalider("soc-1", "POINTAGE");
		assertThat(cache.lireResultat("soc-1", "POINTAGE", emp)).isEmpty();
		assertThat(cache.lireResultat(null, "POINTAGE", emp)).isEmpty();
		assertThat(cache.lireResultat("AUCUNE", "POINTAGE", emp)).isEmpty();
		assertThat(cache.lireResultat("soc-2", "POINTAGE", emp)).isPresent();

		// Invalidation "AUCUNE" -> purge tout l'objetType POINTAGE
		cache.invalider(SocieteContexte.AUCUNE.toString(), "POINTAGE");
		assertThat(cache.lireResultat("soc-2", "POINTAGE", emp)).isEmpty();
	}

	@Test
	@SuppressWarnings("unchecked")
	void m4_etatsSequence_pointageUniquePresence_aucuneAnomalieEntreeSansSortie() {
		PresencePointageRepository pointageRepo = mock(PresencePointageRepository.class);
		PresenceSiteRepository siteRepo = mock(PresenceSiteRepository.class);
		PresenceHeuresSupJourRepository hsJourRepo = mock(PresenceHeuresSupJourRepository.class);
		PresenceHeuresSupDemandeRepository hsDemandeRepo = mock(PresenceHeuresSupDemandeRepository.class);
		ReferentielClient refClient = mock(ReferentielClient.class);
		ReglesPointageService reglesPointage = mock(ReglesPointageService.class);

		PresenceProperties props = new PresenceProperties();
		// Horloge fixée 24 h plus tard -> en PAIRES_STRICTES ce serait ENTREE_SANS_SORTIE
		Clock clock = Clock.fixed(t(4, 18, 0), ClockConfig.ZONE_TUNIS);
		TempsTravailService service = new TempsTravailService(
				pointageRepo, siteRepo, hsJourRepo, hsDemandeRepo,
				refClient, props, ParametresTestSupport.depuis(props), clock);
		service.setReglesPointageService(reglesPointage);

		UUID collabId = UUID.randomUUID();
		PresenceSite site = new PresenceSite();
		site.setId(SITE_ID);
		site.setCode("CHANTIER");
		site.setLibelle("Chantier");

		PresencePointage entreeSeule = pt(PointageType.ENTREE, t(3, 8, 0));
		entreeSeule.setCollaborateurId(collabId.toString());

		when(pointageRepo.findAllById(anyList())).thenReturn(List.of(entreeSeule));
		when(pointageRepo.findAll(any(Specification.class), any(Sort.class))).thenReturn(List.of(entreeSeule));
		when(siteRepo.findAllById(any())).thenReturn(List.of(site));
		when(hsJourRepo.findAll(any(Specification.class))).thenReturn(List.of());
		when(refClient.affectations(anyList())).thenReturn(List.of(
				new Affectation(collabId, UUID.randomUUID(), "M1", "Ouvrier", null, null, null)));

		PolitiquePointage unique = new PolitiquePointage(
				false, 0, new BigDecimal("6"), PolitiquePointage.MODE_POINTAGE_UNIQUE,
				new BigDecimal("8"), null, false, false, List.of("ENTREE"), false, "WEBSOCKET");
		when(reglesPointage.resoudreLotPourTempsTravail(any(), any(), any(), any(), any()))
				.thenReturn(Map.of(PolitiquePointage.cle(collabId, SITE_ID), unique));
		when(reglesPointage.heuresJourReference(any(), any())).thenReturn(Map.of());

		PageResponse<PointageResponse> page = new PageResponse<>(
				List.of(new PointageResponse(entreeSeule.getId(), PointageStatut.VALIDE, PointageType.ENTREE,
						entreeSeule.getServerTs(), SITE_ID, null, null, null, collabId.toString(),
						null, null, null, null, null, null)),
				0, 20, 1, 1);

		PageResponse<PointageResponse> annotee = service.annoterSequences(page);
		assertThat(annotee.content()).singleElement()
				.satisfies(p -> assertThat(p.etatSequence()).isNull());
	}
}
