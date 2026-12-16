package com.hr.engagement.notes;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CompteurNumeroRepository extends JpaRepository<CompteurNumero, UUID> {

	@Modifying
	@Query(value = """
			INSERT INTO eng_compteur_numero (id, societe_id, periode, dernier_numero)
			VALUES (:id, :societeId, :periode, 0)
			ON CONFLICT (societe_id, periode) DO NOTHING
			""", nativeQuery = true)
	int amorcerSiAbsent(
			@Param("id") UUID id,
			@Param("societeId") UUID societeId,
			@Param("periode") String periode);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT c FROM CompteurNumero c WHERE c.periode = :periode")
	Optional<CompteurNumero> trouverPourMiseAJour(@Param("periode") String periode);
}
