package com.hr.engagement.notes;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface NoteLikeRepository extends JpaRepository<NoteLike, UUID> {

	boolean existsByNoteIdAndCompteId(UUID noteId, UUID compteId);

	List<NoteLike> findByNoteIdInAndCompteId(Collection<UUID> noteIds, UUID compteId);

	@Modifying
	@Query(value = """
			INSERT INTO eng_note_like (id, societe_id, note_id, compte_id, cree_le)
			VALUES (:id, :societeId, :noteId, :compteId, :creeLe)
			ON CONFLICT (societe_id, note_id, compte_id) DO NOTHING
			""", nativeQuery = true)
	int insererSiAbsent(
			@Param("id") UUID id,
			@Param("societeId") UUID societeId,
			@Param("noteId") UUID noteId,
			@Param("compteId") UUID compteId,
			@Param("creeLe") Instant creeLe);

	@Modifying
	@Query(value = """
			DELETE FROM eng_note_like
			WHERE societe_id = :societeId AND note_id = :noteId AND compte_id = :compteId
			""", nativeQuery = true)
	int supprimerSiPresent(
			@Param("societeId") UUID societeId,
			@Param("noteId") UUID noteId,
			@Param("compteId") UUID compteId);
}
