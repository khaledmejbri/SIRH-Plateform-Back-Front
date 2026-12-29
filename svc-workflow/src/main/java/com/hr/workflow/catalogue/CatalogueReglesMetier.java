package com.hr.workflow.catalogue;

import com.hr.workflow.catalogue.CatalogueTypesObjet.ActionRegleMetierCatalogue;
import com.hr.workflow.catalogue.CatalogueTypesObjet.PresetRegleMetierCatalogue;
import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeActionRegle;
import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeVariable;
import com.hr.workflow.catalogue.CatalogueTypesObjet.VariableCatalogue;
import com.hr.workflow.definition.Condition.ConditionEt;
import com.hr.workflow.definition.Condition.ConditionFeuille;
import com.hr.workflow.definition.ReglesMetierDefinition;
import com.hr.workflow.definition.ReglesMetierDefinition.RegleMetierItem;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Registre data-driven des domaines de règles métier applicatives (BRMS unifié — D-P44).
 * Déclare pour chaque domaine ({@code TEMPS_TRAVAIL}, {@code POINTAGE}, {@code REGLES_DOCUMENTS},
 * {@code REGLES_CONGES}, {@code REGLES_FORMATIONS}, {@code REGLES_EVALUATIONS}) ses variables,
 * ses actions typées, ses presets et ses valeurs par défaut.
 */
public final class CatalogueReglesMetier {

	public static final String OBJET_TYPE_TEMPS_TRAVAIL = "TEMPS_TRAVAIL";
	public static final String OBJET_TYPE_POINTAGE = "POINTAGE";
	public static final String OBJET_TYPE_REGLES_DOCUMENTS = "REGLES_DOCUMENTS";
	public static final String OBJET_TYPE_REGLES_CONGES = "REGLES_CONGES";
	public static final String OBJET_TYPE_REGLES_FORMATIONS = "REGLES_FORMATIONS";
	public static final String OBJET_TYPE_REGLES_EVALUATIONS = "REGLES_EVALUATIONS";

	public static final Set<String> VALEURS_CELLULE_JF_EXCLU = Set.of("VIDE", "ZERO", "RH", "A");

	// ─── Domaine 1 : TEMPS_TRAVAIL ───────────────────────────────────────────

	public static final List<VariableCatalogue> VARIABLES_TEMPS_TRAVAIL = List.of(
			new VariableCatalogue("regime_code", TypeVariable.LISTE, "Code du régime de travail",
					null, "/api/rh/v1/presence/regimes-travail"),
			new VariableCatalogue("regime_mode", TypeVariable.LISTE, "Mode de calcul du régime",
					List.of("HEBDOMADAIRE", "FORFAIT_JOURS"), null),
			VariableCatalogue.simple("forfait_jours_mensuel", TypeVariable.ENTIER, "Forfait jours mensuel"),
			VariableCatalogue.simple("heures_hebdomadaires", TypeVariable.DECIMAL, "Heures hebdomadaires du régime"),
			VariableCatalogue.simple("est_forfait_jours", TypeVariable.BOOLEEN, "Régime au forfait jours"),
			VariableCatalogue.simple("est_regime_defaut", TypeVariable.BOOLEEN, "Régime par défaut de la société"),
			VariableCatalogue.simple("direction", TypeVariable.TEXTE, "Direction"),
			VariableCatalogue.simple("departement", TypeVariable.TEXTE, "Département"),
			VariableCatalogue.simple("service", TypeVariable.TEXTE, "Service"),
			VariableCatalogue.simple("qualification", TypeVariable.TEXTE, "Qualification / Poste"),
			VariableCatalogue.simple("affectation", TypeVariable.TEXTE, "Affectation")
	);

	public static final List<ActionRegleMetierCatalogue> ACTIONS_TEMPS_TRAVAIL = List.of(
			actionBooleen(
					"comptabiliser_jour_ferie",
					"Comptabiliser les jours fériés",
					"Crédite les heures de référence sur un jour férié ouvré.",
					"Jours fériés",
					Boolean.TRUE),
			actionBooleen(
					"exporter_jour_ferie_excel",
					"Exporter « JF » dans Excel",
					"Affiche « JF » dans la grille et compte le jour dans la colonne JF.",
					"Jours fériés",
					Boolean.TRUE),
			actionBooleen(
					"inclure_jf_dans_jours_travailles",
					"Inclure les jours fériés dans « Jours travaillés »",
					"Ajoute chaque jour férié ouvré comptabilisé au compteur Jours travaillés (ex. 21 + 1 = 22).",
					"Jours fériés",
					Boolean.FALSE),
			actionListe(
					"valeur_cellule_jf_exclu",
					"Affichage Excel si jour férié exclu",
					"Code écrit dans la cellule du jour quand le jour férié est exclu.",
					"Jours fériés",
					List.of("VIDE", "ZERO", "RH", "A"),
					libelles(
							"VIDE", "Cellule vide",
							"ZERO", "0",
							"RH", "RH (Repos)",
							"A", "A (Absence)"),
					"VIDE"),
			actionBooleen(
					"inclure_conge_dans_jours_travailles",
					"Inclure les congés dans « Jours travaillés »",
					"Comptabilise les jours de congé approuvés dans le compteur Jours travaillés.",
					"Calcul & Plafonds",
					Boolean.FALSE),
			actionDecimal(
					"seuil_jour_travaille_heures",
					"Seuil « Jour travaillé » (heures)",
					"Nombre d'heures minimum pour compter un jour travaillé (défaut : selon régime).",
					"Calcul & Plafonds",
					BigDecimal.ZERO,
					BigDecimal.valueOf(24),
					new BigDecimal("0.5"),
					null),
			actionBooleen(
					"generer_heures_sup",
					"Générer des heures supplémentaires",
					"Surcharge le calcul des heures supplémentaires du régime.",
					"Calcul & Plafonds",
					null),
			actionDecimal(
					"plafond_mensuel_heures",
					"Plafond mensuel d'heures",
					"Plafonne le total mensuel d'heures comptabilisées (optionnel).",
					"Calcul & Plafonds",
					BigDecimal.ONE,
					BigDecimal.valueOf(350),
					BigDecimal.ONE,
					null),
			actionListe(
					"mode_arrondi_heures_jour",
					"Mode d'arrondi des heures par jour",
					"Règle d'arrondi appliquée au total quotidien d'heures.",
					"Calcul & Plafonds",
					List.of("AUCUN", "QUART_HEURE_INF", "QUART_HEURE_PROCHE", "DEMI_HEURE_INF"),
					libelles(
							"AUCUN", "Aucun arrondi (exact)",
							"QUART_HEURE_INF", "Quart d'heure inférieur (15 min)",
							"QUART_HEURE_PROCHE", "Quart d'heure le plus proche (15 min)",
							"DEMI_HEURE_INF", "Demi-heure inférieure (30 min)"),
					"AUCUN"),
			actionBooleen(
					"inclure_dans_export_excel",
					"Inclure dans l'export Excel",
					"Si Non, les collaborateurs correspondants sont omis de l'export Excel.",
					"Export Excel",
					Boolean.TRUE),
			actionTexte(
					"observation_excel",
					"Mention dans la colonne Observation",
					"Texte ajouté automatiquement dans la colonne Observation de l'Excel.",
					"Export Excel",
					120,
					null)
	);

	public static final List<PresetRegleMetierCatalogue> PRESETS_TEMPS_TRAVAIL = List.of(
			new PresetRegleMetierCatalogue(
					"PRESET_JF_26J_INCLUS_JT",
					"Forfait 26 jours : JF comptés dans Jours travaillés (21 + 1 = 22)",
					"Inclut les jours fériés ouvrés dans le compteur Jours travaillés pour le forfait 26 jours.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(new RegleMetierItem(
									"JF_26J_INCLUS_JT",
									"Forfait 26 jours — JF inclus dans JT",
									"Ajoute les jours fériés comptabilisés au compteur Jours travaillés.",
									true,
									new ConditionFeuille("forfait_jours_mensuel", "egal", 26),
									actionsMap(
											"comptabiliser_jour_ferie", true,
											"exporter_jour_ferie_excel", true,
											"inclure_jf_dans_jours_travailles", true)
							)),
							actionsMap(
									"comptabiliser_jour_ferie", true,
									"exporter_jour_ferie_excel", true,
									"inclure_jf_dans_jours_travailles", false,
									"valeur_cellule_jf_exclu", "VIDE")
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_JF_UNIQUEMENT_26J",
					"Jours fériés uniquement pour le forfait 26 jours",
					"Comptabilise et exporte les jours fériés uniquement pour le régime CADRE_26J.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(new RegleMetierItem(
									"JF_CADRE_26J",
									"Forfait 26 jours uniquement",
									"Active les jours fériés pour le code régime CADRE_26J.",
									true,
									new ConditionFeuille("regime_code", "dans", List.of("CADRE_26J")),
									actionsMap(
											"comptabiliser_jour_ferie", true,
											"exporter_jour_ferie_excel", true)
							)),
							actionsMap(
									"comptabiliser_jour_ferie", false,
									"exporter_jour_ferie_excel", false,
									"valeur_cellule_jf_exclu", "VIDE")
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_DESACTIVER_HS",
					"Désactiver les heures sup pour une catégorie",
					"Désactive la génération d'heures supplémentaires pour les régimes au forfait jours.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(new RegleMetierItem(
									"DESACTIVER_HS_FORFAIT",
									"Pas d'heures sup au forfait jours",
									"Les collaborateurs au forfait jours ne génèrent pas d'heures supplémentaires.",
									true,
									new ConditionFeuille("est_forfait_jours", "egal", true),
									actionsMap("generer_heures_sup", false)
							)),
							Map.of()
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_EXCLURE_EXPORT",
					"Exclure une direction de l'export Excel",
					"Omet de l'export Excel les collaborateurs dont la direction contient « Direction ».",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(new RegleMetierItem(
									"EXCLURE_DIRECTION",
									"Exclure la direction de l'export",
									"Exclut les collaborateurs rattachés à une direction ciblée.",
									true,
									new ConditionFeuille("direction", "contient", "Direction"),
									actionsMap("inclure_dans_export_excel", false)
							)),
							actionsMap("inclure_dans_export_excel", true)
					)
			)
	);

	// ─── Domaine 2 : POINTAGE ────────────────────────────────────────────────

	public static final List<VariableCatalogue> VARIABLES_POINTAGE = List.of(
			new VariableCatalogue("site_id", TypeVariable.LISTE, "Site de pointage",
					null, "/api/rh/v1/admin/presence/sites"),
			VariableCatalogue.simple("site_code", TypeVariable.TEXTE, "Code du site"),
			new VariableCatalogue("site_type_lieu", TypeVariable.LISTE, "Type de lieu du site",
					List.of("EXTERIEUR", "INTERIEUR"), null),
			new VariableCatalogue("site_mode_qr", TypeVariable.LISTE, "Mode QR du site",
					List.of("PAPIER", "ECRAN"), null),
			new VariableCatalogue("type_pointage", TypeVariable.LISTE, "Type de pointage",
					List.of("ENTREE", "SORTIE", "DEBUT_PAUSE", "FIN_PAUSE"), null),
			VariableCatalogue.simple("en_retard", TypeVariable.BOOLEEN, "Pointage en retard"),
			VariableCatalogue.simple("retard_minutes", TypeVariable.ENTIER, "Retard (minutes)"),
			new VariableCatalogue("regime_code", TypeVariable.LISTE, "Code du régime de travail",
					null, "/api/rh/v1/presence/regimes-travail"),
			VariableCatalogue.simple("est_forfait_jours", TypeVariable.BOOLEEN, "Régime au forfait jours"),
			VariableCatalogue.simple("direction", TypeVariable.TEXTE, "Direction"),
			VariableCatalogue.simple("departement", TypeVariable.TEXTE, "Département"),
			VariableCatalogue.simple("service", TypeVariable.TEXTE, "Service")
	);

	public static final List<ActionRegleMetierCatalogue> ACTIONS_POINTAGE = List.of(
			actionBooleen(
					"pauses_activees",
					"Autoriser le pointage des pauses",
					"Autorise les pointages de début et fin de pause.",
					"Pauses",
					Boolean.TRUE),
			actionEntier(
					"pause_auto_deduite_minutes",
					"Pause automatique déduite (minutes)",
					"Durée de pause déduite automatiquement au-delà du seuil horaire.",
					"Pauses",
					BigDecimal.ZERO,
					BigDecimal.valueOf(240),
					BigDecimal.valueOf(5),
					0),
			actionDecimal(
					"seuil_pause_auto_heures",
					"Seuil de déclenchement de la pause auto (heures)",
					"Durée de journée à partir de laquelle la pause automatique est déduite.",
					"Pauses",
					BigDecimal.ZERO,
					BigDecimal.valueOf(24),
					new BigDecimal("0.5"),
					new BigDecimal("6.0")),
			actionListe(
					"mode_calcul_journee",
					"Mode de calcul de la journée",
					"Méthode d'appairage des pointages de la journée.",
					"Calcul de journée",
					List.of("PAIRES_STRICTES", "PREMIERE_ENTREE_DERNIERE_SORTIE", "POINTAGE_UNIQUE_PRESENCE"),
					libelles(
							"PAIRES_STRICTES", "Paires strictes (chaque Entrée → Sortie)",
							"PREMIERE_ENTREE_DERNIERE_SORTIE", "1ʳᵉ entrée → dernière sortie (ignore les intermédiaires)",
							"POINTAGE_UNIQUE_PRESENCE", "Pointage unique (1ʳᵉ entrée = présence forfaitaire)"),
					"PAIRES_STRICTES"),
			actionDecimal(
					"duree_journee_forfaitaire_heures",
					"Durée forfaitaire en pointage unique (heures)",
					"Durée retenue lorsqu'une présence est validée en mode pointage unique.",
					"Calcul de journée",
					new BigDecimal("0.5"),
					BigDecimal.valueOf(24),
					new BigDecimal("0.5"),
					null),
			actionEntier(
					"delai_grace_retard_minutes",
					"Délai de grâce retard (minutes)",
					"Tolérance accordée avant de qualifier un pointage en retard.",
					"Retards",
					BigDecimal.ZERO,
					BigDecimal.valueOf(180),
					BigDecimal.ONE,
					null),
			actionBooleen(
					"notifier_ro",
					"Notifier le responsable hiérarchique",
					"Envoie une notification au responsable opérationnel lors du pointage.",
					"Notifications",
					Boolean.FALSE),
			actionBooleen(
					"notifier_rh",
					"Notifier les Ressources Humaines",
					"Envoie une notification aux Ressources Humaines lors du pointage.",
					"Notifications",
					Boolean.FALSE),
			actionMultiListe(
					"notifier_types_pointage",
					"Types de pointage notifiés",
					"Sélectionnez les types d'événements déclenchant une notification.",
					"Notifications",
					List.of("ENTREE", "SORTIE", "DEBUT_PAUSE", "FIN_PAUSE"),
					libelles(
							"ENTREE", "Entrée",
							"SORTIE", "Sortie",
							"DEBUT_PAUSE", "Début pause",
							"FIN_PAUSE", "Fin pause"),
					List.of("ENTREE", "SORTIE")),
			actionBooleen(
					"notifier_uniquement_si_retard",
					"Notifier uniquement en cas de retard",
					"Restreint l'envoi des notifications aux pointages détectés en retard.",
					"Notifications",
					Boolean.FALSE),
			actionListe(
					"canal_notification",
					"Canal de notification",
					"Canal utilisé pour diffuser les alertes de pointage.",
					"Notifications",
					List.of("WEBSOCKET", "BOTH"),
					libelles(
							"WEBSOCKET", "Application uniquement (temps réel)",
							"BOTH", "Application et courriel"),
					"WEBSOCKET")
	);

	public static final List<PresetRegleMetierCatalogue> PRESETS_POINTAGE = List.of(
			new PresetRegleMetierCatalogue(
					"PRESET_PTG_1ERE_DERNIERE_SANS_PAUSE",
					"1ʳᵉ entrée → dernière sortie sans pauses",
					"Désactive le pointage des pauses et calcule la journée entre la première entrée et la dernière sortie.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(),
							actionsMap(
									"pauses_activees", false,
									"mode_calcul_journee", "PREMIERE_ENTREE_DERNIERE_SORTIE")
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_PTG_PAUSE_AUTO_60",
					"Pause automatique 60 min (journée ≥ 6 h)",
					"Désactive les pauses pointées et déduit automatiquement 60 minutes dès 6 h travaillées.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(),
							actionsMap(
									"pauses_activees", false,
									"pause_auto_deduite_minutes", 60,
									"seuil_pause_auto_heures", new BigDecimal("6.0"))
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_PTG_UNIQUE_CADRES",
					"Pointage unique de présence pour les cadres (forfait jours)",
					"Valide la journée dès la première entrée pour les régimes au forfait jours.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(new RegleMetierItem(
									"UNIQUE_CADRES_FORFAIT",
									"Pointage unique forfait jours",
									"Applique le mode présence forfaitaire aux collaborateurs au forfait jours.",
									true,
									new ConditionFeuille("est_forfait_jours", "egal", true),
									actionsMap(
											"mode_calcul_journee", "POINTAGE_UNIQUE_PRESENCE",
											"pauses_activees", false)
							)),
							actionsMap(
									"mode_calcul_journee", "PAIRES_STRICTES",
									"pauses_activees", true)
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_PTG_ALERTE_RETARD",
					"Alerte responsable & RH uniquement en cas de retard",
					"Notifie le responsable et les RH en temps réel sur les entrées en retard.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(new RegleMetierItem(
									"ALERTE_RETARD_ENTREE",
									"Alerte en cas de retard",
									"Déclenche une alerte applicative au responsable et aux RH.",
									true,
									new ConditionFeuille("en_retard", "egal", true),
									actionsMap(
											"notifier_ro", true,
											"notifier_rh", true,
											"notifier_uniquement_si_retard", true,
											"notifier_types_pointage", List.of("ENTREE"),
											"canal_notification", "WEBSOCKET")
							)),
							actionsMap(
									"notifier_ro", false,
									"notifier_rh", false,
									"notifier_uniquement_si_retard", false,
									"canal_notification", "WEBSOCKET")
					)
			)
	);

	// ─── Domaine 3 : REGLES_DOCUMENTS ────────────────────────────────────────

	public static final List<VariableCatalogue> VARIABLES_REGLES_DOCUMENTS = List.of(
			VariableCatalogue.liste("type_document", "Type de document",
					"/internal/referentiel/v1/workflow/catalogue/DOCUMENT/valeurs/type_document"),
			VariableCatalogue.simple("direction", TypeVariable.TEXTE, "Direction"),
			VariableCatalogue.simple("departement", TypeVariable.TEXTE, "Département"),
			VariableCatalogue.simple("service", TypeVariable.TEXTE, "Service")
	);

	public static final List<ActionRegleMetierCatalogue> ACTIONS_REGLES_DOCUMENTS = List.of(
			actionListe(
					"mode_file_traitement",
					"Mode de file de traitement",
					"Politique d'ordonnancement de traitement des demandes de documents.",
					"File d'attente",
					List.of("FIFO_AVEC_DEROGATION", "FIFO_STRICT", "LIBRE"),
					libelles(
							"FIFO_AVEC_DEROGATION", "FIFO avec dérogation motivée",
							"FIFO_STRICT", "FIFO strict (aucune dérogation)",
							"LIBRE", "Mode libre (sans file FIFO)"),
					"FIFO_AVEC_DEROGATION"),
			actionListe(
					"portee_file_fifo",
					"Portée de la file FIFO",
					"Détermine si l'ordre FIFO s'applique globalement ou par type de document.",
					"File d'attente",
					List.of("GLOBALE", "PAR_TYPE_DOCUMENT"),
					libelles(
							"GLOBALE", "Globale (tous documents)",
							"PAR_TYPE_DOCUMENT", "Par type de document"),
					"GLOBALE"),
			actionBooleen(
					"notifier_drh_si_derogation",
					"Alerter la DRH en cas de dérogation FIFO",
					"Envoie une alerte à la DRH lorsqu'un gestionnaire déroge à l'ordre FIFO.",
					"File d'attente",
					Boolean.TRUE),
			actionBooleen(
					"bloquer_doublon_en_cours",
					"Bloquer les demandes en double en cours",
					"Empêche de soumettre une nouvelle demande identique tant qu'une est en cours.",
					"Soumission & Carence",
					Boolean.TRUE),
			actionEntier(
					"delai_carence_jours",
					"Délai de carence entre 2 demandes (jours)",
					"Nombre minimal de jours à respecter entre deux demandes du même type.",
					"Soumission & Carence",
					BigDecimal.ZERO,
					BigDecimal.valueOf(365),
					BigDecimal.ONE,
					0),
			actionEntier(
					"sla_heures",
					"Délai de traitement SLA (heures)",
					"Durée cible de traitement d'une demande de document (optionnel).",
					"Délais (SLA)",
					BigDecimal.ONE,
					BigDecimal.valueOf(720),
					BigDecimal.ONE,
					null)
	);

	public static final List<PresetRegleMetierCatalogue> PRESETS_REGLES_DOCUMENTS = List.of(
			new PresetRegleMetierCatalogue(
					"PRESET_DOC_FIFO_STRICT",
					"File FIFO stricte (aucune dérogation)",
					"Impose le traitement strict dans l'ordre d'arrivée sur une file globale sans dérogation.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(),
							actionsMap(
									"mode_file_traitement", "FIFO_STRICT",
									"portee_file_fifo", "GLOBALE")
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_DOC_LIBRE",
					"Mode libre (sans contrainte FIFO)",
					"Désactive la file FIFO et autorise les demandes simultanées de même type.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(),
							actionsMap(
									"mode_file_traitement", "LIBRE",
									"bloquer_doublon_en_cours", false)
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_DOC_CARENCE_30",
					"Délai de carence 30 jours entre deux demandes",
					"Impose un intervalle minimal de 30 jours entre deux demandes de document.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(),
							actionsMap("delai_carence_jours", 30)
					)
			)
	);

	// ─── Domaine 4 : REGLES_CONGES ───────────────────────────────────────────

	public static final List<VariableCatalogue> VARIABLES_REGLES_CONGES = List.of(
			VariableCatalogue.liste("type_conge", "Type de congé",
					"/internal/referentiel/v1/workflow/catalogue/CONGE/valeurs/type_conge"),
			VariableCatalogue.simple("jours_decomptes", TypeVariable.DECIMAL, "Jours ouvrés décomptés"),
			VariableCatalogue.simple("jours_calendaires", TypeVariable.ENTIER, "Jours calendaires"),
			VariableCatalogue.simple("delai_prevenance_jours", TypeVariable.ENTIER, "Délai de prévenance (jours)"),
			VariableCatalogue.simple("est_demande_retroactive", TypeVariable.BOOLEEN, "Demande rétroactive (date passée)"),
			VariableCatalogue.simple("solde_disponible_avant", TypeVariable.DECIMAL, "Solde disponible avant demande"),
			VariableCatalogue.simple("piece_jointe_fournie", TypeVariable.BOOLEEN, "Pièce jointe fournie"),
			VariableCatalogue.simple("direction", TypeVariable.TEXTE, "Direction"),
			VariableCatalogue.simple("departement", TypeVariable.TEXTE, "Département"),
			VariableCatalogue.simple("service", TypeVariable.TEXTE, "Service")
	);

	public static final List<ActionRegleMetierCatalogue> ACTIONS_REGLES_CONGES = List.of(
			actionEntier(
					"delai_prevenance_jours",
					"Préavis minimum (jours)",
					"Nombre minimal de jours d'avance exigé avant le début du congé.",
					"Préavis & Dates",
					BigDecimal.ZERO,
					BigDecimal.valueOf(180),
					BigDecimal.ONE,
					0),
			actionBooleen(
					"autoriser_demande_retroactive",
					"Autoriser les demandes rétroactives",
					"Autorise le dépôt d'une demande portant sur une date déjà passée.",
					"Préavis & Dates",
					Boolean.TRUE),
			actionEntier(
					"delai_max_retroactif_jours",
					"Limite rétroactive (jours)",
					"Ancienneté maximale autorisée pour une demande rétroactive.",
					"Préavis & Dates",
					BigDecimal.ZERO,
					BigDecimal.valueOf(90),
					BigDecimal.ONE,
					90),
			actionBooleen(
					"piece_jointe_obligatoire",
					"Pièce jointe obligatoire",
					"Exige un justificatif joint lors de la soumission (défaut : selon type de congé).",
					"Justificatifs",
					null),
			actionDecimal(
					"duree_max_consecutifs_jours",
					"Durée maximale par demande (jours)",
					"Plafond de jours décomptés autorisé sur une même demande (optionnel).",
					"Plafonds & Soldes",
					new BigDecimal("0.5"),
					new BigDecimal("365.0"),
					new BigDecimal("0.5"),
					null),
			actionBooleen(
					"autoriser_solde_negatif",
					"Autoriser le solde négatif (découvert)",
					"Autorise un solde négatif après décompte (défaut : selon type de congé).",
					"Plafonds & Soldes",
					null),
			actionDecimal(
					"plafond_solde_negatif_jours",
					"Plafond de découvert autorisé (jours)",
					"Nombre maximal de jours de solde négatif autorisé en cas de découvert.",
					"Plafonds & Soldes",
					new BigDecimal("0.0"),
					new BigDecimal("30.0"),
					new BigDecimal("0.5"),
					new BigDecimal("0.0"))
	);

	public static final List<PresetRegleMetierCatalogue> PRESETS_REGLES_CONGES = List.of(
			new PresetRegleMetierCatalogue(
					"PRESET_CONGE_PREAVIS_7J",
					"Préavis 7 jours pour les congés annuels",
					"Exige 7 jours de préavis et interdit la rétroactivité pour les congés annuels.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(new RegleMetierItem(
									"PREAVIS_7J_ANNUEL",
									"Préavis 7 jours — Congé annuel",
									"Impose 7 jours de préavis et désactive les demandes rétroactives.",
									true,
									new ConditionFeuille("type_conge", "egal", "ANNUEL"),
									actionsMap(
											"delai_prevenance_jours", 7,
											"autoriser_demande_retroactive", false)
							)),
							actionsMap(
									"delai_prevenance_jours", 0,
									"autoriser_demande_retroactive", true)
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_CONGE_PJ_MALADIE",
					"Pièce jointe obligatoire si maladie > 2 jours",
					"Rend le justificatif obligatoire pour tout congé maladie dépassant 2 jours ouvrés.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(new RegleMetierItem(
									"PJ_MALADIE_SUP_2J",
									"Justificatif maladie > 2 jours",
									"Exige une pièce jointe lorsque le congé maladie dépasse 2 jours.",
									true,
									new ConditionEt(List.of(
											new ConditionFeuille("type_conge", "egal", "MALADIE"),
											new ConditionFeuille("jours_decomptes", "sup", 2)
									)),
									actionsMap("piece_jointe_obligatoire", true)
							)),
							Map.of()
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_CONGE_DECOUVERT_3J",
					"Autoriser un découvert jusqu'à -3 jours",
					"Autorise un solde négatif plafonné à 3 jours sur les demandes de congé.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(),
							actionsMap(
									"autoriser_solde_negatif", true,
									"plafond_solde_negatif_jours", new BigDecimal("3.0"))
					)
			)
	);

	// ─── Domaine 5 : REGLES_FORMATIONS ───────────────────────────────────────

	public static final List<VariableCatalogue> VARIABLES_REGLES_FORMATIONS = List.of(
			new VariableCatalogue("origine", TypeVariable.LISTE, "Origine de la demande",
					List.of("RESPONSABLE_OPERATIONNEL", "CHEF_DEPARTEMENT"), null),
			VariableCatalogue.simple("cout_estime", TypeVariable.DECIMAL, "Coût estimé"),
			VariableCatalogue.simple("duree_jours", TypeVariable.ENTIER, "Durée (jours)"),
			VariableCatalogue.simple("nb_formations_annee", TypeVariable.ENTIER, "Nombre de formations sur l'année"),
			VariableCatalogue.simple("budget_cumule_annee", TypeVariable.DECIMAL, "Budget cumulé sur l'année"),
			VariableCatalogue.simple("direction", TypeVariable.TEXTE, "Direction"),
			VariableCatalogue.simple("departement", TypeVariable.TEXTE, "Département"),
			VariableCatalogue.simple("service", TypeVariable.TEXTE, "Service")
	);

	public static final List<ActionRegleMetierCatalogue> ACTIONS_REGLES_FORMATIONS = List.of(
			actionEntier(
					"anciennete_min_mois",
					"Ancienneté minimale requise (mois)",
					"Ancienneté minimale du demandeur pour demander une formation.",
					"Éligibilité",
					BigDecimal.ZERO,
					BigDecimal.valueOf(120),
					BigDecimal.ONE,
					0),
			actionDecimal(
					"plafond_cout_formation",
					"Plafond de coût par formation",
					"Montant maximal autorisé par demande de formation (optionnel).",
					"Budget & Quotas",
					BigDecimal.ZERO,
					BigDecimal.valueOf(1000000),
					BigDecimal.valueOf(100),
					null),
			actionEntier(
					"max_formations_par_an",
					"Nombre max de formations par an",
					"Quota annuel maximal de formations par demandeur (optionnel).",
					"Budget & Quotas",
					BigDecimal.ZERO,
					BigDecimal.valueOf(50),
					BigDecimal.ONE,
					null),
			actionEntier(
					"delai_carence_jours",
					"Délai de carence entre 2 formations (jours)",
					"Intervalle minimal à respecter entre deux demandes de formation.",
					"Budget & Quotas",
					BigDecimal.ZERO,
					BigDecimal.valueOf(365),
					BigDecimal.ONE,
					0),
			actionBooleen(
					"justification_obligatoire",
					"Justification obligatoire (≥ 10 car.)",
					"Exige un motif détaillé d'au moins 10 caractères à la soumission.",
					"Contrôles",
					Boolean.FALSE)
	);

	public static final List<PresetRegleMetierCatalogue> PRESETS_REGLES_FORMATIONS = List.of(
			new PresetRegleMetierCatalogue(
					"PRESET_FORM_ANCIENNETE_6M",
					"Ancienneté minimale 6 mois",
					"Exige au moins 6 mois d'ancienneté pour soumettre une demande de formation.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(),
							actionsMap("anciennete_min_mois", 6)
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_FORM_BUDGET_3000",
					"Plafond de coût à 3 000",
					"Plafonne le coût estimé d'une formation à 3 000.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(),
							actionsMap("plafond_cout_formation", new BigDecimal("3000"))
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_FORM_MAX_2_AN",
					"Maximum 2 formations par an",
					"Limite chaque demandeur à 2 formations par année civile.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(),
							actionsMap("max_formations_par_an", 2)
					)
			)
	);

	// ─── Domaine 6 : REGLES_EVALUATIONS ──────────────────────────────────────

	public static final List<VariableCatalogue> VARIABLES_REGLES_EVALUATIONS = List.of(
			new VariableCatalogue("type_campagne", TypeVariable.LISTE, "Type de campagne",
					List.of("SEMESTRIELLE", "ANNUELLE", "TRIMESTRIELLE"), null),
			VariableCatalogue.simple("famille_metier", TypeVariable.TEXTE, "Famille métier"),
			VariableCatalogue.simple("niveau_seniorite", TypeVariable.TEXTE, "Niveau de séniorité"),
			VariableCatalogue.simple("direction", TypeVariable.TEXTE, "Direction"),
			VariableCatalogue.simple("departement", TypeVariable.TEXTE, "Département"),
			VariableCatalogue.simple("service", TypeVariable.TEXTE, "Service")
	);

	public static final List<ActionRegleMetierCatalogue> ACTIONS_REGLES_EVALUATIONS = List.of(
			actionBooleen(
					"eligible_campagne",
					"Éligible à l'ouverture d'une évaluation",
					"Détermine si le collaborateur est inclus dans la campagne d'évaluation.",
					"Éligibilité campagne",
					Boolean.TRUE),
			actionEntier(
					"anciennete_min_mois",
					"Ancienneté minimale (mois)",
					"Ancienneté minimale requise pour être évalué dans la campagne.",
					"Éligibilité campagne",
					BigDecimal.ZERO,
					BigDecimal.valueOf(60),
					BigDecimal.ONE,
					0),
			actionEntier(
					"seuil_alerte_orange",
					"Seuil d'alerte Orange (étoiles)",
					"Écart minimal en étoiles déclenchant une alerte d'écart Orange.",
					"Alertes d'écart",
					BigDecimal.ONE,
					BigDecimal.valueOf(4),
					BigDecimal.ONE,
					null),
			actionEntier(
					"seuil_alerte_rouge",
					"Seuil d'alerte Rouge (étoiles)",
					"Écart minimal en étoiles déclenchant une alerte d'écart Rouge.",
					"Alertes d'écart",
					BigDecimal.ONE,
					BigDecimal.valueOf(4),
					BigDecimal.ONE,
					null),
			actionBooleen(
					"alerte_urgente_activee",
					"Activer l'alerte Urgente (écart 5 vs 1)",
					"Active le déclenchement d'une alerte Urgente en cas d'écart maximal (5 vs 1).",
					"Alertes d'écart",
					Boolean.TRUE)
	);

	public static final List<PresetRegleMetierCatalogue> PRESETS_REGLES_EVALUATIONS = List.of(
			new PresetRegleMetierCatalogue(
					"PRESET_EVAL_ANCIENNETE_3M",
					"Ancienneté minimale 3 mois",
					"Exige au moins 3 mois d'ancienneté pour être inclus dans une campagne.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(),
							actionsMap("anciennete_min_mois", 3)
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_EVAL_SEUILS_STRICTS",
					"Seuils d'alerte stricts (Orange = 1, Rouge = 2)",
					"Abaisse les seuils d'alerte d'écart à 1 étoile (Orange) et 2 étoiles (Rouge).",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(),
							actionsMap(
									"seuil_alerte_orange", 1,
									"seuil_alerte_rouge", 2)
					)
			),
			new PresetRegleMetierCatalogue(
					"PRESET_EVAL_SANS_URGENTE_TRIM",
					"Désactiver l'alerte Urgente sur les campagnes trimestrielles",
					"Désactive l'alerte Urgente uniquement lorsque le type de campagne est TRIMESTRIELLE.",
					new ReglesMetierDefinition(
							"PREMIERE_CORRESPONDANCE",
							List.of(new RegleMetierItem(
									"SANS_URGENTE_TRIM",
									"Pas d'alerte Urgente en trimestriel",
									"Désactive l'alerte Urgente pour les campagnes trimestrielles.",
									true,
									new ConditionFeuille("type_campagne", "egal", "TRIMESTRIELLE"),
									actionsMap("alerte_urgente_activee", false)
							)),
							actionsMap("alerte_urgente_activee", true)
					)
			)
	);

	// ─── Index internes ──────────────────────────────────────────────────────

	private static final Map<String, List<ActionRegleMetierCatalogue>> ACTIONS_PAR_OBJET;
	private static final Map<String, Map<String, ActionRegleMetierCatalogue>> SPECS_PAR_OBJET;
	private static final Map<String, ActionRegleMetierCatalogue> TOUTES_SPECS_COMPAT;
	private static final Map<String, List<PresetRegleMetierCatalogue>> PRESETS_PAR_OBJET;

	static {
		Map<String, List<ActionRegleMetierCatalogue>> actions = new LinkedHashMap<>();
		actions.put(OBJET_TYPE_TEMPS_TRAVAIL, ACTIONS_TEMPS_TRAVAIL);
		actions.put(OBJET_TYPE_POINTAGE, ACTIONS_POINTAGE);
		actions.put(OBJET_TYPE_REGLES_DOCUMENTS, ACTIONS_REGLES_DOCUMENTS);
		actions.put(OBJET_TYPE_REGLES_CONGES, ACTIONS_REGLES_CONGES);
		actions.put(OBJET_TYPE_REGLES_FORMATIONS, ACTIONS_REGLES_FORMATIONS);
		actions.put(OBJET_TYPE_REGLES_EVALUATIONS, ACTIONS_REGLES_EVALUATIONS);
		ACTIONS_PAR_OBJET = Collections.unmodifiableMap(actions);

		Map<String, Map<String, ActionRegleMetierCatalogue>> specsParObjet = new LinkedHashMap<>();
		Map<String, ActionRegleMetierCatalogue> toutesCompat = new LinkedHashMap<>();
		for (Map.Entry<String, List<ActionRegleMetierCatalogue>> e : actions.entrySet()) {
			Map<String, ActionRegleMetierCatalogue> map = new LinkedHashMap<>();
			for (ActionRegleMetierCatalogue spec : e.getValue()) {
				map.put(spec.code(), spec);
				toutesCompat.putIfAbsent(spec.code(), spec);
			}
			specsParObjet.put(e.getKey(), Collections.unmodifiableMap(map));
		}
		SPECS_PAR_OBJET = Collections.unmodifiableMap(specsParObjet);
		TOUTES_SPECS_COMPAT = Collections.unmodifiableMap(toutesCompat);

		Map<String, List<PresetRegleMetierCatalogue>> presets = new LinkedHashMap<>();
		presets.put(OBJET_TYPE_TEMPS_TRAVAIL, PRESETS_TEMPS_TRAVAIL);
		presets.put(OBJET_TYPE_POINTAGE, PRESETS_POINTAGE);
		presets.put(OBJET_TYPE_REGLES_DOCUMENTS, PRESETS_REGLES_DOCUMENTS);
		presets.put(OBJET_TYPE_REGLES_CONGES, PRESETS_REGLES_CONGES);
		presets.put(OBJET_TYPE_REGLES_FORMATIONS, PRESETS_REGLES_FORMATIONS);
		presets.put(OBJET_TYPE_REGLES_EVALUATIONS, PRESETS_REGLES_EVALUATIONS);
		PRESETS_PAR_OBJET = Collections.unmodifiableMap(presets);
	}

	private CatalogueReglesMetier() {
	}

	public static List<ActionRegleMetierCatalogue> actionsPour(String objetType) {
		if (objetType == null) {
			return List.of();
		}
		return ACTIONS_PAR_OBJET.getOrDefault(objetType, List.of());
	}

	public static Map<String, ActionRegleMetierCatalogue> actionsParCodePour(String objetType) {
		if (objetType == null) {
			return Map.of();
		}
		return SPECS_PAR_OBJET.getOrDefault(objetType, Map.of());
	}

	/** Table consolidée des actions (sans collision de noms) pour l'évaluation rétro-compatible. */
	public static Map<String, ActionRegleMetierCatalogue> specsActionsCompat() {
		return TOUTES_SPECS_COMPAT;
	}

	public static Map<String, List<ActionRegleMetierCatalogue>> toutesActionsParObjet() {
		return ACTIONS_PAR_OBJET;
	}

	public static List<PresetRegleMetierCatalogue> presetsPour(String objetType) {
		if (objetType == null) {
			return List.of();
		}
		return PRESETS_PAR_OBJET.getOrDefault(objetType, List.of());
	}

	public static Map<String, List<PresetRegleMetierCatalogue>> tousPresetsParObjet() {
		return PRESETS_PAR_OBJET;
	}

	public static Map<String, Object> actionsParDefautMap(String objetType) {
		Map<String, Object> defauts = new LinkedHashMap<>();
		for (ActionRegleMetierCatalogue spec : actionsPour(objetType)) {
			if (spec.defaut() != null) {
				defauts.put(spec.code(), spec.defaut());
			}
		}
		return defauts;
	}

	public static ReglesMetierDefinition definitionParDefaut(String objetType) {
		return new ReglesMetierDefinition(
				"PREMIERE_CORRESPONDANCE",
				List.of(),
				actionsParDefautMap(objetType)
		);
	}

	private static ActionRegleMetierCatalogue actionBooleen(
			String code, String libelle, String description, String groupe, Boolean defaut) {
		return new ActionRegleMetierCatalogue(
				code, TypeActionRegle.BOOLEEN, libelle, description, groupe,
				null, null, null, null, null, null, null, defaut);
	}

	private static ActionRegleMetierCatalogue actionEntier(
			String code, String libelle, String description, String groupe,
			BigDecimal min, BigDecimal max, BigDecimal pas, Integer defaut) {
		return new ActionRegleMetierCatalogue(
				code, TypeActionRegle.ENTIER, libelle, description, groupe,
				null, null, null, min, max, pas, null, defaut);
	}

	private static ActionRegleMetierCatalogue actionDecimal(
			String code, String libelle, String description, String groupe,
			BigDecimal min, BigDecimal max, BigDecimal pas, BigDecimal defaut) {
		return new ActionRegleMetierCatalogue(
				code, TypeActionRegle.DECIMAL, libelle, description, groupe,
				null, null, null, min, max, pas, null, defaut);
	}

	private static ActionRegleMetierCatalogue actionTexte(
			String code, String libelle, String description, String groupe,
			Integer maxLongueur, String defaut) {
		return new ActionRegleMetierCatalogue(
				code, TypeActionRegle.TEXTE, libelle, description, groupe,
				null, null, null, null, null, null, maxLongueur, defaut);
	}

	private static ActionRegleMetierCatalogue actionListe(
			String code, String libelle, String description, String groupe,
			List<String> valeurs, Map<String, String> libellesValeurs, String defaut) {
		return new ActionRegleMetierCatalogue(
				code, TypeActionRegle.LISTE, libelle, description, groupe,
				valeurs, libellesValeurs, null, null, null, null, null, defaut);
	}

	private static ActionRegleMetierCatalogue actionMultiListe(
			String code, String libelle, String description, String groupe,
			List<String> valeurs, Map<String, String> libellesValeurs, List<String> defaut) {
		return new ActionRegleMetierCatalogue(
				code, TypeActionRegle.MULTI_LISTE, libelle, description, groupe,
				valeurs, libellesValeurs, null, null, null, null, null, defaut);
	}

	private static Map<String, String> libelles(String... paires) {
		Map<String, String> map = new LinkedHashMap<>();
		for (int i = 0; i < paires.length; i += 2) {
			map.put(paires[i], paires[i + 1]);
		}
		return Collections.unmodifiableMap(map);
	}

	private static Map<String, Object> actionsMap(Object... paires) {
		Map<String, Object> map = new LinkedHashMap<>();
		for (int i = 0; i < paires.length; i += 2) {
			map.put((String) paires[i], paires[i + 1]);
		}
		return Collections.unmodifiableMap(map);
	}
}
