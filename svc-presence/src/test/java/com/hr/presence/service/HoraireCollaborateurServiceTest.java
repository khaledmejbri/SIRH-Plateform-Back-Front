package com.hr.presence.service;

import com.hr.presence.config.ClockConfig;
import com.hr.presence.dto.HoraireCollaborateurDtos.GrilleHoraireCollaborateurRequest;
import com.hr.presence.dto.HoraireCollaborateurDtos.GrilleHoraireCollaborateurResponse;
import com.hr.presence.dto.HoraireCollaborateurDtos.JourHoraireCollaborateurRequest;
import com.hr.presence.entity.PresenceHoraireCollaborateur;
import com.hr.presence.repository.PresenceHoraireCollaborateurRepository;
import com.hr.presence.security.ActeurResolver;
import com.hr.presence.security.ActeurResolver.Acteur;
import com.hr.presence.web.PresenceMetierException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Tests unitaires D-P41 : horaires spécifiques par collaborateur / gardien de nuit. */
class HoraireCollaborateurServiceTest {

	private final PresenceHoraireCollaborateurRepository repository = mock(PresenceHoraireCollaborateurRepository.class);
	private final ActeurResolver acteurResolver = mock(ActeurResolver.class);
	private final Instant maintenant = Instant.parse("2026-11-01T10:00:00Z");
	private HoraireCollaborateurService service;

	@BeforeEach
	void setUp() {
		when(acteurResolver.depuisJwt()).thenReturn(new Acteur("compte-rh", "fiche-rh", "rh.admin", "RH Admin"));
		when(repository.save(any())).thenAnswer(inv -> {
			PresenceHoraireCollaborateur h = inv.getArgument(0);
			if (h.getId() == null) h.setId(UUID.randomUUID());
			return h;
		});
		when(repository.findByCollaborateurIdAndActifTrueOrderByJourSemaineAsc(any())).thenReturn(List.of());
		service = new HoraireCollaborateurService(repository, acteurResolver, Clock.fixed(maintenant, ClockConfig.ZONE_TUNIS));
	}

	@Test
	void gardienDeNuit22h06h_creeEtMarqueDeNuit() {
		UUID collabId = UUID.randomUUID();
		GrilleHoraireCollaborateurRequest req = new GrilleHoraireCollaborateurRequest(
				collabId,
				LocalDate.of(2026, 11, 1),
				null,
				30,
				30,
				List.of(
						new JourHoraireCollaborateurRequest("LUNDI", "22:00", "06:00"),
						new JourHoraireCollaborateurRequest("MARDI", "22:00", "06:00")));

		GrilleHoraireCollaborateurResponse res = service.remplacerGrille(collabId, req);

		assertThat(res.lignes()).hasSize(2);
		assertThat(res.lignes()).allSatisfy(l -> {
			assertThat(l.nuit()).isTrue();
			assertThat(l.debut()).isEqualTo("22:00");
			assertThat(l.fin()).isEqualTo("06:00");
			assertThat(l.updatedBy()).isEqualTo("rh.admin");
		});
	}

	@Test
	void chevauchementNuitVersJourSuivant_422() {
		UUID collabId = UUID.randomUUID();
		GrilleHoraireCollaborateurRequest req = new GrilleHoraireCollaborateurRequest(
				collabId,
				LocalDate.of(2026, 11, 1),
				null,
				60,
				60,
				List.of(
						new JourHoraireCollaborateurRequest("LUNDI", "22:00", "06:00"),
						new JourHoraireCollaborateurRequest("MARDI", "07:00", "15:00")));

		assertThatThrownBy(() -> service.remplacerGrille(collabId, req))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(422);
					assertThat(e.getCode()).isEqualTo("HORAIRES_CHEVAUCHANTS");
				});
	}

	@Test
	void dateFinAvantDateDebut_400() {
		UUID collabId = UUID.randomUUID();
		GrilleHoraireCollaborateurRequest req = new GrilleHoraireCollaborateurRequest(
				collabId,
				LocalDate.of(2026, 11, 10),
				LocalDate.of(2026, 11, 1),
				30,
				30,
				List.of(new JourHoraireCollaborateurRequest("LUNDI", "22:00", "06:00")));

		assertThatThrownBy(() -> service.remplacerGrille(collabId, req))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(400);
					assertThat(e.getCode()).isEqualTo("PERIODE_INVALIDE");
				});
	}

	@Test
	void debutEgalFin_422() {
		UUID collabId = UUID.randomUUID();
		GrilleHoraireCollaborateurRequest req = new GrilleHoraireCollaborateurRequest(
				collabId,
				LocalDate.of(2026, 11, 1),
				null,
				30,
				30,
				List.of(new JourHoraireCollaborateurRequest("LUNDI", "08:00", "08:00")));

		assertThatThrownBy(() -> service.remplacerGrille(collabId, req))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(422);
					assertThat(e.getCode()).isEqualTo("HORAIRE_INVALIDE");
				});
	}

	@Test
	void remplacerGrille_desactiveAnciennesLignesChevauchantes() {
		UUID collabId = UUID.randomUUID();
		PresenceHoraireCollaborateur ancienne = new PresenceHoraireCollaborateur();
		ancienne.setId(UUID.randomUUID());
		ancienne.setCollaborateurId(collabId);
		ancienne.setJourSemaine(1);
		ancienne.setDateDebut(LocalDate.of(2026, 10, 1));
		ancienne.setActif(true);
		when(repository.findByCollaborateurIdAndActifTrueOrderByJourSemaineAsc(collabId)).thenReturn(List.of(ancienne));

		service.remplacerGrille(collabId, new GrilleHoraireCollaborateurRequest(
				collabId, LocalDate.of(2026, 11, 1), null, 30, 30,
				List.of(new JourHoraireCollaborateurRequest("MARDI", "22:00", "06:00"))));

		assertThat(ancienne.isActif()).isFalse();
	}

	@Test
	void desactiverEtSupprimer() {
		UUID id = UUID.randomUUID();
		PresenceHoraireCollaborateur ligne = new PresenceHoraireCollaborateur();
		ligne.setId(id);
		ligne.setCollaborateurId(UUID.randomUUID());
		ligne.setJourSemaine(2);
		ligne.setHeureDebut(java.time.LocalTime.of(22, 0));
		ligne.setHeureFin(java.time.LocalTime.of(6, 0));
		ligne.setDateDebut(LocalDate.of(2026, 11, 1));
		ligne.setActif(true);
		when(repository.findById(id)).thenReturn(Optional.of(ligne));

		assertThat(service.desactiver(id).actif()).isFalse();
		service.supprimer(id);
		verify(repository).delete(ligne);
	}
}
