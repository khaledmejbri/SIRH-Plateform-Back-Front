package com.hr.presence.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.CollaborateurResolu;
import com.hr.presence.client.ReferentielClient.ValideurPointage;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.dto.RegimeTravailDtos.AffecterRegimeRequest;
import com.hr.presence.entity.PresenceCollaborateurRegime;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceRegimeAuditRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import com.hr.presence.security.PresenceAccessService;
import com.hr.presence.web.PresenceMetierException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AffectationRegimeServiceTest {

	private final PresenceCollaborateurRegimeRepository affectationRepository = mock(PresenceCollaborateurRegimeRepository.class);
	private final PresenceRegimeTravailRepository regimeRepository = mock(PresenceRegimeTravailRepository.class);
	private final PresenceRegimeAuditRepository auditRepository = mock(PresenceRegimeAuditRepository.class);
	private final ReferentielClient referentielClient = mock(ReferentielClient.class);
	private final PresenceAccessService accessService = mock(PresenceAccessService.class);
	private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
	private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
	private final Clock clock = Clock.fixed(Instant.parse("2026-11-10T10:00:00Z"), ClockConfig.ZONE_TUNIS);

	private AffectationRegimeService service;
	private UUID roFicheId;
	private UUID collabDansEquipe;
	private UUID collabHorsEquipe;
	private PresenceRegimeTravail r48;
	private PresenceRegimeTravail r55;

	@BeforeEach
	void setUp() {
		when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
		service = new AffectationRegimeService(
				affectationRepository, regimeRepository, auditRepository, referentielClient,
				accessService, jdbcTemplate, txManager, new ObjectMapper(), clock);

		roFicheId = UUID.randomUUID();
		collabDansEquipe = UUID.randomUUID();
		collabHorsEquipe = UUID.randomUUID();

		r48 = new PresenceRegimeTravail();
		r48.setId(UUID.randomUUID());
		r48.setCode("REGIME_48H");
		r48.setLibelle("48h");
		r48.setModeCalcul(ModeCalculRegime.HEBDOMADAIRE);
		r48.setHeuresHebdomadaires(new BigDecimal("48.00"));
		r48.setActif(true);
		r48.setEstDefaut(true);

		r55 = new PresenceRegimeTravail();
		r55.setId(UUID.randomUUID());
		r55.setCode("REGIME_55H");
		r55.setLibelle("55h");
		r55.setModeCalcul(ModeCalculRegime.HEBDOMADAIRE);
		r55.setHeuresHebdomadaires(new BigDecimal("55.00"));
		r55.setActif(true);

		when(regimeRepository.findById(r48.getId())).thenReturn(Optional.of(r48));
		when(regimeRepository.findById(r55.getId())).thenReturn(Optional.of(r55));

		when(accessService.currentCompteId()).thenReturn("compte-ro");
		when(accessService.currentActorLabel()).thenReturn("RO1");
		when(accessService.currentActorRole()).thenReturn("RO");
		when(accessService.isBackofficeEcriture()).thenReturn(false);
		when(accessService.isBackofficeLecture()).thenReturn(false);

		when(referentielClient.monValideurPointage()).thenReturn(
				new ValideurPointage(roFicheId, UUID.randomUUID(), "RO1", null, null, null));
		when(referentielClient.perimetreValidation(roFicheId)).thenReturn(List.of(
				new CollaborateurResolu(collabDansEquipe, UUID.randomUUID(), "COL-1", "Collab 1", true, null, null, roFicheId, null)));
	}

	@Test
	void affecterTemporaireAvecRetour_decoupeEn3TranchesContigues() {
		PresenceCollaborateurRegime existante = new PresenceCollaborateurRegime();
		existante.setId(UUID.randomUUID());
		existante.setCollaborateurId(collabDansEquipe);
		existante.setRegimeId(r48.getId());
		existante.setDateDebut(LocalDate.of(2026, 1, 1));
		existante.setDateFin(null);

		List<PresenceCollaborateurRegime> saved = new ArrayList<>();
		when(affectationRepository.findByCollaborateurIdOrderByDateDebutAsc(collabDansEquipe))
				.thenReturn(List.of(existante));
		when(affectationRepository.saveAndFlush(any())).thenAnswer(inv -> {
			PresenceCollaborateurRegime a = inv.getArgument(0);
			if (a.getId() == null) {
				a.setId(UUID.randomUUID());
			}
			saved.add(a);
			return a;
		});

		AffecterRegimeRequest req = new AffecterRegimeRequest(
				r55.getId(), LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 15), true, "Gardiennage");

		service.affecter(collabDansEquipe, req);

		assertThat(existante.getDateFin()).isEqualTo(LocalDate.of(2026, 11, 8));
		assertThat(saved).hasSize(3);
		assertThat(saved.get(1).getRegimeId()).isEqualTo(r55.getId());
		assertThat(saved.get(1).getDateDebut()).isEqualTo(LocalDate.of(2026, 11, 9));
		assertThat(saved.get(1).getDateFin()).isEqualTo(LocalDate.of(2026, 11, 15));
		assertThat(saved.get(2).getRegimeId()).isEqualTo(r48.getId());
		assertThat(saved.get(2).getDateDebut()).isEqualTo(LocalDate.of(2026, 11, 16));
		assertThat(saved.get(2).getDateFin()).isNull();
	}

	@Test
	void ro_horsPerimetre403_etDateHorsCycle422() {
		AffecterRegimeRequest req = new AffecterRegimeRequest(
				r55.getId(), LocalDate.of(2026, 11, 9), null, false, null);

		assertThatThrownBy(() -> service.affecter(collabHorsEquipe, req))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(403);
					assertThat(e.getCode()).isEqualTo("HORS_PERIMETRE");
				});

		assertThatThrownBy(() -> service.consulterHistorique(collabHorsEquipe))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(403);
					assertThat(e.getCode()).isEqualTo("HORS_PERIMETRE");
				});

		// Cycle courant au 10/11/2026 commence le 01/11/2026 (D-P36) -> 31/10/2026 est refusé pour RO
		AffecterRegimeRequest reqAncienne = new AffecterRegimeRequest(
				r55.getId(), LocalDate.of(2026, 10, 31), null, false, null);
		assertThatThrownBy(() -> service.affecter(collabDansEquipe, reqAncienne))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(422);
					assertThat(e.getCode()).isEqualTo("DATE_HORS_CYCLE_RO");
				});
	}

	@Test
	void debutCycleCourant_suitMoisCivil_etValideMiMoisEtFinDeMois() {
		assertThat(AffectationRegimeService.debutCycleCourant(LocalDate.of(2026, 12, 13)))
				.isEqualTo(LocalDate.of(2026, 12, 1));
		assertThat(AffectationRegimeService.debutCycleCourant(LocalDate.of(2026, 12, 28)))
				.isEqualTo(LocalDate.of(2026, 12, 1));

		Clock clockMiMois = Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ClockConfig.ZONE_TUNIS);
		AffectationRegimeService serviceMiMois = new AffectationRegimeService(
				affectationRepository, regimeRepository, auditRepository, referentielClient,
				accessService, jdbcTemplate, txManager, new ObjectMapper(), clockMiMois);

		when(affectationRepository.findByCollaborateurIdOrderByDateDebutAsc(collabDansEquipe))
				.thenReturn(List.of());
		when(affectationRepository.saveAndFlush(any())).thenAnswer(inv -> {
			PresenceCollaborateurRegime a = inv.getArgument(0);
			if (a.getId() == null) {
				a.setId(UUID.randomUUID());
			}
			return a;
		});

		// 30/11 rejeté au 13/12
		assertThatThrownBy(() -> serviceMiMois.affecter(collabDansEquipe,
				new AffecterRegimeRequest(r55.getId(), LocalDate.of(2026, 11, 30), null, false, null)))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(422);
					assertThat(e.getCode()).isEqualTo("DATE_HORS_CYCLE_RO");
				});

		// 01/12 autorisé au 13/12
		var okMiMois = serviceMiMois.affecter(collabDansEquipe,
				new AffecterRegimeRequest(r55.getId(), LocalDate.of(2026, 12, 1), null, false, null));
		assertThat(okMiMois.dateDebut()).isEqualTo(LocalDate.of(2026, 12, 1));

		// 01/12 autorisé au 28/12 (fin de mois)
		Clock clockFinMois = Clock.fixed(Instant.parse("2026-12-28T10:00:00Z"), ClockConfig.ZONE_TUNIS);
		AffectationRegimeService serviceFinMois = new AffectationRegimeService(
				affectationRepository, regimeRepository, auditRepository, referentielClient,
				accessService, jdbcTemplate, txManager, new ObjectMapper(), clockFinMois);
		var okFinMois = serviceFinMois.affecter(collabDansEquipe,
				new AffecterRegimeRequest(r55.getId(), LocalDate.of(2026, 12, 1), null, false, null));
		assertThat(okFinMois.dateDebut()).isEqualTo(LocalDate.of(2026, 12, 1));
	}

	@Test
	void datesInvalides422_etChevauchement409() {
		AffecterRegimeRequest reqDates = new AffecterRegimeRequest(
				r55.getId(), LocalDate.of(2026, 11, 15), LocalDate.of(2026, 11, 10), false, null);
		assertThatThrownBy(() -> service.affecter(collabDansEquipe, reqDates))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> assertThat(e.getCode()).isEqualTo("DATES_INVALIDES"));

		PresenceCollaborateurRegime existante = new PresenceCollaborateurRegime();
		existante.setId(UUID.randomUUID());
		existante.setCollaborateurId(collabDansEquipe);
		existante.setRegimeId(r48.getId());
		existante.setDateDebut(LocalDate.of(2026, 11, 12));
		when(affectationRepository.findByCollaborateurIdOrderByDateDebutAsc(collabDansEquipe))
				.thenReturn(List.of(existante));

		AffecterRegimeRequest reqChevauche = new AffecterRegimeRequest(
				r55.getId(), LocalDate.of(2026, 11, 10), null, false, null);
		assertThatThrownBy(() -> service.affecter(collabDansEquipe, reqChevauche))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(409);
					assertThat(e.getCode()).isEqualTo("CHEVAUCHEMENT_AFFECTATION");
				});
	}
}
