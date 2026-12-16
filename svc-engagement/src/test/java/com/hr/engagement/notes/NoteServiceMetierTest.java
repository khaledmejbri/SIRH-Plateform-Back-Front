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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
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
	@SuppressWarnings("unchecked")
	void listerPublieesEtAdminAvecFiltresNullEtNonNull() {
		UUID compteId = UUID.randomUUID();
		NoteService note = new NoteService();
		note.setId(UUID.randomUUID());
		note.setNumero("NDS-202612-0001");
		note.setTitre("Note test");
		note.setContenu("Contenu");
		note.setCategorie(CategorieNote.RH);
		note.setStatut(StatutNote.PUBLIEE);
		note.setAuteurCompteId(compteId);
		note.setAuteurNom("DRH");
		note.setAuteurRole("RH");

		when(noteRepo.findAll(any(Specification.class), any(Pageable.class)))
				.thenReturn(new PageImpl<>(List.of(note)));
		when(likeRepo.findByNoteIdInAndCompteId(any(), any())).thenReturn(List.of());
		when(lectureRepo.findByNoteIdInAndCompteId(any(), any())).thenReturn(List.of());

		PageResponse<NoteResponse> pubNull = service.listerPubliees(compteId, null, null, false, 0, 20);
		assertThat(pubNull.contenu()).hasSize(1);
		assertThat(pubNull.contenu().get(0).numero()).isEqualTo("NDS-202612-0001");

		PageResponse<NoteResponse> pubFiltre = service.listerPubliees(
				compteId, CategorieNote.RH, "note", true, 0, 10);
		assertThat(pubFiltre.contenu()).hasSize(1);

		PageResponse<NoteResponse> adminNull = service.listerAdmin(compteId, true, null, null, null, 0, 20);
		assertThat(adminNull.contenu()).hasSize(1);

		PageResponse<NoteResponse> adminDir = service.listerAdmin(
				compteId, false, StatutNote.BROUILLON, CategorieNote.DIRECTION, "test", 0, 20);
		assertThat(adminDir.contenu()).hasSize(1);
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
