package com.hr.engagement.notes;

import com.hr.commun.societe.SocieteContexte;
import com.hr.engagement.config.EngagementProperties;
import com.hr.engagement.notes.NoteDtos.*;
import com.hr.engagement.web.EngagementMetierException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NoteServiceMetierTest {

	@Mock
	private NoteServiceRepository noteRepo;
	@Mock
	private CompteurNumeroRepository compteurRepo;
	@Mock
	private NoteLikeRepository likeRepo;
	@Mock
	private NoteCommentaireRepository commentaireRepo;
	@Mock
	private NoteLectureRepository lectureRepo;
	@Mock
	private ApplicationEventPublisher eventPublisher;

	private NoteServiceMetier service;
	private final UUID societeId = UUID.randomUUID();

	@BeforeEach
	void setUp() {
		SocieteContexte.definir(societeId);
		StockageImageService stockage = new StockageImageService(new EngagementProperties());
		service = new NoteServiceMetier(
				noteRepo, compteurRepo, likeRepo, commentaireRepo, lectureRepo, stockage, eventPublisher, null);
	}

	@AfterEach
	void tearDown() {
		SocieteContexte.effacer();
	}

	@Test
	void regleDirectionA4AutorisePropreNoteEtRefuseNoteAutrui403() {
		UUID directionId = UUID.randomUUID();
		UUID rhId = UUID.randomUUID();
		UUID noteId = UUID.randomUUID();

		NoteService noteAutrui = new NoteService();
		noteAutrui.setId(noteId);
		noteAutrui.setAuteurCompteId(rhId);
		noteAutrui.setStatut(StatutNote.BROUILLON);

		when(noteRepo.findById(noteId)).thenReturn(Optional.of(noteAutrui));

		// DIRECTION tente de modifier/publier la note d'un RH -> 403
		assertThatThrownBy(() -> service.publierAdmin(noteId, directionId, false))
				.isInstanceOf(EngagementMetierException.class)
				.satisfies(ex -> assertThat(((EngagementMetierException) ex).getHttpStatus()).isEqualTo(403));

		// RH peut publier la même note -> 200
		when(noteRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
		NoteResponse rep = service.publierAdmin(noteId, rhId, true);
		assertThat(rep.statut()).isEqualTo(StatutNote.PUBLIEE);

		// DIRECTION peut modifier sa propre note
		noteAutrui.setAuteurCompteId(directionId);
		noteAutrui.setStatut(StatutNote.BROUILLON);
		NoteResponse repDir = service.modifierAdmin(noteId, directionId, false,
				new ModifierNoteRequest("Nouveau titre", "Nouveau contenu", CategorieNote.DIRECTION, true, false));
		assertThat(repDir.titre()).isEqualTo("Nouveau titre");
	}

	@Test
	void likeIdempotentNeDoubleComptePas() {
		UUID noteId = UUID.randomUUID();
		UUID compteId = UUID.randomUUID();
		NoteService note = new NoteService();
		note.setId(noteId);
		note.setStatut(StatutNote.PUBLIEE);
		note.setNbLikes(1);
		note.setAuteurCompteId(UUID.randomUUID());

		when(noteRepo.findByIdAndStatut(noteId, StatutNote.PUBLIEE)).thenReturn(Optional.of(note));
		when(likeRepo.insererSiAbsent(any(), any(), any(), any(), any())).thenReturn(0);

		NoteResponse rep = service.liker(noteId, compteId);

		assertThat(rep.aimeParMoi()).isTrue();
		assertThat(rep.nbLikes()).isEqualTo(1);
		verify(noteRepo, never()).incrementerLikes(any());
	}

	@Test
	void telechargerImageBrouillonRefuseDirectionAutreAuteur403() {
		UUID noteId = UUID.randomUUID();
		UUID rhId = UUID.randomUUID();
		UUID directionId = UUID.randomUUID();

		NoteService brouillonRh = new NoteService();
		brouillonRh.setId(noteId);
		brouillonRh.setStatut(StatutNote.BROUILLON);
		brouillonRh.setAuteurCompteId(rhId);
		brouillonRh.setImageObjetMinio("soc/note.jpg");

		when(noteRepo.findById(noteId)).thenReturn(Optional.of(brouillonRh));

		assertThatThrownBy(() -> service.telechargerImage(noteId, directionId, false))
				.isInstanceOf(EngagementMetierException.class)
				.satisfies(ex -> assertThat(((EngagementMetierException) ex).getHttpStatus()).isEqualTo(403));
	}

	@Test
	void suppressionCommentaireRefuseAutreCollaborateurMaisAutoriseRh() {
		UUID noteId = UUID.randomUUID();
		UUID commentId = UUID.randomUUID();
		UUID auteurId = UUID.randomUUID();
		UUID autreId = UUID.randomUUID();

		NoteService note = new NoteService();
		note.setId(noteId);
		note.setStatut(StatutNote.PUBLIEE);
		note.setNbCommentaires(1);

		NoteCommentaire commentaire = new NoteCommentaire();
		commentaire.setId(commentId);
		commentaire.setNoteId(noteId);
		commentaire.setAuteurCompteId(auteurId);

		when(noteRepo.findById(noteId)).thenReturn(Optional.of(note));
		when(commentaireRepo.findByIdAndNoteId(commentId, noteId)).thenReturn(Optional.of(commentaire));

		assertThatThrownBy(() -> service.supprimerCommentaire(noteId, commentId, autreId, false))
				.isInstanceOf(EngagementMetierException.class)
				.satisfies(ex -> assertThat(((EngagementMetierException) ex).getHttpStatus()).isEqualTo(403));

		service.supprimerCommentaire(noteId, commentId, autreId, true);
		verify(commentaireRepo).delete(commentaire);
		verify(noteRepo).decrementerCommentaires(noteId);
	}
}
