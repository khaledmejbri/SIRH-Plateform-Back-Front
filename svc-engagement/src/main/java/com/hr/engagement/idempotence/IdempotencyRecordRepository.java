package com.hr.engagement.idempotence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface IdempotencyRecordRepository extends JpaRepository<EngIdempotencyRecord, UUID> {

	Optional<EngIdempotencyRecord> findByCompteIdAndMethodeCheminAndCleIdempotence(
			UUID compteId, String methodeChemin, String cleIdempotence);

	void deleteByCompteIdAndMethodeCheminAndCleIdempotenceAndStatut(
			UUID compteId, String methodeChemin, String cleIdempotence, StatutIdempotence statut);

	@Modifying
	@Query(value = "DELETE FROM eng_idempotency_record WHERE expire_le < :maintenant", nativeQuery = true)
	int purgerExpires(@Param("maintenant") Instant maintenant);
}
