package com.hr.engagement.chatbot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.engagement.config.EngagementProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Couche 3 du chatbot : adaptateur LLM OpenAI-compatible ({@code /chat/completions},
 * streaming SSE et non-streaming), compatible Groq, Gemini OpenAI-compatible et Ollama local.
 * Désactivé par défaut ({@code ENGAGEMENT_CHATBOT_LLM_ENABLED=false}) avec repli automatique
 * sur le moteur déterministe en cas d'erreur, 429 ou timeout.
 */
@Component
public class ChatbotLlmAdapter {

	private static final Logger log = LoggerFactory.getLogger(ChatbotLlmAdapter.class);

	private final EngagementProperties.Chatbot config;
	private final ObjectMapper objectMapper;
	private final HttpClient httpClient;
	private final Semaphore semaphore;

	public ChatbotLlmAdapter(EngagementProperties properties, ObjectMapper objectMapper) {
		this.config = properties.getChatbot();
		this.objectMapper = objectMapper;
		this.httpClient = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(2))
				.build();
		this.semaphore = new Semaphore(Math.max(1, config.getLlmMaxAppelsSimultanes()));
	}

	public boolean estActif() {
		return config.isLlmEnabled()
				&& nonVide(config.getLlmBaseUrl())
				&& nonVide(config.getLlmModel());
	}

	public Optional<String> completerSiActive(
			String question, String roleGenerique, String canal, String contexteSansPii) {
		if (!estActif() || question == null || question.isBlank()) {
			return Optional.empty();
		}
		if (!semaphore.tryAcquire()) {
			log.debug("Sémaphore LLM saturé : repli déterministe");
			return Optional.empty();
		}
		try {
			HttpRequest req = construireRequete(question, roleGenerique, canal, contexteSansPii, false);
			HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
				log.debug("Réponse LLM HTTP {} : repli déterministe", resp.statusCode());
				return Optional.empty();
			}
			JsonNode root = objectMapper.readTree(resp.body());
			JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
			if (contentNode.isTextual() && !contentNode.asText().isBlank()) {
				return Optional.of(contentNode.asText().trim());
			}
			return Optional.empty();
		} catch (Exception ex) {
			log.debug("Échec appel LLM ({}) : repli déterministe", ex.getMessage());
			return Optional.empty();
		} finally {
			semaphore.release();
		}
	}

	public Optional<String> streamerSiActive(
			String question,
			String roleGenerique,
			String canal,
			String contexteSansPii,
			Consumer<String> onDelta) {
		if (!estActif() || question == null || question.isBlank()) {
			return Optional.empty();
		}
		if (!semaphore.tryAcquire()) {
			log.debug("Sémaphore LLM saturé (stream) : repli déterministe");
			return Optional.empty();
		}
		StringBuilder complet = new StringBuilder();
		try {
			HttpRequest req = construireRequete(question, roleGenerique, canal, contexteSansPii, true);
			HttpResponse<Stream<String>> resp = httpClient.send(
					req, HttpResponse.BodyHandlers.ofLines());
			if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
				log.debug("Réponse LLM stream HTTP {} : repli déterministe", resp.statusCode());
				return Optional.empty();
			}
			try (Stream<String> lignes = resp.body()) {
				for (String ligne : (Iterable<String>) lignes::iterator) {
					if (ligne == null || !ligne.startsWith("data:")) {
						continue;
					}
					String data = ligne.substring(5).trim();
					if (data.isEmpty()) {
						continue;
					}
					if ("[DONE]".equals(data)) {
						break;
					}
					JsonNode root = objectMapper.readTree(data);
					JsonNode deltaContent = root.path("choices").path(0).path("delta").path("content");
					if (deltaContent.isTextual()) {
						String token = deltaContent.asText();
						if (!token.isEmpty()) {
							complet.append(token);
							if (onDelta != null) {
								onDelta.accept(token);
							}
						}
					}
				}
			}
			return complet.isEmpty() ? Optional.empty() : Optional.of(complet.toString().trim());
		} catch (Exception ex) {
			log.debug("Échec stream LLM ({}) : {}", ex.getMessage(),
					complet.isEmpty() ? "repli déterministe" : "texte partiel ignoré");
			return Optional.empty();
		} finally {
			semaphore.release();
		}
	}

	private HttpRequest construireRequete(
			String question, String roleGenerique, String canal, String contexteSansPii, boolean stream)
			throws Exception {
		String base = config.getLlmBaseUrl().replaceAll("/+$", "");
		URI uri = URI.create(base + "/chat/completions");

		Map<String, Object> body = new LinkedHashMap<>();
		body.put("model", config.getLlmModel().trim());
		body.put("stream", stream);
		body.put("temperature", 0.2);
		body.put("max_tokens", Math.max(50, config.getLlmMaxTokens()));
		body.put("messages", List.of(
				Map.of("role", "system", "content", construirePromptSysteme(roleGenerique, canal, contexteSansPii)),
				Map.of("role", "user", "content", question.trim())
		));

		String json = objectMapper.writeValueAsString(body);
		HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
				.timeout(Duration.ofMillis(Math.max(500, config.getLlmTimeoutMs())))
				.header("Content-Type", "application/json")
				.header("Accept", stream ? "text/event-stream" : "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));

		if (nonVide(config.getLlmApiKey())) {
			builder.header("Authorization", "Bearer " + config.getLlmApiKey().trim());
		}
		return builder.build();
	}

	/**
	 * Garde-fou RGPD / PII : aucune donnée personnelle (nom, matricule, email, UUID) n'est transmise.
	 */
	private static String construirePromptSysteme(String roleGenerique, String canal, String contexteSansPii) {
		String role = nonVide(roleGenerique) ? roleGenerique : "COLLABORATEUR";
		String canalEff = nonVide(canal) ? canal : "WEB";
		String contexte = nonVide(contexteSansPii) ? contexteSansPii : "Aucun contexte supplémentaire.";
		return "Tu es l'assistant RH du SIRH RH-Évènement (sans paie). "
				+ "Réponds uniquement en français, de manière claire, concise et professionnelle. "
				+ "Rôle générique de l'appelant : " + role + ". Canal : " + canalEff + ". "
				+ "Ne demande jamais et n'affiche jamais de données personnelles (nom, matricule, email, UUID). "
				+ "N'invente aucune règle métier : appuie-toi strictement sur le contexte anonymisé ci-dessous.\n"
				+ "Contexte métier anonymisé :\n" + contexte;
	}

	private static boolean nonVide(String s) {
		return s != null && !s.isBlank();
	}
}
