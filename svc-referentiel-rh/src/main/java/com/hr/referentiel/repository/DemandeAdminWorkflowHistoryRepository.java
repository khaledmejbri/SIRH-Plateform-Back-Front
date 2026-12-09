package com.hr.referentiel.repository;

import com.hr.referentiel.domain.ActionWorkflowAdministratif;
import com.hr.referentiel.entity.DemandeAdminWorkflowHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Repository
public interface DemandeAdminWorkflowHistoryRepository extends JpaRepository<DemandeAdminWorkflowHistory, UUID> {
	/** D-N02 : l'un des acteurs (fiche ou compte) a-t-il pris l'une de ces décisions sur la demande ? */
	boolean existsByDemandeAdministrativeIdAndActionInAndActeurIdentifiantIn(
			UUID demandeId, Collection<ActionWorkflowAdministratif> actions,
			Collection<UUID> acteurs);

	@Query("select distinct h.demandeAdministrative.id from DemandeAdminWorkflowHistory h "
			+ "where h.demandeAdministrative.id in :demandeIds "
			+ "and h.action in :actions and h.acteurIdentifiant in :acteurs")
	Set<UUID> findDemandeIdsAvecDecisionActeur(
			@Param("demandeIds") Collection<UUID> demandeIds,
			@Param("actions") Collection<ActionWorkflowAdministratif> actions,
			@Param("acteurs") Collection<UUID> acteurs);

	List<DemandeAdminWorkflowHistory> findByDemandeAdministrativeIdOrderByDateActionAsc(UUID demandeAdministrativeId);
}
