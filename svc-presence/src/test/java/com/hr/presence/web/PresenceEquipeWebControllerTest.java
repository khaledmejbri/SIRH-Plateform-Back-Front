package com.hr.presence.web;

import com.hr.presence.config.SecurityConfig;
import com.hr.presence.dto.TempsTravailDtos.PageLignes;
import com.hr.presence.dto.TempsTravailDtos.TempsTravailResponse;
import com.hr.presence.service.AffectationRegimeService;
import com.hr.presence.service.PresenceEquipeWebService;
import com.hr.presence.service.RegimeTravailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
		PresenceEquipeWebController.class,
		RegimeTravailController.class,
		RegimeTravailAdminController.class
})
@Import(SecurityConfig.class)
class PresenceEquipeWebControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private PresenceEquipeWebService equipeWebService;
	@MockitoBean
	private RegimeTravailService regimeTravailService;
	@MockitoBean
	private AffectationRegimeService affectationRegimeService;
	@MockitoBean(name = "presenceAccess")
	private com.hr.presence.security.PresenceAccessService presenceAccess;
	@MockitoBean
	private JwtDecoder jwtDecoder;

	private static RequestPostProcessor roles(String... roles) {
		return jwt().authorities(java.util.Arrays.stream(roles)
				.map(r -> (org.springframework.security.core.GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r))
				.toArray(org.springframework.security.core.GrantedAuthority[]::new));
	}

	@BeforeEach
	void setUp() {
		when(equipeWebService.listerEquipe()).thenReturn(List.of());
		when(equipeWebService.consulterTempsTravail(any(), any(), any(), any(), any(), anyInt(), anyInt()))
				.thenReturn(new TempsTravailResponse(new PageLignes(List.of(), 0, 0, 0, 50), 0, 0, 0, 0, List.of()));
		when(equipeWebService.exporterTempsTravail(any(), any(), any(), any()))
				.thenReturn(new byte[] {0x50, 0x4B, 0x03, 0x04});
		when(regimeTravailService.listerActifs()).thenReturn(List.of());
		when(regimeTravailService.listerTous()).thenReturn(List.of());
	}

	@Test
	void userSeul_403SurTousLesEndpointsEquipeEtRegimes() throws Exception {
		UUID id = UUID.randomUUID();
		mockMvc.perform(get("/api/rh/v1/presence/equipe/collaborateurs").with(roles("USER")))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/rh/v1/presence/equipe/temps-travail").with(roles("USER")))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/rh/v1/presence/equipe/temps-travail/export")
						.param("mois", "2026-11").param("collaborateurIds", id.toString()).with(roles("USER")))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/rh/v1/presence/regimes-travail").with(roles("USER")))
				.andExpect(status().isForbidden());
	}

	@Test
	void ro_200SurEquipeEtRegimesActifs_403SurAdminEtHorsPerimetre() throws Exception {
		UUID id = UUID.randomUUID();
		UUID horsPerimetre = UUID.randomUUID();

		mockMvc.perform(get("/api/rh/v1/presence/equipe/collaborateurs").with(roles("RO")))
				.andExpect(status().isOk());
		mockMvc.perform(get("/api/rh/v1/presence/equipe/temps-travail").with(roles("RO")))
				.andExpect(status().isOk());
		mockMvc.perform(get("/api/rh/v1/presence/equipe/temps-travail/export")
						.param("mois", "2026-11").param("collaborateurIds", id.toString()).with(roles("RO")))
				.andExpect(status().isOk())
				.andExpect(header().string("Content-Disposition", "attachment; filename=\"pointage-equipe-11-2026.xlsx\""));
		mockMvc.perform(get("/api/rh/v1/presence/regimes-travail").with(roles("RO")))
				.andExpect(status().isOk());
		mockMvc.perform(get("/api/rh/v1/admin/presence/regimes-travail").with(roles("RO")))
				.andExpect(status().isForbidden());

		when(equipeWebService.consulterTempsTravail(any(), any(), any(), any(), any(), anyInt(), anyInt()))
				.thenThrow(PresenceMetierException.forbidden("HORS_PERIMETRE", "Hors périmètre"));
		mockMvc.perform(get("/api/rh/v1/presence/equipe/temps-travail")
						.param("collaborateurId", horsPerimetre.toString()).with(roles("RO")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("HORS_PERIMETRE"));
	}

	@Test
	void direction_lectureSeuleSurCatalogue_403EnEcritureEtEquipe() throws Exception {
		UUID id = UUID.randomUUID();
		mockMvc.perform(get("/api/rh/v1/admin/presence/regimes-travail").with(roles("DIRECTION")))
				.andExpect(status().isOk());
		mockMvc.perform(get("/api/rh/v1/presence/collaborateurs/" + id + "/regimes").with(roles("DIRECTION")))
				.andExpect(status().isOk());

		String validBody = """
				{
				  "code": "REG_TEST",
				  "libelle": "Régime test",
				  "mode_calcul": "HEBDOMADAIRE",
				  "heures_hebdomadaires": 40.00,
				  "jours_ouvres": ["LUN","MAR","MER","JEU","VEN"]
				}
				""";
		mockMvc.perform(post("/api/rh/v1/admin/presence/regimes-travail")
						.contentType(MediaType.APPLICATION_JSON)
						.content(validBody)
						.with(roles("DIRECTION")))
				.andExpect(status().isForbidden());
		mockMvc.perform(delete("/api/rh/v1/presence/affectations-regimes/" + id).with(roles("DIRECTION")))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/rh/v1/presence/equipe/collaborateurs").with(roles("DIRECTION")))
				.andExpect(status().isForbidden());
	}

	@Test
	void userEtDirection_403SurEndpointsAffectationRegimes() throws Exception {
		UUID id = UUID.randomUUID();
		String bodyAffectation = """
				{
				  "regime_id": "%s",
				  "date_debut": "2026-11-09"
				}
				""".formatted(UUID.randomUUID());

		mockMvc.perform(get("/api/rh/v1/presence/collaborateurs/" + id + "/regimes").with(roles("USER")))
				.andExpect(status().isForbidden());
		mockMvc.perform(post("/api/rh/v1/presence/collaborateurs/" + id + "/regimes")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bodyAffectation)
						.with(roles("USER")))
				.andExpect(status().isForbidden());
		mockMvc.perform(delete("/api/rh/v1/presence/affectations-regimes/" + id).with(roles("USER")))
				.andExpect(status().isForbidden());
		mockMvc.perform(post("/api/rh/v1/presence/collaborateurs/" + id + "/regimes")
						.contentType(MediaType.APPLICATION_JSON)
						.content(bodyAffectation)
						.with(roles("DIRECTION")))
				.andExpect(status().isForbidden());
	}
}
