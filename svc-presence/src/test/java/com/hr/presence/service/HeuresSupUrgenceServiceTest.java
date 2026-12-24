package com.hr.presence.service;

import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.CollaborateurResolu;
import com.hr.presence.client.ReferentielClient.ValideurPointage;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.domain.PointageType;
import com.hr.presence.domain.StatutHeuresSup;
import com.hr.presence.dto.HeuresSupDtos.CreationUrgenceHeuresSupRequest;
import com.hr.presence.dto.HeuresSupDtos.DemandeHeuresSupResponse;
import com.hr.presence.entity.PresenceHeuresSupBeneficiaire;
import com.hr.presence.entity.PresenceHeuresSupDemande;
import com.hr.presence.entity.PresenceHeuresSupJour;
import com.hr.presence.entity.PresenceHoraireSite;
import com.hr.presence.entity.PresenceSite;
import com.hr.presence.numero.NumeroDemandeService;
import com.hr.presence.numero.PrefixeNumero;
import com.hr.presence.repository.PresenceHeuresSupBeneficiaireRepository;
import com.hr.presence.repository.PresenceHeuresSupDemandeRepository;
import com.hr.presence.repository.PresenceHeuresSupJourRepository;
import com.hr.presence.repository.PresenceHoraireSiteRepository;
import com.hr.presence.repository.PresenceSiteRepository;
import com.hr.presence.security.ActeurResolver;
import com.hr.presence.security.ActeurResolver.Acteur;
import com.hr.presence.security.PresenceAccessService;
import com.hr.presence.service.FenetreHoraireService.DansFenetre;
import com.hr.presence.service.FenetreHoraireService.HorsFenetre;
import com.hr.presence.web.PresenceMetierException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Tests unitaires D-P40 : heures supplémentaires d'urgence (RO D-H03 et RH/ADMIN). */
class HeuresSupUrgenceServiceTest {

	private static final LocalDate MARDI = LocalDate.of(2026, 11, 3);
	private static final Instant MAINTENANT = a(MARDI, 18, 0);

	private final PresenceHeuresSupDemandeRepository demandeRepo = mock(PresenceHeuresSupDemandeRepository.class);
	private final PresenceHeuresSupBeneficiaireRepository benefRepo = mock(PresenceHeuresSupBeneficiaireRepository.class);
	private final PresenceHeuresSupJourRepository jourRepo = mock(PresenceHeuresSupJourRepository.class);
	private final PresenceSiteRepository siteRepo = mock(PresenceSiteRepository.class);
	private final ReferentielClient referentielClient = mock(ReferentielClient.class);
	private final PresenceAccessService accessService = mock(PresenceAccessService.class);
	private final ActeurResolver acteurResolver = mock(ActeurResolver.class);
	private final HeuresSupNotifier notifier = mock(HeuresSupNotifier.class);
	private final HeuresSupReponseMapper mapper = mock(HeuresSupReponseMapper.class);
	private final NumeroDemandeService numeroService = mock(NumeroDemandeService.class);

	private final UUID siteId = UUID.randomUUID();
	private final UUID roFicheId = UUID.randomUUID();
	private final UUID roCompteId = UUID.randomUUID();
	private final UUID collabId = UUID.randomUUID();
	private final UUID collabCompteId = UUID.randomUUID();
	private PresenceSite site;
	private HeuresSupUrgenceService service;

	private static Instant a(LocalDate jour, int heure, int minute) {
		return LocalDateTime.of(jour, LocalTime.of(heure, minute)).atZone(ClockConfig.ZONE_TUNIS).toInstant();
	}

	@BeforeEach
	void setUp() {
		site = new PresenceSite();
		site.setId(siteId);
		site.setLibelle("Siège");
		site.setActif(true);
		when(siteRepo.findById(siteId)).thenReturn(Optional.of(site));
		when(numeroService.attribuer(eq(PrefixeNumero.HS), any())).thenReturn("HS-202611-0099");
		when(demandeRepo.saveAndFlush(any())).thenAnswer(inv -> {
			PresenceHeuresSupDemande d = inv.getArgument(0);
			if (d.getId() == null) d.setId(UUID.randomUUID());
			return d;
		});
		when(benefRepo.save(any())).thenAnswer(inv -> {
			PresenceHeuresSupBeneficiaire b = inv.getArgument(0);
			if (b.getId() == null) b.setId(UUID.randomUUID());
			return b;
		});
		when(jourRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
		when(accessService.currentCompteId()).thenReturn(roCompteId.toString());
		when(referentielClient.monValideurPointage()).thenReturn(
				new ValideurPointage(roFicheId, roCompteId, "Chef Equipe", null, null, null));
		when(referentielClient.resoudreCollaborateurs(List.of(collabId))).thenReturn(List.of(
				new CollaborateurResolu(collabId, collabCompteId, "MAT-1", "Ali Ben", true, null, null, roFicheId, roCompteId)));
		when(mapper.versReponse(any())).thenAnswer(inv -> {
			PresenceHeuresSupDemande d = inv.getArgument(0);
			return new DemandeHeuresSupResponse(d.getId(), d.getReference(), d.getNumero(), d.getStatut(),
					d.getSiteId(), site.getLibelle(), d.getDateDebut(), d.getDateFin(), List.of(d.getDateDebut()),
					d.getOuvertureAvantMinutes(), d.getOuvertureApresMinutes(), d.getDebutPlageTs(),
					d.getMotif(), d.getDemandeurNom(), List.of(), d.isCreeeValidee(), d.getDecideParNom(),
					d.getDecideLe(), null, null, null, null, d.getCreeLe(), d.getWorkflowMode(), null, null, null,
					d.isEstUrgence(), d.getPlageDebutTs(), d.getPlageFinTs());
		});
		service = new HeuresSupUrgenceService(demandeRepo, benefRepo, jourRepo, siteRepo, referentielClient,
				accessService, acteurResolver, notifier, mapper, Clock.fixed(MAINTENANT, ClockConfig.ZONE_TUNIS),
				numeroService);
	}

	@Test
	void roDansPerimetre_creeImmediatementValideeEtNotifieRhEtBeneficiaire() {
		CreationUrgenceHeuresSupRequest req = new CreationUrgenceHeuresSupRequest(
				siteId, List.of(collabId), a(MARDI, 19, 0), a(MARDI, 22, 0), "Maintenance serveur critique");

		DemandeHeuresSupResponse res = service.creerUrgenceRo(req);

		assertThat(res.statut()).isEqualTo(StatutHeuresSup.VALIDEE);
		assertThat(res.estUrgence()).isTrue();
		assertThat(res.plageDebutTs()).isEqualTo(a(MARDI, 19, 0));
		assertThat(res.plageFinTs()).isEqualTo(a(MARDI, 22, 0));
		verify(notifier).urgenceOuverte(any(), any(), any());
		verify(jourRepo, times(1)).save(any(PresenceHeuresSupJour.class));
	}

	@Test
	void plageFranchissantMinuit_creeDeuxLignesJours() {
		CreationUrgenceHeuresSupRequest req = new CreationUrgenceHeuresSupRequest(
				siteId, List.of(collabId), a(MARDI, 22, 0), a(MARDI.plusDays(1), 2, 0), "Incident réseau de nuit");

		service.creerUrgenceRo(req);

		ArgumentCaptor<PresenceHeuresSupJour> captor = ArgumentCaptor.forClass(PresenceHeuresSupJour.class);
		verify(jourRepo, times(2)).save(captor.capture());
		assertThat(captor.getAllValues()).extracting(PresenceHeuresSupJour::getJournee)
				.containsExactlyInAnyOrder(MARDI, MARDI.plusDays(1));
	}

	@Test
	void roHorsPerimetre_403() {
		UUID autreValideur = UUID.randomUUID();
		when(referentielClient.resoudreCollaborateurs(List.of(collabId))).thenReturn(List.of(
				new CollaborateurResolu(collabId, collabCompteId, "MAT-1", "Ali Ben", true, null, null, autreValideur, null)));
		CreationUrgenceHeuresSupRequest req = new CreationUrgenceHeuresSupRequest(
				siteId, List.of(collabId), a(MARDI, 19, 0), a(MARDI, 22, 0), "Maintenance serveur critique");

		assertThatThrownBy(() -> service.creerUrgenceRo(req))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(403);
					assertThat(e.getCode()).isEqualTo("HORS_PERIMETRE");
				});
	}

	@Test
	void roAutoOuverture_403() {
		when(referentielClient.resoudreCollaborateurs(List.of(roFicheId))).thenReturn(List.of(
				new CollaborateurResolu(roFicheId, roCompteId, "MAT-RO", "Chef", true, null, null, UUID.randomUUID(), null)));
		CreationUrgenceHeuresSupRequest req = new CreationUrgenceHeuresSupRequest(
				siteId, List.of(roFicheId), a(MARDI, 19, 0), a(MARDI, 22, 0), "Intervention personnelle");

		assertThatThrownBy(() -> service.creerUrgenceRo(req))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(403);
					assertThat(e.getCode()).isEqualTo("HORS_PERIMETRE");
				});
	}

	@Test
	void adminAutoOuverture_403() {
		when(acteurResolver.avecFiche()).thenReturn(new Acteur(collabCompteId.toString(), collabId.toString(), "rh", "RH"));
		CreationUrgenceHeuresSupRequest req = new CreationUrgenceHeuresSupRequest(
				siteId, List.of(collabId), a(MARDI, 19, 0), a(MARDI, 22, 0), "Intervention personnelle");

		assertThatThrownBy(() -> service.creerUrgenceAdmin(req))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(403);
					assertThat(e.getCode()).isEqualTo("AUTO_VALIDATION_INTERDITE");
				});
	}

	@Test
	void motifTropCourt_400() {
		CreationUrgenceHeuresSupRequest req = new CreationUrgenceHeuresSupRequest(
				siteId, List.of(collabId), a(MARDI, 19, 0), a(MARDI, 22, 0), "Court");

		assertThatThrownBy(() -> service.creerUrgenceRo(req))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(400);
					assertThat(e.getCode()).isEqualTo("MOTIF_TROP_COURT");
				});
	}

	@Test
	void dureeHorsBornes_422() {
		CreationUrgenceHeuresSupRequest tropCourt = new CreationUrgenceHeuresSupRequest(
				siteId, List.of(collabId), a(MARDI, 19, 0), a(MARDI, 19, 20), "Motif valide assez long");
		assertThatThrownBy(() -> service.creerUrgenceRo(tropCourt))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(422);
					assertThat(e.getCode()).isEqualTo("DUREE_URGENCE_INVALIDE");
				});

		CreationUrgenceHeuresSupRequest tropLong = new CreationUrgenceHeuresSupRequest(
				siteId, List.of(collabId), a(MARDI, 18, 0), a(MARDI.plusDays(1), 7, 0), "Motif valide assez long");
		assertThatThrownBy(() -> service.creerUrgenceRo(tropLong))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(422);
					assertThat(e.getCode()).isEqualTo("DUREE_URGENCE_INVALIDE");
				});
	}

	@Test
	void plagePassee_422PlageDejaCommencee() {
		CreationUrgenceHeuresSupRequest req = new CreationUrgenceHeuresSupRequest(
				siteId, List.of(collabId), a(MARDI, 16, 0), a(MARDI, 18, 0), "Motif valide assez long");

		assertThatThrownBy(() -> service.creerUrgenceRo(req))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(422);
					assertThat(e.getCode()).isEqualTo("PLAGE_DEJA_COMMENCEE");
				});
	}

	@Test
	void pointageA20hApres17h_accepteViaPlageUrgenceValidee() {
		PresenceHoraireSiteRepository horaireRepo = mock(PresenceHoraireSiteRepository.class);
		PresenceHeuresSupJourRepository hsJourRepo = mock(PresenceHeuresSupJourRepository.class);
		PresenceHeuresSupDemandeRepository hsDemandeRepo = mock(PresenceHeuresSupDemandeRepository.class);

		PresenceHoraireSite h = new PresenceHoraireSite();
		h.setSiteId(siteId);
		h.setJourSemaine(DayOfWeek.TUESDAY.getValue());
		h.setHeureDebut(LocalTime.of(8, 0));
		h.setHeureFin(LocalTime.of(17, 0));
		when(horaireRepo.findBySiteIdOrderByJourSemaine(siteId)).thenReturn(List.of(h));

		PresenceHeuresSupDemande urgence = new PresenceHeuresSupDemande();
		urgence.setId(UUID.randomUUID());
		urgence.setSiteId(siteId);
		urgence.setStatut(StatutHeuresSup.VALIDEE);
		urgence.setEstUrgence(true);
		urgence.setDateDebut(MARDI);
		urgence.setPlageDebutTs(a(MARDI, 19, 0));
		urgence.setPlageFinTs(a(MARDI, 22, 0));

		PresenceHeuresSupJour j = new PresenceHeuresSupJour();
		j.setDemandeId(urgence.getId());
		j.setSiteId(siteId);
		j.setJournee(MARDI);
		j.setCollaborateurId(collabId.toString());

		when(hsJourRepo.findPourPointeur(eq(siteId), anyCollection(), eq(collabId.toString()))).thenReturn(List.of(j));
		when(hsDemandeRepo.findAllById(anyCollection())).thenReturn(List.of(urgence));

		FenetreHoraireService fenetre = new FenetreHoraireService(horaireRepo, hsJourRepo, hsDemandeRepo);
		site.setToleranceAvantMinutes(30);
		site.setToleranceApresMinutes(30);

		assertThat(fenetre.evaluer(site, collabId.toString(), a(MARDI, 20, 0), PointageType.ENTREE))
				.isInstanceOf(DansFenetre.class);
		assertThat(fenetre.evaluer(site, collabId.toString(), a(MARDI, 22, 15), PointageType.SORTIE))
				.isInstanceOf(DansFenetre.class);
		assertThat(fenetre.evaluer(site, collabId.toString(), a(MARDI, 22, 16), PointageType.SORTIE))
				.isInstanceOf(HorsFenetre.class);
	}
}
