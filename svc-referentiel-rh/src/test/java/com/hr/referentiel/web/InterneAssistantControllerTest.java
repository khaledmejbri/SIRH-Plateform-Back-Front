package com.hr.referentiel.web;

import com.hr.referentiel.dto.SyntheseAssistantDto;
import com.hr.referentiel.dto.SyntheseAssistantDto.DemandeRecenteAssistantDto;
import com.hr.referentiel.dto.SyntheseAssistantDto.SoldeAssistantDto;
import com.hr.referentiel.service.SyntheseAssistantService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InterneAssistantControllerTest {

	private final SyntheseAssistantService service = mock(SyntheseAssistantService.class);
	private final InterneAssistantController controller =
			new InterneAssistantController(service, "secret-partage");

	@Test
	void sansJeton_401_serviceNonAppele() {
		UUID compteId = UUID.randomUUID();
		assertThat(controller.syntheseAssistant(null, compteId).getStatusCode().value()).isEqualTo(401);
		verifyNoInteractions(service);
	}

	@Test
	void mauvaisJeton_401_serviceNonAppele() {
		UUID compteId = UUID.randomUUID();
		assertThat(controller.syntheseAssistant("autre", compteId).getStatusCode().value()).isEqualTo(401);
		verifyNoInteractions(service);
	}

	@Test
	void compteInconnu_404() {
		UUID compteId = UUID.randomUUID();
		when(service.obtenirParCompte(compteId)).thenReturn(Optional.empty());

		var rep = controller.syntheseAssistant("secret-partage", compteId);
		assertThat(rep.getStatusCode().value()).isEqualTo(404);
		verify(service).obtenirParCompte(compteId);
	}

	@Test
	void nominal_200_retourneSynthese() {
		UUID compteId = UUID.randomUUID();
		UUID collabId = UUID.randomUUID();
		SyntheseAssistantDto dto = new SyntheseAssistantDto(
				collabId,
				"Amira Ben Salah",
				"MAT-042",
				"Ingénieure QA",
				"Qualité",
				List.of(new SoldeAssistantDto("ANNUEL", "Congé annuel", new BigDecimal("14.5"), 2026)),
				List.of(new DemandeRecenteAssistantDto(
						UUID.randomUUID(), "CONG-2026-0001", "CONGE", "EN_VALIDATION_SUPERIEUR",
						LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 5))),
				1L);
		when(service.obtenirParCompte(compteId)).thenReturn(Optional.of(dto));

		var rep = controller.syntheseAssistant("secret-partage", compteId);
		assertThat(rep.getStatusCode().value()).isEqualTo(200);
		assertThat(rep.getBody()).isEqualTo(dto);
	}
}
