package com.hr.identiteacces.repository;

import com.hr.identiteacces.entity.ActivationToken;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ActivationTokenRepository extends JpaRepository<ActivationToken, UUID> {

	Optional<ActivationToken> findByTokenHash(String tokenHash);
}
