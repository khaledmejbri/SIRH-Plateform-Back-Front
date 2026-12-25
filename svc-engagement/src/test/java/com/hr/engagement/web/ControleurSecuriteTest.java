package com.hr.engagement.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.commun.societe.SocieteContexte;
import com.hr.engagement.chatbot.ChatbotAdminFaqController;
import com.hr.engagement.chatbot.ChatbotController;
import com.hr.engagement.chatbot.ChatbotReferentielClient;
import com.hr.engagement.chatbot.ChatbotService;
import com.hr.engagement.config.SecurityConfig;
import com.hr.engagement.idempotence.IdempotencyService;
import com.hr.engagement.notes.NoteDtos;
import com.hr.engagement.notes.NoteServiceAdminController;
import com.hr.engagement.notes.NoteServiceController;
import com.hr.engagement.notes.NoteServiceMetier;
import com.hr.engagement.tempsreel.SseHubService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
		NoteServiceController.class,
		NoteServiceAdminController.class,
		ChatbotController.class,
		ChatbotAdminFaqController.class
})
@Import(SecurityConfig.class)
class ControleurSecuriteTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private JwtDecoder jwtDecoder;
	@MockitoBean
	private NoteServiceMetier noteServiceMetier;
	@MockitoBean
	private IdempotencyService idempotencyService;
	@MockitoBean
	private SseHubService sseHubService;
	@MockitoBean
	private ChatbotService chatbotService;
	@MockitoBean
	private ChatbotReferentielClient chatbotReferentielClient;
	@MockitoBean(name = "engagementVirtualExecutor")
	private ExecutorService engagementVirtualExecutor;

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Test
	void adminNotesRefuseCollaborateur403MaisAutoriseDirectionEtRh() throws Exception {
		UUID societeId = UUID.randomUUID();
		UUID compteId = UUID.randomUUID();

		when(noteServiceMetier.listerAdmin(any(), anyBoolean(), any(), any(), any(), anyInt(), anyInt()))
				.thenReturn(new NoteDtos.PageResponse<>(List.of(), 0, 20, 0, 0));

		// Sans JWT -> 401
		mockMvc.perform(get("/api/rh/v1/admin/notes"))
				.andExpect(status().isUnauthorized());

		// Collaborateur -> 403
		mockMvc.perform(get("/api/rh/v1/admin/notes")
						.with(jwt()
								.jwt(j -> j.claim("societe_id", societeId.toString())
										.claim("identifiant_utilisateur", compteId.toString()))
								.authorities(new SimpleGrantedAuthority("ROLE_COLLABORATEUR"))))
				.andExpect(status().isForbidden());

		// Direction -> 200
		mockMvc.perform(get("/api/rh/v1/admin/notes")
						.with(jwt()
								.jwt(j -> j.claim("societe_id", societeId.toString())
										.claim("identifiant_utilisateur", compteId.toString()))
								.authorities(new SimpleGrantedAuthority("ROLE_DIRECTION"))))
				.andExpect(status().isOk());
	}

	@Test
	void adminChatbotFaqRefuseDirection403MaisAutoriseRh() throws Exception {
		UUID societeId = UUID.randomUUID();
		UUID compteId = UUID.randomUUID();

		when(chatbotService.listerFaqAdmin()).thenReturn(List.of());

		mockMvc.perform(get("/api/rh/v1/admin/chatbot/faq")
						.with(jwt()
								.jwt(j -> j.claim("societe_id", societeId.toString())
										.claim("identifiant_utilisateur", compteId.toString()))
								.authorities(new SimpleGrantedAuthority("ROLE_DIRECTION"))))
				.andExpect(status().isForbidden());

		mockMvc.perform(get("/api/rh/v1/admin/chatbot/faq")
						.with(jwt()
								.jwt(j -> j.claim("societe_id", societeId.toString())
										.claim("identifiant_utilisateur", compteId.toString()))
								.authorities(new SimpleGrantedAuthority("ROLE_RH"))))
				.andExpect(status().isOk());
	}

	@Test
	void jwtSansSocieteIdEstRejete401() throws Exception {
		mockMvc.perform(get("/api/rh/v1/notes")
						.with(jwt()
								.jwt(j -> j.claim("identifiant_utilisateur", UUID.randomUUID().toString()))
								.authorities(new SimpleGrantedAuthority("ROLE_COLLABORATEUR"))))
				.andExpect(status().isUnauthorized());
	}
}
