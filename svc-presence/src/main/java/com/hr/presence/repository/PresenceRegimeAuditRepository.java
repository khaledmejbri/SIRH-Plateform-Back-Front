package com.hr.presence.repository;

import com.hr.presence.domain.TypeCibleAuditRegime;
import com.hr.presence.entity.PresenceRegimeAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PresenceRegimeAuditRepository extends JpaRepository<PresenceRegimeAudit, UUID> {

	List<PresenceRegimeAudit> findByTypeCibleAndCibleIdOrderByHorodatageDesc(TypeCibleAuditRegime typeCible, UUID cibleId);

	List<PresenceRegimeAudit> findByCollaborateurIdOrderByHorodatageDesc(UUID collaborateurId);
}
