package com.hr.engagement.notes;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface NoteCommentaireRepository extends JpaRepository<NoteCommentaire, UUID> {

	Page<NoteCommentaire> findByNoteIdOrderByCreeLeAsc(UUID noteId, Pageable pageable);

	Optional<NoteCommentaire> findByIdAndNoteId(UUID id, UUID noteId);
}
