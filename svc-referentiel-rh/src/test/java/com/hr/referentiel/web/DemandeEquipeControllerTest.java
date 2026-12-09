package com.hr.referentiel.web;

import com.hr.referentiel.config.SecurityConfig;
import com.hr.referentiel.domain.StatutDemandeAdministrativeRh;
import com.hr.referentiel.domain.TypeDemandeAdministrativeRh;
import com.hr.referentiel.dto.DemandeAdministrativeRhResponse;
import com.hr.referentiel.dto.DemandeAdministrativeSuiviResponse;
import com.hr.referentiel.dto.PageReferentielResponse;
import com.hr.referentiel.service.DemandeAdministrativeRhService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = DemandeAdministrativeRhController.class)
@Import(SecurityConfig.class)
class DemandeEquipeControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private DemandeAdministrativeRhService demandeService;

	@MockitoBean
	private JwtDecoder jwtDecoder;

	@MockitoBean
	private org.springframework.cache.CacheManager cacheManager;

	private static RequestPostProcessor roles(String... roles) {
		GrantedAuthority[] authorities = java.util.Arrays.stream(roles)
				.map(r -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r))
				.toArray(GrantedAuthority[]::new);
		return jwt().jwt(j -> j.claim("societe_id", "00000000-0000-0000-0000-000000000001"))
				.authorities(authorities);
	}

	@Test
	void listerEquipe_roleUserEtRo_retourne200EtTransmetParametres() throws Exception {
		UUID collabId = UUID.randomUUID();
		PageReferentielResponse<DemandeAdministrativeRhResponse> page =
				new PageReferentielResponse<>(List.of(), 0, 0, 1, 25);
		when(demandeService.listerPourEquipe(
				any(Jwt.class),
				eq(collabId),
				eq(StatutDemandeAdministrativeRh.EN_COURS),
				eq(TypeDemandeAdministrativeRh.CONGE),
				eq(LocalDate.of(2026, 6, 1)),
				eq(LocalDate.of(2026, 6, 30)),
				eq(1),
				eq(25)))
				.thenReturn(page);

		mockMvc.perform(get("/api/rh/v1/demandes-administratives/equipe")
						.param("collaborateurId", collabId.toString())
						.param("statut", "EN_COURS")
						.param("typeDemande", "CONGE")
						.param("du", "2026-06-01")
						.param("au", "2026-06-30")
						.param("page", "1")
						.param("size", "25")
						.with(roles("USER", "RO")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(1))
				.andExpect(jsonPath("$.taille").value(25))
				.andExpect(jsonPath("$.total_elements").value(0));

		verify(demandeService).listerPourEquipe(
				any(Jwt.class),
				eq(collabId),
				eq(StatutDemandeAdministrativeRh.EN_COURS),
				eq(TypeDemandeAdministrativeRh.CONGE),
				eq(LocalDate.of(2026, 6, 1)),
				eq(LocalDate.of(2026, 6, 30)),
				eq(1),
				eq(25));
	}

	@Test
	void listerEquipe_anonyme_retourne401() throws Exception {
		mockMvc.perform(get("/api/rh/v1/demandes-administratives/equipe"))
				.andExpect(status().isUnauthorized());
		verifyNoInteractions(demandeService);
	}

	@Test
	void listerEquipe_horsPerimetre_retourne403Json() throws Exception {
		UUID autreId = UUID.randomUUID();
		when(demandeService.listerPourEquipe(any(), eq(autreId), any(), any(), any(), any(), eq(0), eq(20)))
				.thenThrow(new ReferentielMetierException(
						"HORS_PERIMETRE", "Ce collaborateur ne fait pas partie de votre équipe.", 403));

		mockMvc.perform(get("/api/rh/v1/demandes-administratives/equipe")
						.param("collaborateurId", autreId.toString())
						.with(roles("USER", "RO")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("HORS_PERIMETRE"));
	}

	@Test
	void listerEquipe_datesInvalides_retourne400Json() throws Exception {
		when(demandeService.listerPourEquipe(any(), any(), any(), any(),
				eq(LocalDate.of(2026, 6, 10)), eq(LocalDate.of(2026, 6, 1)), eq(0), eq(20)))
				.thenThrow(ReferentielMetierException.badRequest(
						"DATES_INVALIDES", "La date de fin doit être postérieure ou égale à la date de début."));

		mockMvc.perform(get("/api/rh/v1/demandes-administratives/equipe")
						.param("du", "2026-06-10")
						.param("au", "2026-06-01")
						.with(roles("USER", "RO")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("DATES_INVALIDES"));
	}

	@Test
	void detailSuiviHistorique_autorise200_refuse403_anonyme401() throws Exception {
		UUID id = UUID.randomUUID();
		DemandeAdministrativeRhResponse detail = new DemandeAdministrativeRhResponse(
				id, TypeDemandeAdministrativeRh.CONGE, UUID.randomUUID(),
				StatutDemandeAdministrativeRh.EN_COURS, null, null, null, null, null, null);
		DemandeAdministrativeSuiviResponse suivi = new DemandeAdministrativeSuiviResponse();
		suivi.setIdentifiant(id);

		when(demandeService.obtenir(eq(id), any(), eq(false))).thenReturn(detail);
		when(demandeService.suivi(eq(id), any(), eq(false))).thenReturn(suivi);
		when(demandeService.obtenirHistorique(eq(id), any(), eq(false))).thenReturn(List.of());

		mockMvc.perform(get("/api/rh/v1/demandes-administratives/{id}", id).with(roles("USER", "RO")))
				.andExpect(status().isOk());
		mockMvc.perform(get("/api/rh/v1/demandes-administratives/{id}/suivi", id).with(roles("USER", "RO")))
				.andExpect(status().isOk());
		mockMvc.perform(get("/api/rh/v1/demandes-administratives/{id}/historique", id).with(roles("USER", "RO")))
				.andExpect(status().isOk());

		UUID autreId = UUID.randomUUID();
		when(demandeService.obtenir(eq(autreId), any(), eq(false))).thenThrow(new AccessDeniedException("Accès refusé."));
		when(demandeService.suivi(eq(autreId), any(), eq(false))).thenThrow(new AccessDeniedException("Accès refusé."));
		when(demandeService.obtenirHistorique(eq(autreId), any(), eq(false))).thenThrow(new AccessDeniedException("Accès refusé."));

		mockMvc.perform(get("/api/rh/v1/demandes-administratives/{id}", autreId).with(roles("USER", "RO")))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/rh/v1/demandes-administratives/{id}/suivi", autreId).with(roles("USER", "RO")))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/rh/v1/demandes-administratives/{id}/historique", autreId).with(roles("USER", "RO")))
				.andExpect(status().isForbidden());

		mockMvc.perform(get("/api/rh/v1/demandes-administratives/{id}", id)).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/rh/v1/demandes-administratives/{id}/suivi", id)).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/rh/v1/demandes-administratives/{id}/historique", id)).andExpect(status().isUnauthorized());
	}

	@Test
	void listeRh_resteBloqueePourRoSansRoleBackoffice() throws Exception {
		mockMvc.perform(get("/api/rh/v1/demandes-administratives/liste").with(roles("USER", "RO")))
				.andExpect(status().isForbidden());
		verifyNoInteractions(demandeService);
	}
}
