package com.hr.engagement.chatbot;

import com.hr.commun.societe.SocieteContexte;
import com.hr.engagement.chatbot.ChatbotDtos.*;
import com.hr.engagement.idempotence.IdempotencyService;
import com.hr.engagement.web.IdentiteJwt;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;

@RestController
@RequestMapping("/api/rh/v1/chatbot")
@PreAuthorize("isAuthenticated()")
public class ChatbotController {

	private final ChatbotService chatbotService;
	private final IdempotencyService idempotencyService;
	private final ExecutorService virtualExecutor;

	public ChatbotController(
			ChatbotService chatbotService,
			IdempotencyService idempotencyService,
			@Qualifier("engagementVirtualExecutor") ExecutorService virtualExecutor) {
		this.chatbotService = chatbotService;
		this.idempotencyService = idempotencyService;
		this.virtualExecutor = virtualExecutor;
	}

	@GetMapping("/suggestions")
	public List<SuggestionChatbot> suggestions(
			Authentication auth,
			@RequestParam(defaultValue = "WEB") CanalChatbot canal) {
		return chatbotService.suggestions(extraireRoles(auth), canal);
	}

	@GetMapping("/conversations")
	public PageResponse<ConversationResponse> listerConversations(
			Authentication auth,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int taille) {
		return chatbotService.listerConversations(IdentiteJwt.compteId(auth), page, taille);
	}

	@GetMapping("/conversations/{id}/messages")
	public PageResponse<MessageResponse> listerMessages(
			@PathVariable UUID id,
			Authentication auth,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int taille) {
		return chatbotService.listerMessages(id, IdentiteJwt.compteId(auth), page, taille);
	}

	@PostMapping("/messages")
	public ResponseEntity<EchangeChatbotResponse> envoyerMessage(
			@RequestHeader(value = IdempotencyService.ENTETE_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
			@Valid @RequestBody EnvoyerMessageRequest request,
			Authentication auth) {
		UUID societeId = SocieteContexte.courante();
		UUID compteId = IdentiteJwt.compteId(auth);
		String nom = IdentiteJwt.nomAffiche(auth) != null ? IdentiteJwt.nomAffiche(auth) : "Collaborateur";
		Set<String> roles = extraireRoles(auth);

		return idempotencyService.executer(
				compteId,
				"POST:/api/rh/v1/chatbot/messages",
				idempotencyKey,
				request,
				200,
				EchangeChatbotResponse.class,
				() -> chatbotService.envoyerMessage(societeId, compteId, nom, roles, request));
	}

	@PostMapping(value = "/messages/stream", produces = "text/event-stream;charset=UTF-8")
	public SseEmitter envoyerMessageStream(
			@RequestHeader(value = IdempotencyService.ENTETE_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
			@Valid @RequestBody EnvoyerMessageRequest request,
			Authentication auth,
			HttpServletResponse response) {
		response.setCharacterEncoding("UTF-8");
		response.setHeader("X-Accel-Buffering", "no");
		response.setHeader("Cache-Control", "no-cache, no-transform");

		UUID societeId = SocieteContexte.courante();
		UUID compteId = IdentiteJwt.compteId(auth);
		String nom = IdentiteJwt.nomAffiche(auth) != null ? IdentiteJwt.nomAffiche(auth) : "Collaborateur";
		Set<String> roles = extraireRoles(auth);

		// Exécuter l'idempotence et le traitement avant d'ouvrir le stream asynchrone
		EchangeChatbotResponse echange = idempotencyService.executer(
				compteId,
				"POST:/api/rh/v1/chatbot/messages/stream",
				idempotencyKey,
				request,
				200,
				EchangeChatbotResponse.class,
				() -> chatbotService.envoyerMessage(societeId, compteId, nom, roles, request))
				.getBody();

		SseEmitter emitter = new SseEmitter(30_000L);
		CompletableFuture.runAsync(() -> SocieteContexte.executer(societeId, () -> {
			try {
				MessageResponse assistant = echange.messageAssistant();

				emitter.send(SseEmitter.event().name("meta").data(Map.of(
						"conversationId", echange.conversationId(),
						"messageId", assistant.id(),
						"intention", assistant.intention() != null ? assistant.intention() : "")));

				String contenu = assistant.contenu() != null ? assistant.contenu() : "";
				String[] mots = contenu.split("(?<=\\s)");
				StringBuilder chunk = new StringBuilder();
				for (int i = 0; i < mots.length; i++) {
					chunk.append(mots[i]);
					if ((i + 1) % 6 == 0 || i == mots.length - 1) {
						emitter.send(SseEmitter.event().name("delta").data(Map.of("texte", chunk.toString())));
						chunk.setLength(0);
					}
				}

				emitter.send(SseEmitter.event().name("actions").data(assistant.actions()));
				emitter.send(SseEmitter.event().name("done").data(echange));
				emitter.complete();
			} catch (Exception ex) {
				emitter.completeWithError(ex);
			}
		}), virtualExecutor);
		return emitter;
	}

	@PutMapping("/messages/{id}/feedback")
	public MessageResponse feedback(
			@PathVariable UUID id,
			@Valid @RequestBody FeedbackRequest request,
			Authentication auth) {
		return chatbotService.enregistrerFeedback(id, IdentiteJwt.compteId(auth), request.feedback());
	}

	private static Set<String> extraireRoles(Authentication auth) {
		Set<String> roles = new LinkedHashSet<>();
		if (auth != null) {
			for (GrantedAuthority a : auth.getAuthorities()) {
				String v = a.getAuthority();
				if (v.startsWith("ROLE_")) {
					roles.add(v.substring(5));
				} else {
					roles.add(v);
				}
			}
		}
		if (roles.isEmpty()) {
			roles.add("COLLABORATEUR");
		}
		return roles;
	}
}
