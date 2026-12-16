package com.hr.identiteacces.controller;

import com.hr.commun.societe.SocieteContexte;
import com.hr.identiteacces.repository.UserRepository;
import com.hr.identiteacces.service.SocieteDefautResolver;
import com.hr.identiteacces.service.UserService;
import com.hr.identiteacces.web.IdentiteMetierException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InternalCompteControllerTest {

	private final UserService userService = mock(UserService.class);
	private final InternalCompteController controller =
			new InternalCompteController(userService, "secret-partage");

	@AfterEach
	void nettoyerContexte() {
		SocieteContexte.effacer();
	}

	@Test
	void sansJeton_403_serviceNonAppele() {
		assertThatThrownBy(() -> controller.listerActifsIds(null))
				.isInstanceOf(IdentiteMetierException.class)
				.satisfies(t -> assertThat(((IdentiteMetierException) t).getHttpStatus()).isEqualTo(403));
		verifyNoInteractions(userService);
	}

	@Test
	void mauvaisJeton_403_serviceNonAppele() {
		assertThatThrownBy(() -> controller.listerActifsIds("autre"))
				.isInstanceOf(IdentiteMetierException.class)
				.satisfies(t -> assertThat(((IdentiteMetierException) t).getHttpStatus()).isEqualTo(403));
		verifyNoInteractions(userService);
	}

	@Test
	void nominal_retourneIdsDeLaSociete() {
		List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID());
		when(userService.listerIdsActifsPourSociete()).thenReturn(ids);

		assertThat(controller.listerActifsIds("secret-partage")).containsExactlyElementsOf(ids);
		verify(userService).listerIdsActifsPourSociete();
	}

	@Test
	void aucunCompte_retourneListeVide() {
		when(userService.listerIdsActifsPourSociete()).thenReturn(List.of());

		assertThat(controller.listerActifsIds("secret-partage")).isEmpty();
		verify(userService).listerIdsActifsPourSociete();
	}

	@Test
	void service_filtreParSocieteCourante() {
		UUID societeId = UUID.randomUUID();
		UUID u1 = UUID.randomUUID();
		UserRepository repo = mock(UserRepository.class);
		SocieteDefautResolver resolver = mock(SocieteDefautResolver.class);
		UserService service = new UserService(repo, resolver);

		SocieteContexte.definir(societeId);
		when(repo.findIdsBySocieteId(societeId)).thenReturn(List.of(u1));

		assertThat(service.listerIdsActifsPourSociete()).containsExactly(u1);
		verify(repo).findIdsBySocieteId(societeId);
	}
}
