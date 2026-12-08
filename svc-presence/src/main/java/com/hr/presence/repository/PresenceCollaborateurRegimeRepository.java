package com.hr.presence.repository;

import com.hr.presence.entity.PresenceCollaborateurRegime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PresenceCollaborateurRegimeRepository extends JpaRepository<PresenceCollaborateurRegime, UUID> {

	List<PresenceCollaborateurRegime> findByCollaborateurIdOrderByDateDebutDesc(UUID collaborateurId);

	List<PresenceCollaborateurRegime> findByCollaborateurIdOrderByDateDebutAsc(UUID collaborateurId);

	long countByRegimeId(UUID regimeId);

	boolean existsByRegimeId(UUID regimeId);

	@Query("select a.regimeId, count(a) from PresenceCollaborateurRegime a group by a.regimeId")
	List<Object[]> compterAffectationsParRegime();

	@Query("""
			select a from PresenceCollaborateurRegime a
			where a.collaborateurId in :collaborateurIds
			  and a.dateDebut <= :au
			  and (a.dateFin is null or a.dateFin >= :du)
			order by a.collaborateurId asc, a.dateDebut asc
			""")
	List<PresenceCollaborateurRegime> findAffectationsSurPeriode(
			@Param("collaborateurIds") Collection<UUID> collaborateurIds,
			@Param("du") LocalDate du,
			@Param("au") LocalDate au);

	@Query("""
			select a from PresenceCollaborateurRegime a
			where a.collaborateurId in :collaborateurIds
			  and (a.dateFin is null or a.dateFin >= :aPartirDe)
			order by a.collaborateurId asc, a.dateDebut asc
			""")
	List<PresenceCollaborateurRegime> findActivesEtFutures(
			@Param("collaborateurIds") Collection<UUID> collaborateurIds,
			@Param("aPartirDe") LocalDate aPartirDe);
}
