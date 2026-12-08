package com.hr.presence.service;

import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.CollaborateurResolu;
import com.hr.presence.client.ReferentielClient.ValideurPointage;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import com.hr.presence.web.PresenceMetierException;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PresenceEquipeWebServiceTest {

	@Test
	void exporterTempsTravail_listeMixteAvecIdHorsPerimetre_403SansAppelerExcel() {
		ReferentielClient referentielClient = mock(ReferentielClient.class);
		PresenceRegimeTravailRepository regimeRepo = mock(PresenceRegimeTravailRepository.class);
		PresenceCollaborateurRegimeRepository affRepo = mock(PresenceCollaborateurRegimeRepository.class);
		TempsTravailService tempsTravailService = mock(TempsTravailService.class);
		TempsTravailExcelService excelService = mock(TempsTravailExcelService.class);
		PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
		Clock clock = Clock.fixed(Instant.parse("2026-11-15T10:00:00Z"), ClockConfig.ZONE_TUNIS);

		PresenceEquipeWebService service = new PresenceEquipeWebService(
				referentielClient, regimeRepo, affRepo, tempsTravailService, excelService, txManager, clock);

		UUID roFicheId = UUID.randomUUID();
		UUID collabEquipe = UUID.randomUUID();
		UUID collabHorsEquipe = UUID.randomUUID();

		when(referentielClient.monValideurPointage()).thenReturn(
				new ValideurPointage(roFicheId, UUID.randomUUID(), "RO1", null, null, null));
		when(referentielClient.perimetreValidation(roFicheId)).thenReturn(List.of(
				new CollaborateurResolu(collabEquipe, UUID.randomUUID(), "MAT-1", "Collab 1",
						true, null, null, roFicheId, null)));

		assertThatThrownBy(() -> service.exporterTempsTravail(
				YearMonth.of(2026, 11), List.of(collabEquipe, collabHorsEquipe), null, null))
				.isInstanceOfSatisfying(PresenceMetierException.class, e -> {
					assertThat(e.getHttpStatus()).isEqualTo(403);
					assertThat(e.getCode()).isEqualTo("HORS_PERIMETRE");
				});

		verifyNoInteractions(excelService);
	}
}
