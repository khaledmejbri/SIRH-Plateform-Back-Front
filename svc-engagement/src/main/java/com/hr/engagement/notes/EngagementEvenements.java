package com.hr.engagement.notes;

import java.time.Instant;
import java.util.UUID;

/**
 * Événements applicatifs publiés en fin de transaction ({@code AFTER_COMMIT}) vers Kafka et SSE.
 */
public final class EngagementEvenements {

	private EngagementEvenements() {
	}

	public record NotePublieeEvent(
			UUID societeId,
			UUID noteId,
			String numero,
			String titre,
			CategorieNote categorie,
			boolean epinglee,
			UUID auteurCompteId,
			String auteurNom,
			Instant publieeLe
	) {
	}

	public record NoteArchiveeEvent(
			UUID societeId,
			UUID noteId,
			String numero
	) {
	}

	public record NoteLikeMajEvent(
			UUID societeId,
			UUID noteId,
			int nbLikes
	) {
	}

	public record NoteCommentaireAjouteEvent(
			UUID societeId,
			UUID noteId,
			String numero,
			String titreNote,
			UUID noteAuteurCompteId,
			UUID commentaireId,
			UUID commentaireAuteurCompteId,
			String commentaireAuteurNom,
			String contenu,
			int nbCommentaires,
			Instant creeLe
	) {
	}

	public record NoteCommentaireSupprimeEvent(
			UUID societeId,
			UUID noteId,
			UUID commentaireId,
			int nbCommentaires
	) {
	}
}
