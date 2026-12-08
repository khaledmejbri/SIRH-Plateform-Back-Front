package com.hr.presence.entity;

import com.hr.presence.domain.ActionAuditRegime;
import com.hr.presence.domain.TypeCibleAuditRegime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Journal d'audit immuable des régimes de travail et affectations collaborateurs (C-L-02).
 */
@Entity
@Table(
		name = "presence_regime_audit",
		indexes = {
				@Index(name = "idx_presence_regime_audit_cible", columnList = "type_cible, cible_id, horodatage"),
				@Index(name = "idx_presence_regime_audit_collab", columnList = "collaborateur_id, horodatage")
		}
)
public class PresenceRegimeAudit {

	@Id
	@Column(updatable = false)
	private UUID id = UUID.randomUUID();

	@Enumerated(EnumType.STRING)
	@Column(name = "type_cible", nullable = false, length = 30, updatable = false)
	private TypeCibleAuditRegime typeCible;

	@Column(name = "cible_id", nullable = false, updatable = false)
	private UUID cibleId;

	@Column(name = "collaborateur_id", updatable = false)
	private UUID collaborateurId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 40, updatable = false)
	private ActionAuditRegime action;

	@Column(name = "avant_json", columnDefinition = "text", updatable = false)
	private String avantJson;

	@Column(name = "apres_json", columnDefinition = "text", updatable = false)
	private String apresJson;

	@Column(name = "acteur_compte_id", nullable = false, length = 64, updatable = false)
	private String acteurCompteId;

	@Column(name = "acteur_nom", length = 160, updatable = false)
	private String acteurNom;

	@Column(name = "acteur_role", nullable = false, length = 30, updatable = false)
	private String acteurRole;

	@Column(nullable = false, updatable = false)
	private Instant horodatage = Instant.now();

	protected PresenceRegimeAudit() {
	}

	public PresenceRegimeAudit(
			TypeCibleAuditRegime typeCible,
			UUID cibleId,
			UUID collaborateurId,
			ActionAuditRegime action,
			String avantJson,
			String apresJson,
			String acteurCompteId,
			String acteurNom,
			String acteurRole) {
		this.typeCible = typeCible;
		this.cibleId = cibleId;
		this.collaborateurId = collaborateurId;
		this.action = action;
		this.avantJson = avantJson;
		this.apresJson = apresJson;
		this.acteurCompteId = acteurCompteId;
		this.acteurNom = acteurNom;
		this.acteurRole = acteurRole;
	}

	public UUID getId() { return id; }
	public TypeCibleAuditRegime getTypeCible() { return typeCible; }
	public UUID getCibleId() { return cibleId; }
	public UUID getCollaborateurId() { return collaborateurId; }
	public ActionAuditRegime getAction() { return action; }
	public String getAvantJson() { return avantJson; }
	public String getApresJson() { return apresJson; }
	public String getActeurCompteId() { return acteurCompteId; }
	public String getActeurNom() { return acteurNom; }
	public String getActeurRole() { return acteurRole; }
	public Instant getHorodatage() { return horodatage; }
}
