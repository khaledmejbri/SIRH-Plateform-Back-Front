package com.hr.engagement.notes;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class NoteDtos {

	private NoteDtos() {
	}

	public record CreerNoteRequest(
			@NotBlank(message = "Le titre est obligatoire.")
			@Size(max = 200, message = "Le titre ne doit pas dépasser 200 caractères.")
			String titre,
			@NotBlank(message = "Le contenu est obligatoire.")
			@Size(max = 20000, message = "Le contenu est trop long.")
			String contenu,
			CategorieNote categorie,
			Boolean epinglee,
			Boolean accuseLectureRequis,
			Boolean publierImmediatement
	) {
	}

	public record ModifierNoteRequest(
			@NotBlank(message = "Le titre est obligatoire.")
			@Size(max = 200, message = "Le titre ne doit pas dépasser 200 caractères.")
			String titre,
			@NotBlank(message = "Le contenu est obligatoire.")
			@Size(max = 20000, message = "Le contenu est trop long.")
			String contenu,
			CategorieNote categorie,
			Boolean epinglee,
			Boolean accuseLectureRequis
	) {
	}

	public record CreerCommentaireRequest(
			@NotBlank(message = "Le commentaire ne peut pas être vide.")
			@Size(max = 2000, message = "Le commentaire ne doit pas dépasser 2000 caractères.")
			String contenu
	) {
	}

	public record NoteResponse(
			UUID id,
			String numero,
			String titre,
			String contenu,
			CategorieNote categorie,
			StatutNote statut,
			boolean epinglee,
			boolean accuseLectureRequis,
			boolean aImage,
			String imageUrl,
			UUID auteurCompteId,
			String auteurNom,
			String auteurRole,
			int nbLikes,
			int nbCommentaires,
			int nbLectures,
			boolean aimeParMoi,
			boolean luParMoi,
			Instant publieeLe,
			Instant creeLe,
			Instant modifieeLe,
			Long version
	) {
	}

	public record CommentaireResponse(
			UUID id,
			UUID noteId,
			UUID auteurCompteId,
			String auteurNom,
			String auteurRole,
			String contenu,
			boolean supprimableParMoi,
			Instant creeLe
	) {
	}

	public record LectureResponse(
			UUID id,
			UUID noteId,
			UUID compteId,
			String nomComplet,
			Instant luLe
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
