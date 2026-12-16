package com.hr.engagement.notes;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface NoteServiceRepository extends JpaRepository<NoteService, UUID>, JpaSpecificationExecutor<NoteService> {

	Optional<NoteService> findByIdAndStatut(UUID id, StatutNote statut);

	@Modifying
	@Query("UPDATE NoteService n SET n.nbLikes = n.nbLikes + 1 WHERE n.id = :noteId")
	int incrementerLikes(@Param("noteId") UUID noteId);

	@Modifying
	@Query("UPDATE NoteService n SET n.nbLikes = CASE WHEN n.nbLikes > 0 THEN n.nbLikes - 1 ELSE 0 END WHERE n.id = :noteId")
	int decrementerLikes(@Param("noteId") UUID noteId);

	@Modifying
	@Query("UPDATE NoteService n SET n.nbCommentaires = n.nbCommentaires + 1 WHERE n.id = :noteId")
	int incrementerCommentaires(@Param("noteId") UUID noteId);

	@Modifying
	@Query("UPDATE NoteService n SET n.nbCommentaires = CASE WHEN n.nbCommentaires > 0 THEN n.nbCommentaires - 1 ELSE 0 END WHERE n.id = :noteId")
	int decrementerCommentaires(@Param("noteId") UUID noteId);

	@Modifying
	@Query("UPDATE NoteService n SET n.nbLectures = n.nbLectures + 1 WHERE n.id = :noteId")
	int incrementerLectures(@Param("noteId") UUID noteId);
}
