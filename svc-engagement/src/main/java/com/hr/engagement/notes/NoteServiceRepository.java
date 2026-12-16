package com.hr.engagement.notes;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface NoteServiceRepository extends JpaRepository<NoteService, UUID> {

	@Query("""
			SELECT n FROM NoteService n
			WHERE n.statut = com.hr.engagement.notes.StatutNote.PUBLIEE
			  AND (:categorie IS NULL OR n.categorie = :categorie)
			  AND (:epingleeUniquement = false OR n.epinglee = true)
			  AND (:recherche IS NULL OR LOWER(n.titre) LIKE LOWER(CONCAT('%', :recherche, '%'))
			       OR LOWER(n.contenu) LIKE LOWER(CONCAT('%', :recherche, '%'))
			       OR LOWER(n.numero) LIKE LOWER(CONCAT('%', :recherche, '%')))
			ORDER BY n.epinglee DESC, n.publieeLe DESC, n.creeLe DESC
			""")
	Page<NoteService> rechercherPubliees(
			@Param("categorie") CategorieNote categorie,
			@Param("epingleeUniquement") boolean epingleeUniquement,
			@Param("recherche") String recherche,
			Pageable pageable);

	@Query("""
			SELECT n FROM NoteService n
			WHERE (:statut IS NULL OR n.statut = :statut)
			  AND (:categorie IS NULL OR n.categorie = :categorie)
			  AND (:auteurCompteId IS NULL OR n.auteurCompteId = :auteurCompteId)
			  AND (:recherche IS NULL OR LOWER(n.titre) LIKE LOWER(CONCAT('%', :recherche, '%'))
			       OR LOWER(n.contenu) LIKE LOWER(CONCAT('%', :recherche, '%'))
			       OR LOWER(n.numero) LIKE LOWER(CONCAT('%', :recherche, '%')))
			ORDER BY n.epinglee DESC, n.creeLe DESC
			""")
	Page<NoteService> rechercherAdmin(
			@Param("statut") StatutNote statut,
			@Param("categorie") CategorieNote categorie,
			@Param("auteurCompteId") UUID auteurCompteId,
			@Param("recherche") String recherche,
			Pageable pageable);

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
