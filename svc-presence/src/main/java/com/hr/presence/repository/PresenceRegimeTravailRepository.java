package com.hr.presence.repository;

import com.hr.presence.entity.PresenceRegimeTravail;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PresenceRegimeTravailRepository extends JpaRepository<PresenceRegimeTravail, UUID> {

	Optional<PresenceRegimeTravail> findByCodeIgnoreCase(String code);

	boolean existsByCodeIgnoreCase(String code);

	Optional<PresenceRegimeTravail> findByLibelleIgnoreCaseAndActifTrue(String libelle);

	List<PresenceRegimeTravail> findByActifTrueOrderByEstDefautDescLibelleAsc();

	List<PresenceRegimeTravail> findAllByOrderByEstDefautDescActifDescLibelleAsc();

	Optional<PresenceRegimeTravail> findFirstByEstDefautTrueAndActifTrue();

	Optional<PresenceRegimeTravail> findFirstByEstDefautTrue();
}
