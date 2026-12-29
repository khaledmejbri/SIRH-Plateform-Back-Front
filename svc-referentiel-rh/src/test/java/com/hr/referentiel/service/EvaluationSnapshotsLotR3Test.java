package com.hr.referentiel.service;

import com.hr.referentiel.dto.CollaborateurEvaluationSnapshotResponse;
import com.hr.referentiel.dto.FicheEvaluationResponse;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.entity.UniteOrganisation;
import com.hr.referentiel.kafka.CollaborateurCompteDemandePublisher;
import com.hr.referentiel.repository.CollaborateurRepository;
import com.hr.referentiel.repository.UniteOrganisationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Lot R3 — Correctifs B4 et B5 de la revue Carbon High (D-P45). */
@ExtendWith(MockitoExtension.class)
class EvaluationSnapshotsLotR3Test {

	private static final LocalDate AUJOURDHUI = LocalDate.of(2026, 12, 28);
	private static final Clock HORLOGE = Clock.fixed(Instant.parse("2026-12-28T09:00:00Z"), ZoneOffset.UTC);

	@Mock
	private UniteOrganisationRepository uniteRepository;
	@Mock
	private CollaborateurRepository collaborateurRepository;
	@Mock
	private CollaborateurConnecteService collaborateurConnecteService;
	@Mock
	private FamilleMetierService familleMetierService;
	@Mock
	private ObjectProvider<CollaborateurCompteDemandePublisher> publisherProvider;

	private ReferentielRhService service;
	private UniteOrganisation direction;
	private UniteOrganisation departement;
	private UniteOrganisation serviceUnite;
	private UniteOrganisation uniteInactive;
	private Collaborateur manager;
	private Collaborateur collab;

	@BeforeEach
	void setUp() {
		service = new ReferentielRhService(
				uniteRepository,
				collaborateurRepository,
				collaborateurConnecteService,
				familleMetierService,
				publisherProvider,
				HORLOGE);

		direction = new UniteOrganisation();
		direction.setId(UUID.randomUUID());
		direction.setLibelle("Direction Technique");
		direction.setTypeNoeud("Direction");
		direction.setActif(true);

		departement = new UniteOrganisation();
		departement.setId(UUID.randomUUID());
		departement.setLibelle("Département IT");
		departement.setTypeNoeud("Département");
		departement.setParent(direction);
		departement.setActif(true);

		serviceUnite = new UniteOrganisation();
		serviceUnite.setId(UUID.randomUUID());
		serviceUnite.setLibelle("Service Backend");
		serviceUnite.setTypeNoeud("Service");
		serviceUnite.setParent(departement);
		serviceUnite.setActif(true);

		uniteInactive = new UniteOrganisation();
		uniteInactive.setId(UUID.randomUUID());
		uniteInactive.setLibelle("Ancienne Unité");
		uniteInactive.setTypeNoeud("Service");
		uniteInactive.setActif(false);

		manager = new Collaborateur();
		manager.setId(UUID.randomUUID());
		manager.setCompteUtilisateurId(UUID.randomUUID());
		manager.setMatricule("M-100");
		manager.setPrenom("Sami");
		manager.setNom("Haddad");
		manager.setStatut("ACTIF");
		manager.setProfilAcces("RO");
		manager.setFamilleMetierCode("TECH");
		manager.setNiveauSeniorite("SENIOR");
		manager.setDateRecrutement(AUJOURDHUI.minusMonths(36));
		manager.setUnite(serviceUnite);
		serviceUnite.setManager(manager);

		collab = new Collaborateur();
		collab.setId(UUID.randomUUID());
		collab.setCompteUtilisateurId(UUID.randomUUID());
		collab.setMatricule("M-101");
		collab.setPrenom("Amel");
		collab.setNom("Khelifi");
		collab.setStatut("ACTIF");
		collab.setProfilAcces("COLLABORATEUR");
		collab.setFamilleMetierCode("TECH");
		collab.setNiveauSeniorite("CONFIRME");
		collab.setDateRecrutement(AUJOURDHUI.minusMonths(14));
		collab.setUnite(serviceUnite);
		collab.setSuperieur(manager);
		uniteInactive.setManager(collab); // manager uniquement d'une unité inactive -> est_manager = false

		lenient().when(familleMetierService.libelleOuNull("TECH")).thenReturn("Technique");
		lenient().when(familleMetierService.libelleNiveauOuNull("SENIOR")).thenReturn("Senior");
		lenient().when(familleMetierService.libelleNiveauOuNull("CONFIRME")).thenReturn("Confirmé");
	}

	@Test
	@DisplayName("B4 : listerActifsPourEvaluation renseigne les 6 nouveaux champs en 1 seule requête findAll()")
	void listerActifsPourEvaluation_sixNouveauxChampsSansNPlus1() throws Exception {
		when(uniteRepository.findAll()).thenReturn(List.of(direction, departement, serviceUnite, uniteInactive));
		when(collaborateurRepository.findAllActifsWithUnite()).thenReturn(List.of(manager, collab));

		List<CollaborateurEvaluationSnapshotResponse> resultats = service.listerActifsPourEvaluation();

		assertThat(resultats).hasSize(2);
		CollaborateurEvaluationSnapshotResponse snapManager = resultats.get(0);
		assertThat(snapManager.direction()).isEqualTo("Direction Technique");
		assertThat(snapManager.departement()).isEqualTo("Département IT");
		assertThat(snapManager.service()).isEqualTo("Service Backend");
		assertThat(snapManager.typeNoeud()).isEqualTo("SERVICE");
		assertThat(snapManager.ancienneteMois()).isEqualTo(36);
		assertThat(snapManager.estManager()).isTrue();

		CollaborateurEvaluationSnapshotResponse snapCollab = resultats.get(1);
		assertThat(snapCollab.direction()).isEqualTo("Direction Technique");
		assertThat(snapCollab.departement()).isEqualTo("Département IT");
		assertThat(snapCollab.service()).isEqualTo("Service Backend");
		assertThat(snapCollab.typeNoeud()).isEqualTo("SERVICE");
		assertThat(snapCollab.ancienneteMois()).isEqualTo(14);
		assertThat(snapCollab.estManager()).isFalse();

		String json = JsonMapper.builder().build().writeValueAsString(snapManager);
		assertThat(json)
				.contains("\"direction\":\"Direction Technique\"")
				.contains("\"departement\":\"Département IT\"")
				.contains("\"service\":\"Service Backend\"")
				.contains("\"type_noeud\":\"SERVICE\"")
				.contains("\"anciennete_mois\":36")
				.contains("\"est_manager\":true");

		verify(uniteRepository, times(1)).findAll();
	}

	@Test
	@DisplayName("B5 : obtenirFicheEvaluation renseigne les 9 attributs collaborateur en snake_case sans N+1")
	void obtenirFicheEvaluation_neufAttributsCollaborateur() throws Exception {
		when(collaborateurRepository.findDetailById(manager.getId())).thenReturn(Optional.of(manager));
		when(uniteRepository.findAll()).thenReturn(List.of(direction, departement, serviceUnite, uniteInactive));

		Optional<FicheEvaluationResponse> opt = service.obtenirFicheEvaluation(manager.getId());

		assertThat(opt).isPresent();
		FicheEvaluationResponse fiche = opt.get();
		assertThat(fiche.identifiant()).isEqualTo(manager.getId());
		assertThat(fiche.familleMetier()).isEqualTo("TECH");
		assertThat(fiche.niveauSeniorite()).isEqualTo("SENIOR");
		assertThat(fiche.direction()).isEqualTo("Direction Technique");
		assertThat(fiche.departement()).isEqualTo("Département IT");
		assertThat(fiche.service()).isEqualTo("Service Backend");
		assertThat(fiche.profilAcces()).isEqualTo("RO");
		assertThat(fiche.typeNoeud()).isEqualTo("SERVICE");
		assertThat(fiche.ancienneteMois()).isEqualTo(36);
		assertThat(fiche.estManager()).isTrue();

		String json = JsonMapper.builder().build().writeValueAsString(fiche);
		assertThat(json)
				.contains("\"famille_metier\":\"TECH\"")
				.contains("\"niveau_seniorite\":\"SENIOR\"")
				.contains("\"direction\":\"Direction Technique\"")
				.contains("\"departement\":\"Département IT\"")
				.contains("\"service\":\"Service Backend\"")
				.contains("\"profil_acces\":\"RO\"")
				.contains("\"type_noeud\":\"SERVICE\"")
				.contains("\"anciennete_mois\":36")
				.contains("\"est_manager\":true");

		verify(uniteRepository, times(1)).findAll();
	}
}
