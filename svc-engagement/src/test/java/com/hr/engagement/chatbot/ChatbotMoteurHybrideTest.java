package com.hr.engagement.chatbot;

import com.hr.engagement.chatbot.ChatbotMoteurPort.ReponseMoteur;
import com.hr.engagement.chatbot.ChatbotMoteurPort.RequeteMoteur;
import com.hr.engagement.chatbot.ChatbotReferentielClient.SoldeAssistantResponse;
import com.hr.engagement.chatbot.ChatbotReferentielClient.SyntheseAssistantResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatbotMoteurHybrideTest {

	@Mock
	private ChatbotFaqRepository faqRepository;
	@Mock
	private ChatbotReferentielClient referentielClient;
	@Mock
	private ChatbotLlmAdapter llmAdapter;

	private ChatbotMoteurHybride moteur;

	@BeforeEach
	void setUp() {
		moteur = new ChatbotMoteurHybride(faqRepository, referentielClient, llmAdapter);
	}

	@Test
	void intentionCongesAvecDonneesLiveEnrichitReponse() {
		UUID societeId = UUID.randomUUID();
		UUID compteId = UUID.randomUUID();

		when(faqRepository.findByActifTrueOrderByCreeLeAsc()).thenReturn(List.of());
		when(referentielClient.chargerSyntheseAsync(societeId, compteId))
				.thenReturn(Optional.of(new SyntheseAssistantResponse(
						UUID.randomUUID(), "Amira Benali", "MAT-01", "Ingénieur", "IT",
						List.of(new SoldeAssistantResponse("ANNUEL", "Congés annuels", new BigDecimal("14.5"), 2026)),
						List.of(), 1L)));

		ReponseMoteur rep = moteur.genererReponse(new RequeteMoteur(
				societeId, compteId, "Amira", Set.of("COLLABORATEUR"), CanalChatbot.MOBILE,
				"Quel est mon solde de congés ?"));

		assertThat(rep.intention()).isEqualTo("CONGES_ET_ABSENCES");
		assertThat(rep.contenu()).contains("14.5").contains("Demandes en attente : 1");
		assertThat(rep.actions()).extracting(ChatbotDtos.ActionChatbot::route).containsExactly("/conges/solde");
	}

	@Test
	void roSurPortailWebRecoitLienEquipe() {
		when(faqRepository.findByActifTrueOrderByCreeLeAsc()).thenReturn(List.of());
		when(referentielClient.chargerSyntheseAsync(any(), any())).thenReturn(Optional.empty());

		ReponseMoteur rep = moteur.genererReponse(new RequeteMoteur(
				UUID.randomUUID(), UUID.randomUUID(), "RO", Set.of("RO"), CanalChatbot.WEB,
				"Comment gérer les congés de mon équipe ?"));

		assertThat(rep.intention()).isEqualTo("CONGES_ET_ABSENCES");
		assertThat(rep.actions()).extracting(ChatbotDtos.ActionChatbot::route)
				.containsExactly("/app/equipe/demandes");
	}

	@Test
	void intentionCongesDegradeGracieusementSiReferentielIndisponible() {
		when(faqRepository.findByActifTrueOrderByCreeLeAsc()).thenReturn(List.of());
		when(referentielClient.chargerSyntheseAsync(any(), any())).thenReturn(Optional.empty());

		ReponseMoteur rep = moteur.genererReponse(new RequeteMoteur(
				UUID.randomUUID(), UUID.randomUUID(), "Amira", Set.of("COLLABORATEUR"), CanalChatbot.WEB,
				"Combien de jours de congé me reste-t-il ?"));

		assertThat(rep.intention()).isEqualTo("CONGES_ET_ABSENCES");
		assertThat(rep.contenu()).contains("Congés & Demandes");
		// Collaborateur sur canal WEB : aucun lien back-office
		assertThat(rep.actions()).isEmpty();
	}

	@Test
	void directionNeRecoitJamaisLienPlaintes() {
		when(faqRepository.findByActifTrueOrderByCreeLeAsc()).thenReturn(List.of());

		ReponseMoteur rep = moteur.genererReponse(new RequeteMoteur(
				UUID.randomUUID(), UUID.randomUUID(), "Directeur", Set.of("DIRECTION"), CanalChatbot.WEB,
				"Comment déposer une plainte ?"));

		assertThat(rep.intention()).isEqualTo("PLAINTES");
		assertThat(rep.actions()).isEmpty();
		assertThat(moteur.suggestionsPour(Set.of("DIRECTION"), CanalChatbot.WEB))
				.noneMatch(s -> "PLAINTES".equals(s.categorie()));
	}
}
