package com.hr.presence.web;

public final class PresenceSecurityExpressions {

	public static final String BACKOFFICE_LECTURE = "hasAnyRole('RH','DIRECTION','ADMIN')";

	public static final String BACKOFFICE_ECRITURE = "hasAnyRole('RH','ADMIN')";

	public static final String MOBILE_USER = "hasRole('USER')";

	/** Demandes d'heures supplémentaires (matrice § 4.2) ; le périmètre D-H03 est vérifié en service. */
	public static final String DEMANDEUR_HEURES_SUP = "hasAnyRole('RO','RESPONSABLE','RH','ADMIN')";

	/** Portail Web RO / Responsable d'équipe (D-P33). */
	public static final String RO_PORTAIL = "hasAnyRole('RO','RESPONSABLE')";

	/** Lecture du catalogue des régimes actifs et historiques d'affectation. */
	public static final String REGIMES_LECTURE = "hasAnyRole('RO','RESPONSABLE','RH','DIRECTION','ADMIN')";

	/** Création/suppression d'affectations de régimes (périmètre D-H03 vérifié en service pour RO/RESPONSABLE). */
	public static final String REGIMES_AFFECTATION = "hasAnyRole('RO','RESPONSABLE','RH','ADMIN')";

	/** Lecture des sites actifs (mobile + Portail Web RO). */
	public static final String SITES_LECTURE = "hasAnyRole('USER','RO','RESPONSABLE')";

	private PresenceSecurityExpressions() {
	}
}
