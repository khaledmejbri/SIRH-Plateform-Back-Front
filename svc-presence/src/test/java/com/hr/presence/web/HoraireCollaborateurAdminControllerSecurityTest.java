package com.hr.presence.web;

import com.hr.presence.config.SecurityConfig;
import com.hr.presence.service.HoraireCollaborateurService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** RBAC des horaires spécifiques par collaborateur (D-P41). */
@WebMvcTest(controllers = HoraireCollaborateurAdminController.class)
@Import(SecurityConfig.class)
class HoraireCollaborateurAdminControllerSecurityTest {

	private static final String BASE = "/api/rh/v1/admin/presence/horaires-collaborateurs";

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private HoraireCollaborateurService service;
	@MockitoBean(name = "presenceAccess")
	private com.hr.presence.security.PresenceAccessService presenceAccess;
	@MockitoBean
	private JwtDecoder jwtDecoder;

	private static RequestPostProcessor roles(String... roles) {
		return jwt().authorities(java.util.Arrays.stream(roles)
				.map(r -> (org.springframework.security.core.GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r))
				.toArray(org.springframework.security.core.GrantedAuthority[]::new));
	}

	private static final String CORPS = "{\"collaborateur_id\":\"" + UUID.randomUUID()
			+ "\",\"date_debut\":\"2026-11-01\",\"tolerance_avant_minutes\":30,\"tolerance_apres_minutes\":30,"
			+ "\"jours\":[{\"jour\":\"LUNDI\",\"debut\":\"22:00\",\"fin\":\"06:00\"}]}";

	@Test
	void lecture_rhDirectionAdminOk_roEtUser403() throws Exception {
		for (String r : List.of("RH", "DIRECTION", "ADMIN")) {
			mockMvc.perform(get(BASE).with(roles(r))).andExpect(status().isOk());
		}
		for (String r : List.of("RO", "RESPONSABLE", "USER")) {
			mockMvc.perform(get(BASE).with(roles(r))).andExpect(status().isForbidden());
		}
	}

	@Test
	void ecriture_rhEtAdminOk_directionRoUser403() throws Exception {
		UUID id = UUID.randomUUID();
		for (String r : List.of("RH", "ADMIN")) {
			mockMvc.perform(post(BASE).contentType("application/json").content(CORPS).with(roles(r)))
					.andExpect(status().isCreated());
			mockMvc.perform(put(BASE + "/" + id).contentType("application/json").content(CORPS).with(roles(r)))
					.andExpect(status().isOk());
			mockMvc.perform(delete(BASE + "/" + id).with(roles(r))).andExpect(status().isNoContent());
		}
		for (String r : List.of("DIRECTION", "RO", "USER")) {
			mockMvc.perform(post(BASE).contentType("application/json").content(CORPS).with(roles(r)))
					.andExpect(status().isForbidden());
			mockMvc.perform(put(BASE + "/" + id).contentType("application/json").content(CORPS).with(roles(r)))
					.andExpect(status().isForbidden());
			mockMvc.perform(delete(BASE + "/" + id).with(roles(r))).andExpect(status().isForbidden());
		}
	}
}
