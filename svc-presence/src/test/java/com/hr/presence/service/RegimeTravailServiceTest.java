package com.hr.presence.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.dto.RegimeTravailDtos.RegimeTravailRequest;
import com.hr.presence.dto.RegimeTravailDtos.RegimeTravailResponse;
import com.hr.presence.entity.PresenceRegimeAudit;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceRegimeAuditRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import com.hr.presence.security.PresenceAccessService;
import com.hr.presence.web.PresenceMetierException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RegimeTravailServiceTest {

	private final PresenceRegimeTravailRepository regimeRepository = mock(PresenceRegimeTravailRepository.class);
	private final PresenceCollaborateurRegimeRepository affectationRepository = mock(PresenceCollaborateurRegimeRepository.class);
	private final PresenceRegimeAuditRepository auditRepository = mock(PresenceRegimeAuditRepository.class);
	private final PresenceAccessService accessService = mock(PresenceAccessService.class);
	private RegimeTravailService service;

	@BeforeEach
	void setUp() {
		service = new RegimeTravailService(
				regimeRepository, affectationRepository, auditRepository, accessService, new ObjectMapper());
		when(accessService.currentCompteId()).thenReturn("compte-rh");
		when(accessService.currentActorLabel()).thenReturn("DRH01");
		when(accessService.currentActorRole()).thenReturn("RH");
		when(regimeRepository.saveAndFlush(any())).thenAnswer(inv -> {
			PresenceRegimeTravail r = inv.getArgument(0);
			if (r.getId() == null) {
				r.setId(UUID.randomUUID());
			}
			return r;
		});
	}

	@Test
	void creer_nominalEtAudit_etUniciteCodeLibelle() {
		RegimeTravailRequest req = new RegimeTravailRequest(
				"regime_55h", "Régime 55 h", "Gardiennage", ModeCalculRegime.HEBDOMADAIRE,
				new BigDecimal("55.00"), null, null, new BigDecimal("208.00"),
				new BigDecimal("6.00"), List.of("LUN", "MAR", "MER", "JEU", "VEN", "SAM"), true, 0L);

		when(regimeRepository.existsByCodeIgnoreCase("REGIME_55H")).thenReturn(false);
		when(regimeRepository.findByLibelleIgnoreCaseAndActifTrue("Régime 55 h")).thenReturn(Optional.empty());
		when(regimeRepository.findFirstByEstDefautTrue()).thenReturn(Optional.of(new PresenceRegimeTravail()));

		RegimeTravailResponse res = service.creer(req);
		assertThat(res.code()).isEqualTo("REGIME_55H");
		assertThat(res.heuresJourReference()).isEqualByComparingTo("9.17");
		verify(auditRepository).save(any(PresenceRegimeAudit.class));

		when(regimeRepository.existsByCodeIgnoreCase("REGIME_55H")).thenReturn(true);
		assertThatThrownBy(() -> service.creer(req))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(409);
					assertThat(e.getCode()).isEqualTo("CODE_REGIME_EXISTANT");
				});
	}

	@Test
	void creer_coherenceModeInvalide_422() {
		RegimeTravailRequest reqInvalide = new RegimeTravailRequest(
				"BAD", "Mauvais", null, ModeCalculRegime.FORFAIT_JOURS,
				new BigDecimal("40.00"), 26, null, new BigDecimal("208.00"),
				null, List.of("LUN", "MAR"), false, null);

		assertThatThrownBy(() -> service.creer(reqInvalide))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(422);
					assertThat(e.getCode()).isEqualTo("COHERENCE_MODE_CALCUL");
				});
	}

	@Test
	void modifier_modeFigeSiUtilise_409() {
		UUID id = UUID.randomUUID();
		PresenceRegimeTravail existant = new PresenceRegimeTravail();
		existant.setId(id);
		existant.setCode("REGIME_48H");
		existant.setLibelle("Régime 48 h");
		existant.setModeCalcul(ModeCalculRegime.HEBDOMADAIRE);
		existant.setVersion(1L);

		when(regimeRepository.findById(id)).thenReturn(Optional.of(existant));
		when(affectationRepository.countByRegimeId(id)).thenReturn(3L);

		RegimeTravailRequest req = new RegimeTravailRequest(
				"REGIME_48H", "Régime 48 h", null, ModeCalculRegime.FORFAIT_JOURS,
				null, 26, new BigDecimal("8.00"), new BigDecimal("208.00"),
				new BigDecimal("6.00"), List.of("LUN", "MAR", "MER", "JEU", "VEN", "SAM"), false, 1L);

		assertThatThrownBy(() -> service.modifier(id, req))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(409);
					assertThat(e.getCode()).isEqualTo("REGIME_MODE_FIGE");
				});
	}

	@Test
	void definirDefaut_etProtectionsSuppressionArchivage() {
		UUID idDefaut = UUID.randomUUID();
		PresenceRegimeTravail defaut = new PresenceRegimeTravail();
		defaut.setId(idDefaut);
		defaut.setCode("REGIME_48H");
		defaut.setLibelle("48h");
		defaut.setModeCalcul(ModeCalculRegime.HEBDOMADAIRE);
		defaut.setEstDefaut(true);
		defaut.setActif(true);

		UUID idAutre = UUID.randomUUID();
		PresenceRegimeTravail autre = new PresenceRegimeTravail();
		autre.setId(idAutre);
		autre.setCode("REGIME_40H");
		autre.setLibelle("40h");
		autre.setModeCalcul(ModeCalculRegime.HEBDOMADAIRE);
		autre.setEstDefaut(false);
		autre.setActif(true);

		when(regimeRepository.findById(idDefaut)).thenReturn(Optional.of(defaut));
		when(regimeRepository.findById(idAutre)).thenReturn(Optional.of(autre));
		when(regimeRepository.findFirstByEstDefautTrue()).thenReturn(Optional.of(defaut));
		when(affectationRepository.existsByRegimeId(idAutre)).thenReturn(true);

		assertThatThrownBy(() -> service.archiver(idDefaut))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> assertThat(e.getCode()).isEqualTo("REGIME_DEFAUT_PROTEGE"));
		assertThatThrownBy(() -> service.supprimer(idDefaut))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> assertThat(e.getCode()).isEqualTo("REGIME_DEFAUT_PROTEGE"));
		assertThatThrownBy(() -> service.supprimer(idAutre))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> assertThat(e.getCode()).isEqualTo("REGIME_UTILISE"));

		RegimeTravailResponse nouveauDefaut = service.definirDefaut(idAutre);
		assertThat(nouveauDefaut.estDefaut()).isTrue();
		assertThat(defaut.isEstDefaut()).isFalse();
	}

	@Test
	void modifier_versionManquante_422_VERSION_OBLIGATOIRE() {
		UUID id = UUID.randomUUID();
		PresenceRegimeTravail existant = new PresenceRegimeTravail();
		existant.setId(id);
		existant.setCode("REGIME_48H");
		existant.setLibelle("Régime 48 h");
		existant.setModeCalcul(ModeCalculRegime.HEBDOMADAIRE);
		existant.setVersion(1L);
		when(regimeRepository.findById(id)).thenReturn(Optional.of(existant));

		RegimeTravailRequest reqSansVersion = new RegimeTravailRequest(
				"REGIME_48H", "Régime 48 h", null, ModeCalculRegime.HEBDOMADAIRE,
				new BigDecimal("48.00"), null, new BigDecimal("8.00"), new BigDecimal("208.00"),
				new BigDecimal("6.00"), List.of("LUN", "MAR", "MER", "JEU", "VEN", "SAM"), true, null);

		assertThatThrownBy(() -> service.modifier(id, reqSansVersion))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(422);
					assertThat(e.getCode()).isEqualTo("VERSION_OBLIGATOIRE");
				});
	}
}
