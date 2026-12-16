package com.hr.engagement.tempsreel;

import com.hr.commun.societe.SocieteContexte;
import com.hr.engagement.notes.EngagementEvenements.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;

/**
 * Relais {@code AFTER_COMMIT} sur Virtual Threads avec propagation {@link SocieteContexte#executer} :
 * aucun appel Kafka ou HTTP aval n'est exécuté dans une transaction JDBC.
 */
@Component
public class EngagementEvenementListener {

	private final EngagementKafkaProducteur producteur;
	private final ExecutorService virtualExecutor;

	public EngagementEvenementListener(
			EngagementKafkaProducteur producteur,
			@Qualifier("engagementVirtualExecutor") ExecutorService virtualExecutor) {
		this.producteur = producteur;
		this.virtualExecutor = virtualExecutor;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void surNotePubliee(NotePublieeEvent event) {
		executerDansSociete(event.societeId(), () -> {
			producteur.publierEvenementLive(event.societeId(), "NOTE_PUBLIEE", event);
			producteur.notifierPublicationNote(
					event.societeId(),
					event.noteId(),
					event.numero(),
					event.titre(),
					event.auteurCompteId(),
					event.auteurNom());
		});
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void surNoteArchivee(NoteArchiveeEvent event) {
		executerDansSociete(event.societeId(), () ->
				producteur.publierEvenementLive(event.societeId(), "NOTE_ARCHIVEE", event));
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void surNoteLikeMaj(NoteLikeMajEvent event) {
		executerDansSociete(event.societeId(), () ->
				producteur.publierEvenementLive(event.societeId(), "NOTE_LIKE_MAJ", event));
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void surNoteCommentaireAjoute(NoteCommentaireAjouteEvent event) {
		executerDansSociete(event.societeId(), () -> {
			producteur.publierEvenementLive(event.societeId(), "NOTE_COMMENTAIRE_AJOUTE", event);
			producteur.notifierCommentaireNote(
					event.societeId(),
					event.noteId(),
					event.numero(),
					event.titreNote(),
					event.noteAuteurCompteId(),
					event.commentaireId(),
					event.commentaireAuteurCompteId(),
					event.commentaireAuteurNom());
		});
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void surNoteCommentaireSupprime(NoteCommentaireSupprimeEvent event) {
		executerDansSociete(event.societeId(), () ->
				producteur.publierEvenementLive(event.societeId(), "NOTE_COMMENTAIRE_SUPPRIME", event));
	}

	private void executerDansSociete(UUID societeId, Runnable action) {
		CompletableFuture.runAsync(() -> SocieteContexte.executer(societeId, action), virtualExecutor);
	}
}
