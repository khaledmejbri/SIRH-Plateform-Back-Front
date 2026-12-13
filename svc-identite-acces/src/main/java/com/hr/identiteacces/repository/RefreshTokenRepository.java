package com.hr.identiteacces.repository;

import com.hr.identiteacces.entity.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

	Optional<RefreshToken> findByTokenHash(String tokenHash);

	@Modifying
	@Query("update RefreshToken r set r.revokedAt = :now where r.id = :id and r.revokedAt is null and r.expiresAt > :now")
	int revoquerSiActif(@Param("id") UUID id, @Param("now") Instant now);

	@Modifying
	@Query("update RefreshToken r set r.revokedAt = :now where r.tokenHash = :tokenHash and r.revokedAt is null")
	int revoquerParHash(@Param("tokenHash") String tokenHash, @Param("now") Instant now);
}
