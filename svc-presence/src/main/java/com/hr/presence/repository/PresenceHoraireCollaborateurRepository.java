package com.hr.presence.repository;

import com.hr.presence.entity.PresenceHoraireCollaborateur;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PresenceHoraireCollaborateurRepository extends JpaRepository<PresenceHoraireCollaborateur, UUID> {

	List<PresenceHoraireCollaborateur> findByCollaborateurIdOrderByDateDebutDescJourSemaineAsc(UUID collaborateurId);

	List<PresenceHoraireCollaborateur> findByCollaborateurIdAndActifTrueOrderByJourSemaineAsc(UUID collaborateurId);

	List<PresenceHoraireCollaborateur> findByActifTrueOrderByCollaborateurIdAscJourSemaineAsc();

	@Query("select h from PresenceHoraireCollaborateur h "
			+ "where h.collaborateurId in :collabIds and h.actif = true "
			+ "and h.dateDebut <= :fin and (h.dateFin is null or h.dateFin >= :debut) "
			+ "order by h.dateDebut desc, h.jourSemaine asc")
	List<PresenceHoraireCollaborateur> findActifsPourCollaborateursEtPeriode(
			@Param("collabIds") Collection<UUID> collabIds,
			@Param("debut") LocalDate debut,
			@Param("fin") LocalDate fin);
}
