package com.hr.referentiel.service;

import com.hr.referentiel.domain.ActionWorkflowAdministratif;
import com.hr.referentiel.domain.StatutDemandeAdministrativeRh;
import com.hr.referentiel.domain.TypeDemandeAdministrativeRh;
import com.hr.referentiel.dto.DemandeAdministrativeRhResponse;
import com.hr.referentiel.dto.DemandeAdministrativeSuiviResponse;
import com.hr.referentiel.dto.DemandeAdminWorkflowHistoryResponse;
import com.hr.referentiel.dto.PageReferentielResponse;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.entity.DemandeAdminWorkflowHistory;
import com.hr.referentiel.entity.DemandeAdministrativeRh;
import com.hr.referentiel.entity.UniteOrganisation;
import com.hr.referentiel.kafka.RhNotificationPublisher;
import com.hr.referentiel.repository.CollaborateurRepository;
import com.hr.referentiel.repository.DemandeAdminWorkflowHistoryRepository;
import com.hr.referentiel.repository.DemandeAdministrativeRhRepository;
import com.hr.referentiel.web.ReferentielMetierException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DemandeAdministrativeEquipeServiceTest {

	@Mock
	private DemandeAdministrativeRhRepository demandeRepo;
	@Mock
	private CollaborateurRepository collaborateurRepository;
	@Mock
	private CollaborateurConnecteService collaborateurConnecteService;
	@Mock
	private DemandeAdministrativeValidationService validationService;
	@Mock
	private RhNotificationPublisher notificationPublisher;
	@Mock
	private DemandeAdminWorkflowHistoryRepository workflowHistoryRepository;
	@Mock
	private NumeroLisibleService numeroLisibleService;
	@Mock
	private ParametreService parametreService;
	@Mock
	private CongeDecompteService congeDecompteService;
	@Mock
	private AnnulationCongeService annulationCongeService;
	@Mock
	private ChampsDecideurSolde champsDecideurSolde;
	@Mock
	private AuteurParametreResolver auteurResolver;

	private DemandeAdministrativeRhService service;

	private Jwt jwtRo;
	private UniteOrganisation uniteWeb;
	private UniteOrganisation uniteMobile;
	private Collaborateur roWeb;
	private Collaborateur roMobile;
	private Collaborateur roInactif;
	private Collaborateur collabWeb1;
	private Collaborateur collabWeb2;
	private Collaborateur collabMobile;
	private Collaborateur collabInactif;

	@BeforeEach
	void setUp() {
		service = new DemandeAdministrativeRhService(
				demandeRepo, collaborateurRepository, collaborateurConnecteService, validationService,
				notificationPublisher, workflowHistoryRepository, numeroLisibleService, parametreService,
				congeDecompteService, annulationCongeService, champsDecideurSolde, auteurResolver);

		lenient().when(parametreService.libelleOuInconnu(any(), any())).thenReturn("Libellé");
		lenient().when(parametreService.libelleOuDefaut(any(), any())).thenReturn("Congé annuel");

		jwtRo = Jwt.withTokenValue("tok-ro")
				.header("alg", "none")
				.subject("ro-web")
				.claim("identifiant_utilisateur", UUID.randomUUID().toString())
				.build();

		roWeb = collab("RO-WEB", "Omar", "Belhadj", "ACTIF", null);
		roMobile = collab("RO-MOB", "Salma", "Trabelsi", "ACTIF", null);
		roInactif = collab("RO-OLD", "Ancien", "Manager", "INACTIF", null);

		uniteWeb = unite("Service Web", null, roWeb);
		uniteMobile = unite("Service Mobile", null, roMobile);

		roWeb.setUnite(uniteWeb);
		roMobile.setUnite(uniteMobile);
		roInactif.setUnite(uniteWeb);

		collabWeb1 = collab("COL-1", "Sarra", "Khemiri", "ACTIF", uniteWeb);
		collabWeb2 = collab("COL-2", "Ahmed", "Nasri", "ACTIF", uniteWeb);
		collabMobile = collab("COL-3", "Mariem", "Guesmi", "ACTIF", uniteMobile);
		collabInactif = collab("COL-OLD", "Inactif", "User", "INACTIF", uniteWeb);

		lenient().when(collaborateurConnecteService.exigerCollaborateur(jwtRo)).thenReturn(roWeb);
		lenient().when(collaborateurRepository.findAllActifsWithUnite())
				.thenReturn(List.of(roWeb, roMobile, collabWeb1, collabWeb2, collabMobile));
		lenient().when(collaborateurRepository.findDetailById(collabWeb1.getId())).thenReturn(Optional.of(collabWeb1));
		lenient().when(collaborateurRepository.findDetailById(collabWeb2.getId())).thenReturn(Optional.of(collabWeb2));
		lenient().when(collaborateurRepository.findDetailById(collabMobile.getId())).thenReturn(Optional.of(collabMobile));
		lenient().when(collaborateurRepository.findDetailById(collabInactif.getId())).thenReturn(Optional.of(collabInactif));
	}

	@AfterEach
	void tearDown() {
		SecurityContextHolder.clearContext();
	}

	@Test
	void listerPourEquipe_retourneDemandesValideurAttenduEtDecideesEtMoteurUniquementPourSonEquipe() {
		DemandeAdministrativeRh dAttendue = demande(collabWeb1, roWeb, StatutDemandeAdministrativeRh.EN_VALIDATION_SUPERIEUR,
				TypeDemandeAdministrativeRh.CONGE, null, LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 3));
		DemandeAdministrativeRh dDecidee = demande(collabWeb1, roMobile, StatutDemandeAdministrativeRh.APPROUVEE,
				TypeDemandeAdministrativeRh.AUTORISATION_SORTIE, null, LocalDate.of(2026, 6, 5), LocalDate.of(2026, 6, 5));
		DemandeAdministrativeRh dMoteur = demande(collabWeb2, null, StatutDemandeAdministrativeRh.EN_COURS,
				TypeDemandeAdministrativeRh.ORDRE_MISSION, "MOTEUR", LocalDate.of(2026, 6, 10), LocalDate.of(2026, 6, 12));
		DemandeAdministrativeRh dAutreValideurHerite = demande(collabWeb2, roMobile, StatutDemandeAdministrativeRh.EN_VALIDATION_RRH,
				TypeDemandeAdministrativeRh.CONGE, null, LocalDate.of(2026, 6, 15), LocalDate.of(2026, 6, 16));

		when(demandeRepo.findPourEquipe(Set.of(collabWeb1.getId(), collabWeb2.getId()), null, null))
				.thenReturn(List.of(dAttendue, dDecidee, dMoteur, dAutreValideurHerite));
		when(workflowHistoryRepository.findDemandeIdsAvecDecisionActeur(
				any(),
				eq(List.of(ActionWorkflowAdministratif.VALIDATION_RO, ActionWorkflowAdministratif.REFUS_RO)),
				eq(Set.of(roWeb.getId(), roWeb.getCompteUtilisateurId()))))
				.thenReturn(Set.of(dDecidee.getId()));

		PageReferentielResponse<DemandeAdministrativeRhResponse> res = service.listerPourEquipe(
				jwtRo, null, null, null, null, null, 0, 20);

		assertThat(res.getTotalElements()).isEqualTo(3);
		assertThat(res.getContenu()).extracting(DemandeAdministrativeRhResponse::getIdentifiant)
				.containsExactly(dAttendue.getId(), dDecidee.getId(), dMoteur.getId());
	}

	@Test
	void listerPourEquipe_filtreCollaborateurHorsEquipe_renvoie403HorsPerimetre() {
		List<UUID> horsPerimetre = List.of(
				collabMobile.getId(),
				UUID.randomUUID(),
				collabInactif.getId(),
				roWeb.getId()
		);
		for (UUID cible : horsPerimetre) {
			assertThatThrownBy(() -> service.listerPourEquipe(jwtRo, cible, null, null, null, null, 0, 20))
					.isInstanceOf(ReferentielMetierException.class)
					.satisfies(ex -> {
						ReferentielMetierException rme = (ReferentielMetierException) ex;
						assertThat(rme.getCode()).isEqualTo("HORS_PERIMETRE");
						assertThat(rme.getHttpStatus()).isEqualTo(403);
					});
		}
		verifyNoInteractions(demandeRepo);
	}

	@Test
	void listerPourEquipe_filtreStatutTypeDatesEtPagination() {
		DemandeAdministrativeRh d1 = demande(collabWeb1, roWeb, StatutDemandeAdministrativeRh.EN_VALIDATION_SUPERIEUR,
				TypeDemandeAdministrativeRh.CONGE, null, LocalDate.of(2026, 6, 10), LocalDate.of(2026, 6, 12));
		d1.setCreeLe(Instant.parse("2026-06-03T10:00:00Z"));
		DemandeAdministrativeRh d2 = demande(collabWeb1, roWeb, StatutDemandeAdministrativeRh.EN_VALIDATION_SUPERIEUR,
				TypeDemandeAdministrativeRh.CONGE, null, LocalDate.of(2026, 6, 5), LocalDate.of(2026, 6, 6));
		d2.setCreeLe(Instant.parse("2026-06-02T10:00:00Z"));
		DemandeAdministrativeRh dHorsPeriode = demande(collabWeb1, roWeb, StatutDemandeAdministrativeRh.EN_VALIDATION_SUPERIEUR,
				TypeDemandeAdministrativeRh.CONGE, null, LocalDate.of(2026, 5, 1), LocalDate.of(2026, 5, 2));
		DemandeAdministrativeRh dSansPeriodeDansPlage = demande(collabWeb1, roWeb, StatutDemandeAdministrativeRh.EN_VALIDATION_SUPERIEUR,
				TypeDemandeAdministrativeRh.CONGE, null, null, null);
		dSansPeriodeDansPlage.setCreeLe(Instant.parse("2026-06-01T23:30:00Z")); // 02/06 en Africa/Tunis

		when(demandeRepo.findPourEquipe(
				Set.of(collabWeb1.getId()),
				StatutDemandeAdministrativeRh.EN_VALIDATION_SUPERIEUR,
				TypeDemandeAdministrativeRh.CONGE))
				.thenReturn(List.of(d1, d2, dHorsPeriode, dSansPeriodeDansPlage));
		when(workflowHistoryRepository.findDemandeIdsAvecDecisionActeur(any(), any(), any())).thenReturn(Set.of());

		PageReferentielResponse<DemandeAdministrativeRhResponse> p0 = service.listerPourEquipe(
				jwtRo, collabWeb1.getId(),
				StatutDemandeAdministrativeRh.EN_VALIDATION_SUPERIEUR,
				TypeDemandeAdministrativeRh.CONGE,
				LocalDate.of(2026, 6, 2), LocalDate.of(2026, 6, 11),
				0, 2);

		assertThat(p0.getTotalElements()).isEqualTo(3);
		assertThat(p0.getTotalPages()).isEqualTo(2);
		assertThat(p0.getPage()).isEqualTo(0);
		assertThat(p0.getTaille()).isEqualTo(2);
		assertThat(p0.getContenu()).extracting(DemandeAdministrativeRhResponse::getIdentifiant)
				.containsExactly(d1.getId(), d2.getId());

		PageReferentielResponse<DemandeAdministrativeRhResponse> p1 = service.listerPourEquipe(
				jwtRo, collabWeb1.getId(),
				StatutDemandeAdministrativeRh.EN_VALIDATION_SUPERIEUR,
				TypeDemandeAdministrativeRh.CONGE,
				LocalDate.of(2026, 6, 2), LocalDate.of(2026, 6, 11),
				1, 2);

		assertThat(p1.getTotalElements()).isEqualTo(3);
		assertThat(p1.getContenu()).extracting(DemandeAdministrativeRhResponse::getIdentifiant)
				.containsExactly(dSansPeriodeDansPlage.getId());
	}

	@Test
	void listerPourEquipe_datesInvalides_renvoie400() {
		assertThatThrownBy(() -> service.listerPourEquipe(
				jwtRo, null, null, null,
				LocalDate.of(2026, 6, 10), LocalDate.of(2026, 6, 5), 0, 20))
				.isInstanceOf(ReferentielMetierException.class)
				.satisfies(ex -> {
					ReferentielMetierException rme = (ReferentielMetierException) ex;
					assertThat(rme.getCode()).isEqualTo("DATES_INVALIDES");
					assertThat(rme.getHttpStatus()).isEqualTo(400);
				});
		verifyNoInteractions(demandeRepo);
	}

	@Test
	void listerPourEquipe_equipeVide_renvoiePageVide() {
		Collaborateur sansEquipe = collab("COL-X", "Sans", "Equipe", "ACTIF", uniteWeb);
		Jwt jwtSansEquipe = Jwt.withTokenValue("tok-se").header("alg", "none").subject("se").build();
		when(collaborateurConnecteService.exigerCollaborateur(jwtSansEquipe)).thenReturn(sansEquipe);

		PageReferentielResponse<DemandeAdministrativeRhResponse> res = service.listerPourEquipe(
				jwtSansEquipe, null, null, null, null, null, 0, 20);

		assertThat(res.getContenu()).isEmpty();
		assertThat(res.getTotalElements()).isZero();
		assertThat(res.getTotalPages()).isZero();
		verifyNoInteractions(demandeRepo);
	}

	@Test
	void obtenirSuiviHistorique_autoriseValideurAttenduEtDecideurHistoriqueEtValideurLiveModeMoteur() {
		// 1. Snapshot valideurAttendu
		DemandeAdministrativeRh dAttendue = demande(collabWeb1, roWeb, StatutDemandeAdministrativeRh.EN_VALIDATION_SUPERIEUR,
				TypeDemandeAdministrativeRh.CONGE, null, LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 2));
		// 2. Décideur historique (valideurAttendu différent)
		DemandeAdministrativeRh dHistorique = demande(collabMobile, roMobile, StatutDemandeAdministrativeRh.APPROUVEE,
				TypeDemandeAdministrativeRh.CONGE, null, LocalDate.of(2026, 6, 3), LocalDate.of(2026, 6, 4));
		// 3. Mode MOTEUR (valideurAttendu == null, demandeur actif dans l'équipe D-H03 de roWeb)
		DemandeAdministrativeRh dMoteur = demande(collabWeb1, null, StatutDemandeAdministrativeRh.EN_COURS,
				TypeDemandeAdministrativeRh.ORDRE_MISSION, "MOTEUR", LocalDate.of(2026, 6, 5), LocalDate.of(2026, 6, 6));

		when(demandeRepo.findById(dAttendue.getId())).thenReturn(Optional.of(dAttendue));
		when(demandeRepo.findById(dHistorique.getId())).thenReturn(Optional.of(dHistorique));
		when(demandeRepo.findById(dMoteur.getId())).thenReturn(Optional.of(dMoteur));

		when(workflowHistoryRepository.existsByDemandeAdministrativeIdAndActionInAndActeurIdentifiantIn(
				eq(dHistorique.getId()), any(), any())).thenReturn(true);
		when(workflowHistoryRepository.existsByDemandeAdministrativeIdAndActionInAndActeurIdentifiantIn(
				eq(dMoteur.getId()), any(), any())).thenReturn(false);

		DemandeAdminWorkflowHistory hist = new DemandeAdminWorkflowHistory();
		hist.setId(UUID.randomUUID());
		hist.setAction(ActionWorkflowAdministratif.CREATION_DEMANDE);
		hist.setDateAction(Instant.now());
		when(workflowHistoryRepository.findByDemandeAdministrativeIdOrderByDateActionAsc(any()))
				.thenReturn(List.of(hist));

		for (UUID id : List.of(dAttendue.getId(), dHistorique.getId(), dMoteur.getId())) {
			DemandeAdministrativeRhResponse detail = service.obtenir(id, jwtRo, false);
			DemandeAdministrativeSuiviResponse suivi = service.suivi(id, jwtRo, false);
			List<DemandeAdminWorkflowHistoryResponse> historique = service.obtenirHistorique(id, jwtRo, false);

			assertThat(detail.getIdentifiant()).isEqualTo(id);
			assertThat(suivi.getIdentifiant()).isEqualTo(id);
			assertThat(historique).hasSize(1);
		}
	}

	@Test
	void obtenirSuiviHistorique_refuseAutreRoEtTiers_renvoie403() {
		DemandeAdministrativeRh dAutreHerite = demande(collabMobile, roMobile, StatutDemandeAdministrativeRh.EN_VALIDATION_SUPERIEUR,
				TypeDemandeAdministrativeRh.CONGE, null, LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 2));
		DemandeAdministrativeRh dAutreMoteur = demande(collabMobile, null, StatutDemandeAdministrativeRh.EN_COURS,
				TypeDemandeAdministrativeRh.ORDRE_MISSION, "MOTEUR", LocalDate.of(2026, 6, 3), LocalDate.of(2026, 6, 4));
		DemandeAdministrativeRh dEquipeMoteur = demande(collabWeb1, null, StatutDemandeAdministrativeRh.EN_COURS,
				TypeDemandeAdministrativeRh.ORDRE_MISSION, "MOTEUR", LocalDate.of(2026, 6, 5), LocalDate.of(2026, 6, 6));

		when(demandeRepo.findById(dAutreHerite.getId())).thenReturn(Optional.of(dAutreHerite));
		when(demandeRepo.findById(dAutreMoteur.getId())).thenReturn(Optional.of(dAutreMoteur));
		when(demandeRepo.findById(dEquipeMoteur.getId())).thenReturn(Optional.of(dEquipeMoteur));
		when(workflowHistoryRepository.existsByDemandeAdministrativeIdAndActionInAndActeurIdentifiantIn(any(), any(), any()))
				.thenReturn(false);

		for (UUID id : List.of(dAutreHerite.getId(), dAutreMoteur.getId())) {
			assertThatThrownBy(() -> service.obtenir(id, jwtRo, false)).isInstanceOf(AccessDeniedException.class);
			assertThatThrownBy(() -> service.suivi(id, jwtRo, false)).isInstanceOf(AccessDeniedException.class);
			assertThatThrownBy(() -> service.obtenirHistorique(id, jwtRo, false)).isInstanceOf(AccessDeniedException.class);
		}

		// RO inactif ne passe pas la branche D-H03 en mode MOTEUR
		Jwt jwtInactif = Jwt.withTokenValue("tok-inactif").header("alg", "none").subject("inactif").build();
		when(collaborateurConnecteService.exigerCollaborateur(jwtInactif)).thenReturn(roInactif);
		assertThatThrownBy(() -> service.obtenir(dEquipeMoteur.getId(), jwtInactif, false))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.suivi(dEquipeMoteur.getId(), jwtInactif, false))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.obtenirHistorique(dEquipeMoteur.getId(), jwtInactif, false))
				.isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void obtenir_neFuitePasSoldeHorsEtapeEnCours() {
		SoldeCongeService soldeService = mock(SoldeCongeService.class);
		when(soldeService.acquisGroupes(any())).thenReturn(Map.of(collabWeb1.getId(), new BigDecimal("18.0")));
		when(soldeService.reservesGroupes(any())).thenReturn(Map.of(collabWeb1.getId(), new BigDecimal("2.0")));
		ChampsDecideurSolde vraiChampsSolde = new ChampsDecideurSolde(
				collaborateurConnecteService,
				soldeService,
				Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC));
		DemandeAdministrativeRhService serviceAvecSolde = new DemandeAdministrativeRhService(
				demandeRepo, collaborateurRepository, collaborateurConnecteService, validationService,
				notificationPublisher, workflowHistoryRepository, numeroLisibleService, parametreService,
				congeDecompteService, annulationCongeService, vraiChampsSolde, auteurResolver);

		SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
				jwtRo, List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_RO"))));
		when(collaborateurConnecteService.resoudre(jwtRo)).thenReturn(Optional.of(roWeb));

		DemandeAdministrativeRh dEnCoursRo = demandeCongeAnnuel(collabWeb1, roWeb,
				StatutDemandeAdministrativeRh.EN_VALIDATION_SUPERIEUR, null);
		DemandeAdministrativeRh dApprouvee = demandeCongeAnnuel(collabWeb1, roWeb,
				StatutDemandeAdministrativeRh.APPROUVEE, null);
		DemandeAdministrativeRh dMoteur = demandeCongeAnnuel(collabWeb1, null,
				StatutDemandeAdministrativeRh.EN_COURS, "MOTEUR");

		when(demandeRepo.findById(dEnCoursRo.getId())).thenReturn(Optional.of(dEnCoursRo));
		when(demandeRepo.findById(dApprouvee.getId())).thenReturn(Optional.of(dApprouvee));
		when(demandeRepo.findById(dMoteur.getId())).thenReturn(Optional.of(dMoteur));
		when(workflowHistoryRepository.existsByDemandeAdministrativeIdAndActionInAndActeurIdentifiantIn(any(), any(), any()))
				.thenReturn(false);

		DemandeAdministrativeRhResponse respEnCours = serviceAvecSolde.obtenir(dEnCoursRo.getId(), jwtRo, false);
		assertThat(respEnCours.getSoldeDisponibleDemandeur()).isEqualByComparingTo("18.0");
		assertThat(respEnCours.getSoldeApresDemande()).isEqualByComparingTo("16.0");

		DemandeAdministrativeRhResponse respApprouvee = serviceAvecSolde.obtenir(dApprouvee.getId(), jwtRo, false);
		assertThat(respApprouvee.getSoldeDisponibleDemandeur()).isNull();
		assertThat(respApprouvee.getSoldeApresDemande()).isNull();

		DemandeAdministrativeRhResponse respMoteur = serviceAvecSolde.obtenir(dMoteur.getId(), jwtRo, false);
		assertThat(respMoteur.getSoldeDisponibleDemandeur()).isNull();
		assertThat(respMoteur.getSoldeApresDemande()).isNull();
	}

	private static UniteOrganisation unite(String libelle, UniteOrganisation parent, Collaborateur manager) {
		UniteOrganisation u = new UniteOrganisation();
		u.setId(UUID.randomUUID());
		u.setCode(libelle.toUpperCase());
		u.setLibelle(libelle);
		u.setParent(parent);
		u.setManager(manager);
		u.setActif(true);
		return u;
	}

	private static Collaborateur collab(String matricule, String prenom, String nom, String statut, UniteOrganisation unite) {
		Collaborateur c = new Collaborateur();
		c.setId(UUID.randomUUID());
		c.setMatricule(matricule);
		c.setPrenom(prenom);
		c.setNom(nom);
		c.setStatut(statut);
		c.setCompteUtilisateurId(UUID.randomUUID());
		c.setUnite(unite);
		return c;
	}

	private static DemandeAdministrativeRh demande(
			Collaborateur demandeur,
			Collaborateur valideurAttendu,
			StatutDemandeAdministrativeRh statut,
			TypeDemandeAdministrativeRh type,
			String workflowMode,
			LocalDate debut,
			LocalDate fin) {
		DemandeAdministrativeRh d = new DemandeAdministrativeRh();
		d.setId(UUID.randomUUID());
		d.setNumero("DEM-202606-" + UUID.randomUUID().toString().substring(0, 4).toUpperCase());
		d.setDemandeur(demandeur);
		d.setValideurAttendu(valideurAttendu);
		d.setStatut(statut);
		d.setTypeDemande(type);
		d.setWorkflowMode(workflowMode);
		d.setPeriodeDebut(debut);
		d.setPeriodeFin(fin);
		d.setContenu(Map.of("motif", "Test"));
		d.setCreeLe(Instant.parse("2026-06-01T08:00:00Z"));
		return d;
	}

	private static DemandeAdministrativeRh demandeCongeAnnuel(
			Collaborateur demandeur,
			Collaborateur valideurAttendu,
			StatutDemandeAdministrativeRh statut,
			String workflowMode) {
		DemandeAdministrativeRh d = demande(demandeur, valideurAttendu, statut,
				TypeDemandeAdministrativeRh.CONGE, workflowMode,
				LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 2));
		d.setContenu(Map.of("type_conge", "ANNUEL"));
		d.setJoursDecomptes(new BigDecimal("2.0"));
		return d;
	}
}
