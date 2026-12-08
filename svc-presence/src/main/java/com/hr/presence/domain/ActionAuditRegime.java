package com.hr.presence.domain;

/** Actions tracées dans le journal d'audit des régimes de travail et affectations (C-L-02). */
public enum ActionAuditRegime {
	CREATION,
	MODIFICATION,
	ARCHIVAGE,
	REACTIVATION,
	DEFINIR_DEFAUT,
	SUPPRESSION,
	AFFECTATION_CREEE,
	AFFECTATION_CLOTUREE,
	AFFECTATION_SUPPRIMEE
}
