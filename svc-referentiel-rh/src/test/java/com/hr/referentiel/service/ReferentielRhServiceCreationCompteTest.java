package com.hr.referentiel.service;

import com.hr.referentiel.dto.CollaborateurCreationRequest;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.entity.UniteOrganisation;
import com.hr.referentiel.kafka.CollaborateurCompteDemandeEvent;
import com.hr.referentiel.kafka.CollaborateurCompteDemandePublisher;
import com.hr.referentiel.repository.CollaborateurRepository;
import com.hr.referentiel.repository.UniteOrganisationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferentielRhServiceCreationCompteTest {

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

	@Mock
	private CollaborateurCompteDemandePublisher publisher;

	private ReferentielRhService service;
	private UniteOrganisation unite;

	@BeforeEach
	void setUp() {
		service = new ReferentielRhService(
				uniteRepository, collaborateurRepository, collaborateurConnecteService,
				familleMetierService, publisherProvider);

		unite = new UniteOrganisation();
		unite.setId(UUID.randomUUID());
		unite.setCode("IT");
		unite.setLibelle("Informatique");

		when(uniteRepository.findById(unite.getId())).thenReturn(Optional.of(unite));
		when(collaborateurRepository.existsByMatriculeIgnoreCase("M-SEC003")).thenReturn(false);
		when(collaborateurRepository.save(any(Collaborateur.class))).thenAnswer(inv -> {
			Collaborateur c = inv.getArgument(0);
			if (c.getId() == null) {
				c.setId(UUID.randomUUID());
			}
			return c;
		});
		when(publisherProvider.getIfAvailable()).thenReturn(publisher);
	}

	@AfterEach
	void tearDown() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	@Test
	@DisplayName("SIRH-SEC-003 : création manuelle sans mot_de_passe_initial publie motDePasseInitial=null et motDePasseGenere=true sur Kafka")
	void creerCollaborateur_sansMotDePasseInitial_publieNullEtGenereTrue() {
		TransactionSynchronizationManager.initSynchronization();
		try {
			CollaborateurCreationRequest req = new CollaborateurCreationRequest();
			req.setMatricule("M-SEC003");
			req.setPrenom("Ada");
			req.setNom("Lovelace");
			req.setCourrielProfessionnel("ada@rh.test");
			req.setStatut("ACTIF");
			req.setProfilAcces("COLLABORATEUR");
			req.setUniteIdentifiant(unite.getId());

			var response = service.creerCollaborateur(req);

			TransactionSynchronizationManager.getSynchronizations()
					.forEach(TransactionSynchronization::afterCommit);

			ArgumentCaptor<CollaborateurCompteDemandeEvent> captor =
					ArgumentCaptor.forClass(CollaborateurCompteDemandeEvent.class);
			verify(publisher).publishAsyncAfterCommit(eq(response.getIdentifiant().toString()), captor.capture());

			CollaborateurCompteDemandeEvent event = captor.getValue();
			assertThat(event.motDePasseInitial()).isNull();
			assertThat(event.genereLeMotDePasse()).isTrue();
			assertThat(event.operation()).isEqualTo(CollaborateurCompteDemandeEvent.OPERATION_CREATION);
		} finally {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	@Test
	@DisplayName("SIRH-SEC-003 : même si mot_de_passe_initial est envoyé par un appelant, il n'est jamais sérialisé sur Kafka")
	void creerCollaborateur_avecMotDePasseInitialFourni_jamaisPublieSurKafka() {
		TransactionSynchronizationManager.initSynchronization();
		try {
			CollaborateurCreationRequest req = new CollaborateurCreationRequest();
			req.setMatricule("M-SEC003");
			req.setPrenom("Ada");
			req.setNom("Lovelace");
			req.setCourrielProfessionnel("ada@rh.test");
			req.setStatut("ACTIF");
			req.setProfilAcces("COLLABORATEUR");
			req.setUniteIdentifiant(unite.getId());
			req.setMotDePasseInitial("MotDePasseEnClair123!");

			var response = service.creerCollaborateur(req);

			TransactionSynchronizationManager.getSynchronizations()
					.forEach(TransactionSynchronization::afterCommit);

			ArgumentCaptor<CollaborateurCompteDemandeEvent> captor =
					ArgumentCaptor.forClass(CollaborateurCompteDemandeEvent.class);
			verify(publisher).publishAsyncAfterCommit(eq(response.getIdentifiant().toString()), captor.capture());

			CollaborateurCompteDemandeEvent event = captor.getValue();
			assertThat(event.motDePasseInitial()).isNull();
			assertThat(event.genereLeMotDePasse()).isTrue();
		} finally {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}
}
