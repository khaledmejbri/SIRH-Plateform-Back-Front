package com.hr.engagement.chatbot;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Port du moteur de réponse du chatbot M11 (hybride : déterministe + live + LLM optionnel).
 */
public interface ChatbotMoteurPort {

	ReponseMoteur genererReponse(RequeteMoteur requete);

	List<ChatbotDtos.SuggestionChatbot> suggestionsPour(Set<String> roles, CanalChatbot canal);

	record RequeteMoteur(
			UUID societeId,
			UUID compteId,
			String nomComplet,
			Set<String> roles,
			CanalChatbot canal,
			String message
	) {
	}

	record ReponseMoteur(
			String intention,
			String contenu,
			List<ChatbotDtos.ActionChatbot> actions
	) {
	}
}
