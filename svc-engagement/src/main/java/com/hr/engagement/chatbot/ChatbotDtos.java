package com.hr.engagement.chatbot;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ChatbotDtos {

	private ChatbotDtos() {
	}

	public record ActionChatbot(
			String libelle,
			String route,
			String type
	) {
	}

	public record SuggestionChatbot(
			String titre,
			String question,
			String categorie
	) {
	}

	public record EnvoyerMessageRequest(
			UUID conversationId,
			@NotBlank(message = "Le message ne peut pas être vide.")
			@Size(max = 2000, message = "Le message ne doit pas dépasser 2000 caractères.")
			String message,
			CanalChatbot canal
	) {
	}

	public record FeedbackRequest(
			@NotNull(message = "Le feedback est obligatoire.")
			FeedbackChatbot feedback
	) {
	}

	public record ConversationResponse(
			UUID id,
			String titre,
			CanalChatbot canal,
			Instant creeLe,
			Instant modifieeLe
	) {
	}

	public record MessageResponse(
			UUID id,
			UUID conversationId,
			RoleMessageChatbot role,
			String contenu,
			String intention,
			List<ActionChatbot> actions,
			FeedbackChatbot feedback,
			Instant creeLe
	) {
	}

	public record EchangeChatbotResponse(
			UUID conversationId,
			MessageResponse messageUtilisateur,
			MessageResponse messageAssistant
	) {
	}

	public record FaqRequest(
			@NotBlank(message = "La question est obligatoire.")
			@Size(max = 300)
			String question,
			@NotBlank(message = "Les mots-clés sont obligatoires.")
			@Size(max = 400)
			String motsCles,
			@NotBlank(message = "La réponse est obligatoire.")
			@Size(max = 10000)
			String reponse,
			@Size(max = 60)
			String categorie,
			@Size(max = 200)
			String rolesAutorises,
			@Size(max = 200)
			String lienWeb,
			@Size(max = 200)
			String lienMobile,
			Boolean actif
	) {
	}

	public record FaqResponse(
			UUID id,
			String question,
			String motsCles,
			String reponse,
			String categorie,
			String rolesAutorises,
			String lienWeb,
			String lienMobile,
			boolean actif,
			Instant creeLe,
			Instant modifieeLe
	) {
	}

	public record PageResponse<T>(
			List<T> contenu,
			int page,
			int taille,
			long totalElements,
			int totalPages
	) {
	}
}
