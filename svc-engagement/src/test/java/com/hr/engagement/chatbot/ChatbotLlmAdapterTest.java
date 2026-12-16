package com.hr.engagement.chatbot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.engagement.chatbot.ChatbotMoteurPort.ReponseMoteur;
import com.hr.engagement.chatbot.ChatbotMoteurPort.RequeteMoteur;
import com.hr.engagement.config.EngagementProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

class ChatbotLlmAdapterTest {

	private HttpServer server;
	private final ObjectMapper objectMapper = new ObjectMapper();

	@AfterEach
	void tearDown() {
		if (server != null) {
			server.stop(0);
		}
	}

	private ChatbotLlmAdapter creerAdapter(int port, String apiKey, int timeoutMs) {
		EngagementProperties props = new EngagementProperties();
		props.getChatbot().setLlmEnabled(true);
		props.getChatbot().setLlmBaseUrl("http://127.0.0.1:" + port + "/v1");
		props.getChatbot().setLlmModel("llama-3.1-8b-instant");
		props.getChatbot().setLlmApiKey(apiKey);
		props.getChatbot().setLlmTimeoutMs(timeoutMs);
		props.getChatbot().setLlmMaxTokens(200);
		props.getChatbot().setLlmMaxAppelsSimultanes(4);
		return new ChatbotLlmAdapter(props, objectMapper);
	}

	@Test
	void completionOpenAi200AvecCleBearerEtSansCleOllama() throws Exception {
		AtomicReference<String> authRecu = new AtomicReference<>();
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/v1/chat/completions", exchange -> {
			authRecu.set(exchange.getRequestHeaders().getFirst("Authorization"));
			byte[] resp = "{\"choices\":[{\"message\":{\"content\":\"Réponse IA concise.\"}}]}"
					.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, resp.length);
			try (OutputStream os = exchange.getResponseBody()) {
				os.write(resp);
			}
		});
		server.start();
		int port = server.getAddress().getPort();

		ChatbotLlmAdapter avecCle = creerAdapter(port, "gsk_test_key", 3000);
		Optional<String> r1 = avecCle.completerSiActive("Mon solde ?", "COLLABORATEUR", "MOBILE", "Contexte");
		assertThat(r1).contains("Réponse IA concise.");
		assertThat(authRecu.get()).isEqualTo("Bearer gsk_test_key");

		ChatbotLlmAdapter sansCleOllama = creerAdapter(port, "", 3000);
		Optional<String> r2 = sansCleOllama.completerSiActive("Mon solde ?", "COLLABORATEUR", "MOBILE", "Contexte");
		assertThat(r2).contains("Réponse IA concise.");
		assertThat(authRecu.get()).isNull();
	}

	@Test
	void streamingSseOpenAiLitTokensJusquaDone() throws Exception {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/v1/chat/completions", exchange -> {
			String sse = ""
					+ "data: {\"choices\":[{\"delta\":{\"content\":\"Bon\"}}]}\n\n"
					+ "data: {\"choices\":[{\"delta\":{\"content\":\"jour !\"}}]}\n\n"
					+ "data: [DONE]\n\n";
			byte[] resp = sse.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
			exchange.sendResponseHeaders(200, resp.length);
			try (OutputStream os = exchange.getResponseBody()) {
				os.write(resp);
			}
		});
		server.start();

		ChatbotLlmAdapter adapter = creerAdapter(server.getAddress().getPort(), "key", 3000);
		List<String> deltas = new ArrayList<>();
		Optional<String> complet = adapter.streamerSiActive(
				"Bonjour", "COLLABORATEUR", "WEB", "Contexte", deltas::add);

		assertThat(deltas).containsExactly("Bon", "jour !");
		assertThat(complet).contains("Bonjour !");
	}

	@Test
	void repliGracieuxSur429Et500EtTimeout() throws Exception {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/v1/chat/completions", exchange -> {
			String query = exchange.getRequestURI().getQuery();
			int code = 429;
			if ("500".equals(query)) {
				code = 500;
			}
			exchange.sendResponseHeaders(code, -1);
			exchange.close();
		});
		server.start();
		int port = server.getAddress().getPort();

		ChatbotLlmAdapter adapter429 = creerAdapter(port, "key", 2000);
		assertThat(adapter429.completerSiActive("Q?", "RH", "WEB", "C")).isEmpty();
		assertThat(adapter429.streamerSiActive("Q?", "RH", "WEB", "C", d -> {})).isEmpty();

		// Timeout test
		HttpServer slowServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		slowServer.createContext("/v1/chat/completions", exchange -> {
			try {
				Thread.sleep(1500);
			} catch (InterruptedException ignored) {
			}
			exchange.sendResponseHeaders(200, -1);
			exchange.close();
		});
		slowServer.start();
		try {
			ChatbotLlmAdapter adapterTimeout = creerAdapter(slowServer.getAddress().getPort(), "key", 500);
			assertThat(adapterTimeout.completerSiActive("Q?", "RH", "WEB", "C")).isEmpty();
		} finally {
			slowServer.stop(0);
		}
	}

	@Test
	void moteurHybrideConserveActionsValideesEtReplieSiLlmEchoue() throws Exception {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/v1/chat/completions", exchange -> {
			byte[] resp = "{\"choices\":[{\"message\":{\"content\":\"Réponse enrichie par IA.\"}}]}"
					.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, resp.length);
			try (OutputStream os = exchange.getResponseBody()) {
				os.write(resp);
			}
		});
		server.start();

		ChatbotFaqRepository faqRepo = Mockito.mock(ChatbotFaqRepository.class);
		ChatbotReferentielClient refClient = Mockito.mock(ChatbotReferentielClient.class);
		when(faqRepo.findByActifTrueOrderByCreeLeAsc()).thenReturn(List.of());
		when(refClient.chargerSyntheseAsync(Mockito.any(), Mockito.any())).thenReturn(Optional.empty());

		ChatbotLlmAdapter adapterOk = creerAdapter(server.getAddress().getPort(), "key", 3000);
		ChatbotMoteurHybride moteur = new ChatbotMoteurHybride(faqRepo, refClient, adapterOk);

		ReponseMoteur rep = moteur.genererReponse(new RequeteMoteur(
				UUID.randomUUID(), UUID.randomUUID(), "Amira", Set.of("COLLABORATEUR"),
				CanalChatbot.MOBILE, "Quel est mon solde de congés ?"));

		assertThat(rep.intention()).isEqualTo("CONGES_ET_ABSENCES");
		assertThat(rep.contenu()).isEqualTo("Réponse enrichie par IA.");
		assertThat(rep.actions()).extracting(ChatbotDtos.ActionChatbot::route).containsExactly("/conges/solde");

		// Repli déterministe si le serveur LLM est arrêté
		server.stop(0);
		ReponseMoteur repli = moteur.genererReponse(new RequeteMoteur(
				UUID.randomUUID(), UUID.randomUUID(), "Amira", Set.of("COLLABORATEUR"),
				CanalChatbot.MOBILE, "Quel est mon solde de congés ?"));

		assertThat(repli.intention()).isEqualTo("CONGES_ET_ABSENCES");
		assertThat(repli.contenu()).contains("Congés & Demandes");
		assertThat(repli.actions()).extracting(ChatbotDtos.ActionChatbot::route).containsExactly("/conges/solde");
	}
}
