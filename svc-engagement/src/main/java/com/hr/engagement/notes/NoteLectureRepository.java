package com.hr.engagement.notes;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface NoteLectureRepository extends JpaRepository<NoteLecture, UUID> {

	boolean existsByNoteIdAndCompteId(UUID noteId, UUID compteId);

	List<NoteLecture> findByNoteIdInAndCompteId(Collection<UUID> noteIds, UUID compteId);

	Page<NoteLecture> findByNoteIdOrderByLuLeDesc(UUID noteId, Pageable pageable);

	@Modifying
	@Query(value = """
			INSERT INTO eng_note_lecture (id, societe_id, note_id, compte_id, nom_complet, lu_le)
			VALUES (:id, :societeId, :noteId, :compteId, :nomComplet, :luLe)
			ON CONFLICT (societe_id, note_id, compte_id) DO NOTHING
			""", nativeQuery = true)
	int insererSiAbsent(
			@Param("id") UUID id,
			@Param("societeId") UUID societeId,
			@Param("noteId") UUID noteId,
			@Param("compteId") UUID compteId,
			@Param("nomComplet") String nomComplet,
			@Param("luLe") Instant luLe);
}
