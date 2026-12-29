package com.hr.workflow.definition;

import com.hr.workflow.catalogue.CatalogueReglesMetier;
import com.hr.workflow.catalogue.CatalogueTypesObjet;
import com.hr.workflow.catalogue.CatalogueTypesObjet.NatureTypeObjet;
import com.hr.workflow.catalogue.CatalogueTypesObjet.PresetRegleMetierCatalogue;
import com.hr.workflow.definition.Condition.ConditionEt;
import com.hr.workflow.definition.Condition.ConditionFeuille;
import com.hr.workflow.definition.Condition.ConditionNon;
import com.hr.workflow.definition.DefinitionWorkflow.OptionsWorkflow;
import com.hr.workflow.definition.EtapeDefinition.RelancesDefinition;
import com.hr.workflow.definition.EtapeDefinition.RepliSiVideDefinition;
import com.hr.workflow.definition.EtapeDefinition.TacheParalleleDefinition;
import com.hr.workflow.definition.EtapeDefinition.TransitionDefinition;
import com.hr.workflow.web.WorkflowMetierException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefinitionValidateurTest {

	private final CatalogueTypesObjet catalogue = new CatalogueTypesObjet();
	private final DefinitionCodec codec = new DefinitionCodec();
	private final DefinitionValidateur validateur = new DefinitionValidateur(catalogue, codec);

	private static EtapeDefinition validationRhValide(String code) {
		return new EtapeDefinition(
				code, "Validation RH", "VALIDATION", null,
				new IntervenantsDefinition("ROLE", Map.of("roles", List.of("RH", "ADMIN")), "UN_SEUL"),
				new RepliSiVideDefinition("BLOQUER", null),
				null, null, List.of("APPROUVER", "REFUSER"),
				false, null,
				new DelaiDefinition(2, "JOURS_OUVRES", null),
				new RelancesDefinition(1, null, null),
				new EcheanceDefinition("RIEN", null, null),
				null, new TransitionDefinition("FIN_REFUS"), null);
	}

	@Test
	void ca06_2_demandeurInterditSurValidation_cheminEtCodeExacts() {
		EtapeDefinition etape = new EtapeDefinition(
				"E1", "Validation invalide", "VALIDATION", null,
				new IntervenantsDefinition("DEMANDEUR", Map.of(), "UN_SEUL"),
				new RepliSiVideDefinition("BLOQUER", null),
				null, null, List.of("APPROUVER", "REFUSER"),
				false, null,
				new DelaiDefinition(2, "JOURS_OUVRES", null),
				new RelancesDefinition(1, null, null),
				new EcheanceDefinition("RIEN", null, null),
				null, null, null);
		DefinitionWorkflow def = new DefinitionWorkflow(1, "CONGE", new OptionsWorkflow(false), List.of(etape));

		List<ErreurDefinition> erreurs = validateur.valider(def, "CONGE");
		assertThat(erreurs).anyMatch(e ->
				"etapes[0].intervenants.regle".equals(e.chemin())
						&& "REGLE_INTERDITE_POUR_VALIDATION".equals(e.code()));
	}

	@Test
	void ca06_3_transitionArriereEtTransitionInconnue() {
		EtapeDefinition e1 = validationRhValide("ETAPE_1");
		EtapeDefinition e2 = new EtapeDefinition(
				"ETAPE_2", "Étape 2", "VALIDATION", null,
				new IntervenantsDefinition("ROLE", Map.of("roles", List.of("RH")), "UN_SEUL"),
				new RepliSiVideDefinition("BLOQUER", null),
				null, null, List.of("APPROUVER", "REFUSER"),
				false, null,
				new DelaiDefinition(2, "JOURS_OUVRES", null),
				new RelancesDefinition(1, null, null),
				new EcheanceDefinition("RIEN", null, null),
				new TransitionDefinition("ETAPE_1"),
				new TransitionDefinition("ETAPE_INEXISTANTE"), null);
		DefinitionWorkflow def = new DefinitionWorkflow(1, "CONGE", null, List.of(e1, e2));

		List<ErreurDefinition> erreurs = validateur.valider(def, "CONGE");
		assertThat(erreurs).extracting(ErreurDefinition::code)
				.contains("TRANSITION_ARRIERE", "TRANSITION_INCONNUE");
	}

	@Test
	void ca06_4_congeSansValidationInconditionnelle_validationHumaineObligatoire() {
		EtapeDefinition conditionnelle = new EtapeDefinition(
				"E1", "Validation conditionnelle", "VALIDATION",
				new ConditionFeuille("jours_decomptes", "sup", 5),
				new IntervenantsDefinition("ROLE", Map.of("roles", List.of("RH")), "UN_SEUL"),
				new RepliSiVideDefinition("BLOQUER", null),
				null, null, List.of("APPROUVER", "REFUSER"),
				false, null,
				new DelaiDefinition(2, "JOURS_OUVRES", null),
				new RelancesDefinition(1, null, null),
				new EcheanceDefinition("RIEN", null, null),
				null, null, null);
		DefinitionWorkflow def = new DefinitionWorkflow(1, "CONGE", null, List.of(conditionnelle));

		List<ErreurDefinition> erreurs = validateur.valider(def, "CONGE");
		assertThat(erreurs).extracting(ErreurDefinition::code).contains("VALIDATION_HUMAINE_OBLIGATOIRE");
	}

	@Test
	void ca09_2_variableInconnueOperateurIncompatibleEtValeurIncompatible() {
		Condition c = new ConditionEt(List.of(
				new ConditionFeuille("inconnue", "egal", 1),
				new ConditionFeuille("type_conge", "sup", "ANNUEL"),
				new ConditionFeuille("type_conge", "egal", "code-invalide-min")
		));
		EtapeDefinition e1 = new EtapeDefinition(
				"E1", "Étape 1", "VALIDATION", c,
				new IntervenantsDefinition("ROLE", Map.of("roles", List.of("RH")), "UN_SEUL"),
				new RepliSiVideDefinition("BLOQUER", null),
				null, null, List.of("APPROUVER", "REFUSER"),
				false, null,
				new DelaiDefinition(2, "JOURS_OUVRES", null),
				new RelancesDefinition(1, null, null),
				new EcheanceDefinition("RIEN", null, null),
				null, null, null);
		DefinitionWorkflow def = new DefinitionWorkflow(1, "CONGE", null, List.of(e1, validationRhValide("E2")));

		List<ErreurDefinition> erreurs = validateur.valider(def, "CONGE");
		assertThat(erreurs).extracting(ErreurDefinition::code)
				.contains("VARIABLE_INCONNUE", "OPERATEUR_INCOMPATIBLE", "VALEUR_INCOMPATIBLE");
	}

	@Test
	void ca09_3_conditionProfondeurSuperieureA5_ouPlusDe20Feuilles() {
		Condition profonde = new ConditionNon(new ConditionNon(new ConditionNon(new ConditionNon(new ConditionNon(
				new ConditionFeuille("jours_decomptes", "sup", 1))))));
		EtapeDefinition e1 = new EtapeDefinition(
				"E1", "Étape 1", "VALIDATION", profonde,
				new IntervenantsDefinition("ROLE", Map.of("roles", List.of("RH")), "UN_SEUL"),
				new RepliSiVideDefinition("BLOQUER", null),
				null, null, List.of("APPROUVER", "REFUSER"),
				false, null,
				new DelaiDefinition(2, "JOURS_OUVRES", null),
				new RelancesDefinition(1, null, null),
				new EcheanceDefinition("RIEN", null, null),
				null, null, null);
		DefinitionWorkflow def = new DefinitionWorkflow(1, "CONGE", null, List.of(e1, validationRhValide("E2")));
		assertThat(validateur.valider(def, "CONGE")).extracting(ErreurDefinition::code)
				.contains("CONDITION_TROP_COMPLEXE");
	}

	@Test
	void ca10_7_approbationAutoSurConge_interdite() {
		EtapeDefinition e = new EtapeDefinition(
				"E1", "Étape 1", "VALIDATION", null,
				new IntervenantsDefinition("ROLE", Map.of("roles", List.of("RH")), "UN_SEUL"),
				new RepliSiVideDefinition("BLOQUER", null),
				null, null, List.of("APPROUVER", "REFUSER"),
				false, null,
				new DelaiDefinition(2, "JOURS_OUVRES", null),
				new RelancesDefinition(1, null, null),
				new EcheanceDefinition("APPROUVER_AUTO", null, null),
				null, null, null);
		DefinitionWorkflow def = new DefinitionWorkflow(1, "CONGE", null, List.of(e));
		assertThat(validateur.valider(def, "CONGE")).extracting(ErreurDefinition::code)
				.contains("AUTO_APPROBATION_INTERDITE");
	}

	@Test
	void tousLesAutresCodesDeValidation_9_3_4() {
		EtapeDefinition etapeReservee = validationRhValide("FIN_APPROBATION");
		EtapeDefinition etapeDoublon1 = validationRhValide("DUP_1");
		EtapeDefinition etapeDoublon2 = validationRhValide("DUP_1");
		EtapeDefinition etapeRoleDirection = new EtapeDefinition(
				"BAD_ROLE", "Mauvais rôle", "VALIDATION", null,
				new IntervenantsDefinition("ROLE", Map.of("roles", List.of("DIRECTION")), "UN_SEUL"),
				new RepliSiVideDefinition("BLOQUER", null),
				null, null, List.of("APPROUVER"),
				true, null,
				new DelaiDefinition(800, "HEURES", null),
				null,
				new EcheanceDefinition("EXPIRER", null, null),
				null, null, null);
		EtapeDefinition etapeParalleles = new EtapeDefinition(
				"PARA", "Parallèle", "TACHES_PARALLELES", null,
				null, null,
				List.of(new TacheParalleleDefinition("T1", "Tâche 1",
						new IntervenantsDefinition("COLLABORATEUR", Map.of("collaborateur_id", UUID.randomUUID().toString()), null),
						new RepliSiVideDefinition("BLOQUER", null), true)),
				null, null, false, null,
				null, null,
				new EcheanceDefinition("RIEN", null, null),
				null, null, null);
		EtapeDefinition etapeInfo = new EtapeDefinition(
				"INFO", "Info", "INFORMATION", null,
				null, null, null, List.of("INVALIDE_PUBLIC"),
				null, false, null, null, null, null, null, null, null);
		EtapeDefinition etapeTypeInconnu = new EtapeDefinition(
				"INCONNU", "Inconnu", "AUTRE_TYPE", null,
				null, null, null, null, null, false, null, null, null, null, null, null, null);
		EtapeDefinition etapeRegleInconnue = new EtapeDefinition(
				"BAD_REGLE", "Mauvaise règle", "TACHE", null,
				new IntervenantsDefinition("REGLE_FOO", Map.of(), null),
				new RepliSiVideDefinition("PASSER", null),
				null, null, null, false, null,
				new DelaiDefinition(1, "JOURS_OUVRES", null),
				new RelancesDefinition(1, null, null),
				new EcheanceDefinition("RIEN", null, null),
				null, null, null);

		DefinitionWorkflow def = new DefinitionWorkflow(2, "DOCUMENT", null, List.of(
				etapeReservee, etapeDoublon1, etapeDoublon2, etapeRoleDirection,
				etapeParalleles, etapeInfo, etapeTypeInconnu, etapeRegleInconnue));

		List<ErreurDefinition> erreurs = validateur.valider(def, "CONGE");
		assertThat(erreurs).extracting(ErreurDefinition::code).contains(
				"FORMAT_INCONNU",
				"OBJET_TYPE_DIFFERENT",
				"CODE_RESERVE",
				"CODE_ETAPE_EN_DOUBLE",
				"ROLE_INTERDIT",
				"ACTIONS_INVALIDES",
				"EFFET_NON_DISPONIBLE",
				"DELAI_HORS_BORNES",
				"DELAI_ABSENT",
				"TACHES_PARALLELES_NOMBRE",
				"PUBLIC_INVALIDE",
				"TYPE_ETAPE_INCONNU",
				"REGLE_INCONNUE",
				"ETAPE_SANS_RELANCE"
		);

		// Test avertissement COLLABORATEUR_NOMME + FONCTION forme invalide (D-W3-05)
		EtapeDefinition eCollab = new EtapeDefinition(
				"E_COL", "Collab nommé", "TACHE", null,
				new IntervenantsDefinition("COLLABORATEUR", Map.of("collaborateur_id", UUID.randomUUID().toString()), null),
				new RepliSiVideDefinition("PASSER", null),
				null, null, null, false, null,
				new DelaiDefinition(1, "JOURS_OUVRES", null),
				new RelancesDefinition(1, null, null),
				new EcheanceDefinition("RIEN", null, null),
				null, null, null);
		EtapeDefinition eFunc = new EtapeDefinition(
				"E_FUNC", "Fonction invalide", "TACHE", null,
				new IntervenantsDefinition("FONCTION", Map.of("fonction_code", "bad-code", "portee", "TOUTE_SOCIETE"), null),
				new RepliSiVideDefinition("PASSER", null),
				null, null, null, false, null,
				new DelaiDefinition(1, "JOURS_OUVRES", null),
				new RelancesDefinition(1, null, null),
				new EcheanceDefinition("RIEN", null, null),
				null, null, null);
		List<ErreurDefinition> err2 = validateur.valider(new DefinitionWorkflow(1, "DOCUMENT", null, List.of(eCollab, eFunc)), "DOCUMENT");
		assertThat(err2).extracting(ErreurDefinition::code).contains("COLLABORATEUR_NOMME", "PARAMETRE_REGLE_INVALIDE");
	}

	@Test
	void codec_refuseProprieteInconnue_etCalculeEmpreinteDeterministe() {
		String jsonInconnu = "{\"format\":1,\"objet_type\":\"CONGE\",\"champ_inconnu\":123,\"etapes\":[]}";
		assertThatThrownBy(() -> codec.deserialiser(jsonInconnu))
				.isInstanceOf(WorkflowMetierException.class)
				.extracting("code").isEqualTo("CORPS_INVALIDE");

		DefinitionWorkflow def = new DefinitionWorkflow(1, "CONGE", new OptionsWorkflow(false),
				List.of(validationRhValide("E1")));
		String h1 = codec.calculerEmpreinte(def);
		String h2 = codec.calculerEmpreinte(codec.deserialiser(codec.serialiser(def)));
		assertThat(h1).hasSize(64).isEqualTo(h2);
	}

	@Test
	void plusDe30Etapes_definitionTropGrande() {
		List<EtapeDefinition> etapes = new ArrayList<>();
		for (int i = 1; i <= 31; i++) {
			etapes.add(validationRhValide("ETAPE_" + i));
		}
		DefinitionWorkflow def = new DefinitionWorkflow(1, "CONGE", null, etapes);
		assertThat(validateur.valider(def, "CONGE")).extracting(ErreurDefinition::code)
				.contains("DEFINITION_TROP_GRANDE");
	}

	@Test
	void pointage_notifierRoFalse_etTouteLaSociete_valides() {
		DefinitionWorkflow defFalse = new DefinitionWorkflow(
				1, "POINTAGE", new OptionsWorkflow(false), List.of(),
				NotificationsDynamiquesDefinition.parDefautPointage());
		assertThat(validateur.estValide(validateur.valider(defFalse, "POINTAGE"))).isTrue();

		DefinitionWorkflow defSociete = new DefinitionWorkflow(
				1, "POINTAGE", new OptionsWorkflow(false), List.of(),
				new NotificationsDynamiquesDefinition(true, "TOUTE_LA_SOCIETE", List.of(), List.of("ENTREE", "SORTIE"), "WEBSOCKET"));
		assertThat(validateur.estValide(validateur.valider(defSociete, "POINTAGE"))).isTrue();

		// Vérification round-trip Jackson 3
		DefinitionWorkflow relue = codec.deserialiser(codec.serialiser(defSociete));
		assertThat(relue.notificationsDynamiques()).isEqualTo(defSociete.notificationsDynamiques());
	}

	@Test
	void pointage_sitesSelectionnesSansSite_etTypesPointageVides_etCongeAvecNotif_refuses() {
		DefinitionWorkflow sansSite = new DefinitionWorkflow(
				1, "POINTAGE", new OptionsWorkflow(false), List.of(),
				new NotificationsDynamiquesDefinition(true, "SITES_SELECTIONNES", List.of(), List.of("ENTREE"), "BOTH"));
		assertThat(validateur.valider(sansSite, "POINTAGE"))
				.anyMatch(e -> "notifications_dynamiques.site_ids".equals(e.chemin()) && "SITES_REQUIS".equals(e.code()));

		DefinitionWorkflow sansType = new DefinitionWorkflow(
				1, "POINTAGE", new OptionsWorkflow(false), List.of(),
				new NotificationsDynamiquesDefinition(true, "TOUTE_LA_SOCIETE", List.of(), List.of(), "WEBSOCKET"));
		assertThat(validateur.valider(sansType, "POINTAGE"))
				.anyMatch(e -> "notifications_dynamiques.types_pointage".equals(e.chemin()) && "TYPES_POINTAGE_REQUIS".equals(e.code()));

		DefinitionWorkflow surConge = new DefinitionWorkflow(
				1, "CONGE", new OptionsWorkflow(false), List.of(validationRhValide("E1")),
				NotificationsDynamiquesDefinition.parDefautPointage());
		assertThat(validateur.valider(surConge, "CONGE"))
				.anyMatch(e -> "notifications_dynamiques".equals(e.chemin()) && "CHAMP_NON_APPLICABLE".equals(e.code()));
	}

	@Test
	void tempsTravail_reglesMetierValide_etRoundTripJson() {
		ReglesMetierDefinition rm = new ReglesMetierDefinition(
				"PREMIERE_CORRESPONDANCE",
				List.of(new ReglesMetierDefinition.RegleMetierItem(
						"JF_CADRE", "Forfait 26 jours", "Jours fériés comptabilisés pour les cadres", true,
						new ConditionFeuille("regime_code", "dans", List.of("CADRE_26J")),
						Map.of("comptabiliser_jour_ferie", true, "exporter_jour_ferie_excel", true, "seuil_jour_travaille_heures", "6.5")
				)),
				Map.of("comptabiliser_jour_ferie", false, "exporter_jour_ferie_excel", false, "valeur_cellule_jf_exclu", "VIDE")
		);
		DefinitionWorkflow def = new DefinitionWorkflow(1, "TEMPS_TRAVAIL", new OptionsWorkflow(false), List.of(), null, rm);

		List<ErreurDefinition> erreurs = validateur.valider(def, "TEMPS_TRAVAIL");
		assertThat(validateur.estValide(erreurs)).as("erreurs=%s", erreurs).isTrue();

		// Code de régime avec tiret (ex. CADRE-26J) autorisé
		DefinitionWorkflow defTiret = new DefinitionWorkflow(
				1, "TEMPS_TRAVAIL", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition(
						"PREMIERE_CORRESPONDANCE",
						List.of(new ReglesMetierDefinition.RegleMetierItem(
								"JF_CADRE_TIRET", "Forfait 26 jours tiret", null, true,
								new ConditionFeuille("regime_code", "egal", "CADRE-26J"),
								Map.of("comptabiliser_jour_ferie", true)
						)),
						Map.of()
				)
		);
		assertThat(validateur.estValide(validateur.valider(defTiret, "TEMPS_TRAVAIL"))).isTrue();

		DefinitionWorkflow relue = codec.deserialiser(codec.serialiser(def));
		assertThat(relue.reglesMetier()).isNotNull();
		assertThat(relue.reglesMetier().regles()).hasSize(1);
		assertThat(relue.reglesMetier().regles().get(0).code()).isEqualTo("JF_CADRE");
	}

	@Test
	void tempsTravail_rejeteActionInconnueValeurHorsBornesCodeDoublonEtChampSurConge() {
		ReglesMetierDefinition rm = new ReglesMetierDefinition(
				"MODE_FOO",
				List.of(
						new ReglesMetierDefinition.RegleMetierItem(
								"R_1", "Règle 1", "x".repeat(301), true,
								new ConditionFeuille("demandeur_anciennete_mois", "sup", 12),
								Map.of("action_inconnue", true, "seuil_jour_travaille_heures", 25, "valeur_cellule_jf_exclu", "BAD")
						),
						new ReglesMetierDefinition.RegleMetierItem(
								"R_1", "R", null, true, null, Map.of("observation_excel", "a".repeat(121))
						),
						new ReglesMetierDefinition.RegleMetierItem(
								"bad-code", "Règle sans actions", null, true, null, Map.of()
						)
				),
				Map.of("comptabiliser_jour_ferie", "oui")
		);
		DefinitionWorkflow def = new DefinitionWorkflow(1, "TEMPS_TRAVAIL", new OptionsWorkflow(false), List.of(), null, rm);
		List<ErreurDefinition> erreurs = validateur.valider(def, "TEMPS_TRAVAIL");

		assertThat(erreurs).extracting(ErreurDefinition::code).contains(
				"MODE_EVALUATION_INVALIDE",
				"DESCRIPTION_REGLE_TROP_LONGUE",
				"VARIABLE_INCONNUE",
				"ACTION_INCONNUE",
				"ACTION_VALEUR_INVALIDE",
				"CODE_REGLE_EN_DOUBLE",
				"LIBELLE_REGLE_INVALIDE",
				"CODE_REGLE_INVALIDE",
				"ACTIONS_REGLE_REQUISES"
		);

		DefinitionWorkflow surConge = new DefinitionWorkflow(
				1, "CONGE", new OptionsWorkflow(false), List.of(validationRhValide("E1")),
				null, ReglesMetierDefinition.parDefautTempsTravail());
		assertThat(validateur.valider(surConge, "CONGE"))
				.anyMatch(e -> "regles_metier".equals(e.chemin()) && "CHAMP_NON_APPLICABLE".equals(e.code()));

		DefinitionWorkflow sansRm = new DefinitionWorkflow(
				1, "TEMPS_TRAVAIL", new OptionsWorkflow(false), List.of(), null, null);
		assertThat(validateur.valider(sansRm, "TEMPS_TRAVAIL"))
				.anyMatch(e -> "regles_metier".equals(e.chemin()) && "REGLES_METIER_REQUISES".equals(e.code()));
	}

	@Test
	void tempsTravail_avertissementAucuneRegleEtErreurPlusDe30() {
		DefinitionWorkflow vide = new DefinitionWorkflow(
				1, "TEMPS_TRAVAIL", new OptionsWorkflow(false), List.of(),
				null, new ReglesMetierDefinition("PREMIERE_CORRESPONDANCE", List.of(), Map.of()));
		List<ErreurDefinition> errsVide = validateur.valider(vide, "TEMPS_TRAVAIL");
		assertThat(validateur.estValide(errsVide)).isTrue();
		assertThat(errsVide).anyMatch(e -> "AUCUNE_REGLE_DEFINIE".equals(e.code()));

		List<ReglesMetierDefinition.RegleMetierItem> trop = new ArrayList<>();
		for (int i = 1; i <= 31; i++) {
			trop.add(new ReglesMetierDefinition.RegleMetierItem(
					"REGLE_" + i, "Règle " + i, null, true, null, Map.of("comptabiliser_jour_ferie", true)));
		}
		DefinitionWorkflow defTrop = new DefinitionWorkflow(
				1, "TEMPS_TRAVAIL", new OptionsWorkflow(false), List.of(),
				null, new ReglesMetierDefinition("PREMIERE_CORRESPONDANCE", trop, Map.of()));
		assertThat(validateur.valider(defTrop, "TEMPS_TRAVAIL"))
				.extracting(ErreurDefinition::code).contains("DEFINITION_TROP_GRANDE");
	}

	@Test
	void catalogueBrms_exposeDeuxDomainesComplets_etTousPresetsValides() {
		assertThat(catalogue.findByObjetType("TEMPS_TRAVAIL")).isPresent()
				.get()
				.satisfies(t -> {
					assertThat(t.nature()).isEqualTo(NatureTypeObjet.REGLES_METIER);
					assertThat(t.inclureVariablesCommunes()).isFalse();
					assertThat(t.variables()).hasSize(11);
				});
		assertThat(catalogue.findByObjetType("POINTAGE")).isPresent()
				.get()
				.satisfies(t -> {
					assertThat(t.nature()).isEqualTo(NatureTypeObjet.REGLES_METIER);
					assertThat(t.inclureVariablesCommunes()).isFalse();
					assertThat(t.variables()).hasSize(12);
				});

		assertThat(catalogue.variablesPour("TEMPS_TRAVAIL")).doesNotContainKey("demandeur_est_manager");
		assertThat(catalogue.variablesPour("POINTAGE")).doesNotContainKey("demandeur_est_manager");

		// Vérifier que demandeur_est_manager est rejeté comme VARIABLE_INCONNUE sur POINTAGE
		DefinitionWorkflow pointageVarCommune = new DefinitionWorkflow(
				1, "POINTAGE", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition(
						"PREMIERE_CORRESPONDANCE",
						List.of(new ReglesMetierDefinition.RegleMetierItem(
								"TEST_VAR_COMMUNE", "Variable commune interdite", null, true,
								new ConditionFeuille("demandeur_est_manager", "egal", true),
								Map.of("notifier_ro", true)
						)),
						Map.of()
				));
		assertThat(validateur.valider(pointageVarCommune, "POINTAGE"))
				.anyMatch(e -> "VARIABLE_INCONNUE".equals(e.code())
						&& e.chemin().endsWith("condition.champ"));

		assertThat(catalogue.actionsReglesMetierPour("TEMPS_TRAVAIL")).hasSize(11);
		assertThat(catalogue.actionsReglesMetierPour("POINTAGE")).hasSize(11);
		assertThat(catalogue.presetsReglesMetierPour("TEMPS_TRAVAIL")).hasSize(4);
		assertThat(catalogue.presetsReglesMetierPour("POINTAGE")).hasSize(4);

		for (String domaine : List.of("TEMPS_TRAVAIL", "POINTAGE")) {
			DefinitionWorkflow defParDefaut = new DefinitionWorkflow(
					1, domaine, new OptionsWorkflow(false), List.of(),
					null, CatalogueReglesMetier.definitionParDefaut(domaine));
			List<ErreurDefinition> errDef = validateur.valider(defParDefaut, domaine);
			assertThat(validateur.estValide(errDef)).as("défaut %s : %s", domaine, errDef).isTrue();

			for (PresetRegleMetierCatalogue preset : catalogue.presetsReglesMetierPour(domaine)) {
				DefinitionWorkflow defPreset = new DefinitionWorkflow(
						1, domaine, new OptionsWorkflow(false), List.of(),
						null, preset.definition());
				List<ErreurDefinition> errs = validateur.valider(defPreset, domaine);
				assertThat(validateur.estValide(errs))
						.as("preset %s.%s : %s", domaine, preset.code(), errs)
						.isTrue();
			}
		}

		Map<String, Object> payload = catalogue.construireReponseCatalogue();
		assertThat(payload).containsKeys("actions_regles_metier", "presets_regles_metier");
	}

	@Test
	void pointage_dualSchema_reglesMetierEtLegacy_exclusifsEtObligatoires() {
		// Ni l'un ni l'autre -> REGLES_METIER_REQUISES
		DefinitionWorkflow niUnNiAutre = new DefinitionWorkflow(
				1, "POINTAGE", new OptionsWorkflow(false), List.of(), null, null);
		assertThat(validateur.valider(niUnNiAutre, "POINTAGE"))
				.anyMatch(e -> "REGLES_METIER_REQUISES".equals(e.code()));

		// Les deux ensemble -> CHAMP_NON_APPLICABLE
		DefinitionWorkflow lesDeux = new DefinitionWorkflow(
				1, "POINTAGE", new OptionsWorkflow(false), List.of(),
				NotificationsDynamiquesDefinition.parDefautPointage(),
				CatalogueReglesMetier.definitionParDefaut("POINTAGE"));
		assertThat(validateur.valider(lesDeux, "POINTAGE"))
				.anyMatch(e -> "notifications_dynamiques".equals(e.chemin()) && "CHAMP_NON_APPLICABLE".equals(e.code()));

		// Nouveau format regles_metier avec site_id UUID en minuscules, ENTIER, DECIMAL et MULTI_LISTE
		String siteUuid = UUID.randomUUID().toString().toLowerCase();
		DefinitionWorkflow nouveau = new DefinitionWorkflow(
				1, "POINTAGE", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition(
						"PREMIERE_CORRESPONDANCE",
						List.of(new ReglesMetierDefinition.RegleMetierItem(
								"SITE_CHANTIER", "Chantier extérieur", null, true,
								new ConditionFeuille("site_id", "egal", siteUuid),
								Map.of(
										"pauses_activees", false,
										"pause_auto_deduite_minutes", 60,
										"seuil_pause_auto_heures", "6.5",
										"notifier_types_pointage", List.of("ENTREE", "DEBUT_PAUSE"),
										"canal_notification", "BOTH"
								)
						)),
						CatalogueReglesMetier.actionsParDefautMap("POINTAGE")
				));
		List<ErreurDefinition> errs = validateur.valider(nouveau, "POINTAGE");
		assertThat(validateur.estValide(errs)).as("errs=%s", errs).isTrue();
	}

	@Test
	void pointage_valideEntierMultiListeEtBornesGeneriques() {
		DefinitionWorkflow invalide = new DefinitionWorkflow(
				1, "POINTAGE", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition(
						"PREMIERE_CORRESPONDANCE",
						List.of(new ReglesMetierDefinition.RegleMetierItem(
								"BAD_ACTIONS", "Actions invalides", null, true,
								new ConditionFeuille("site_id", "dans", List.of("pas-un-uuid!!")),
								Map.of(
										"pause_auto_deduite_minutes", 999,
										"delai_grace_retard_minutes", 12.5,
										"duree_journee_forfaitaire_heures", 0.1,
										"notifier_types_pointage", List.of("ENTREE", "INVALIDE")
								)
						)),
						Map.of("notifier_types_pointage", "ENTREE")
				));
		List<ErreurDefinition> errs = validateur.valider(invalide, "POINTAGE");
		assertThat(errs).anyMatch(e -> e.chemin().endsWith("condition.valeur") && "VALEUR_INCOMPATIBLE".equals(e.code()));
		assertThat(errs).anyMatch(e -> e.chemin().endsWith("pause_auto_deduite_minutes") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errs).anyMatch(e -> e.chemin().endsWith("delai_grace_retard_minutes") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errs).anyMatch(e -> e.chemin().endsWith("duree_journee_forfaitaire_heures") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errs).anyMatch(e -> e.chemin().endsWith("regles[0].actions.notifier_types_pointage") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errs).anyMatch(e -> e.chemin().endsWith("actions_par_defaut.notifier_types_pointage") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
	}

	@Test
	void catalogueBrms_exposeReglesDocumentsEtReglesConges_avecVariablesCommunesEtPresetsValides() {
		assertThat(catalogue.findByObjetType("REGLES_DOCUMENTS")).isPresent()
				.get()
				.satisfies(t -> {
					assertThat(t.libelle()).isEqualTo("Documents administratifs");
					assertThat(t.serviceProprietaire()).isEqualTo("svc-referentiel-rh");
					assertThat(t.nature()).isEqualTo(NatureTypeObjet.REGLES_METIER);
					assertThat(t.inclureVariablesCommunes()).isTrue();
					assertThat(t.effets()).isEmpty();
					assertThat(t.variables()).hasSize(4);
				});
		assertThat(catalogue.findByObjetType("REGLES_CONGES")).isPresent()
				.get()
				.satisfies(t -> {
					assertThat(t.libelle()).isEqualTo("Congés & Absences");
					assertThat(t.serviceProprietaire()).isEqualTo("svc-referentiel-rh");
					assertThat(t.nature()).isEqualTo(NatureTypeObjet.REGLES_METIER);
					assertThat(t.inclureVariablesCommunes()).isTrue();
					assertThat(t.effets()).isEmpty();
					assertThat(t.variables()).hasSize(10);
				});

		assertThat(catalogue.variablesPour("REGLES_DOCUMENTS")).containsKey("demandeur_est_manager");
		assertThat(catalogue.variablesPour("REGLES_CONGES")).containsKey("demandeur_est_manager");
		assertThat(catalogue.variablesPour("REGLES_DOCUMENTS").get("demandeur_profil_acces").valeurs())
				.containsExactly("COLLABORATEUR", "RO", "RESPONSABLE", "RH", "DIRECTION", "ADMIN");
		assertThat(catalogue.variablesPour("REGLES_CONGES").get("demandeur_type_noeud").valeurs())
				.containsExactly("DIRECTION_GENERALE", "DIRECTION", "DEPARTEMENT", "SERVICE");
		assertThat(catalogue.actionsReglesMetierPour("REGLES_DOCUMENTS")).hasSize(6);
		assertThat(catalogue.actionsReglesMetierPour("REGLES_CONGES")).hasSize(7);
		assertThat(catalogue.presetsReglesMetierPour("REGLES_DOCUMENTS")).hasSize(3);
		assertThat(catalogue.presetsReglesMetierPour("REGLES_CONGES")).hasSize(3);

		for (String domaine : List.of("REGLES_DOCUMENTS", "REGLES_CONGES")) {
			DefinitionWorkflow defParDefaut = new DefinitionWorkflow(
					1, domaine, new OptionsWorkflow(false), List.of(),
					null, CatalogueReglesMetier.definitionParDefaut(domaine));
			List<ErreurDefinition> errDef = validateur.valider(defParDefaut, domaine);
			assertThat(validateur.estValide(errDef)).as("défaut %s : %s", domaine, errDef).isTrue();

			for (PresetRegleMetierCatalogue preset : catalogue.presetsReglesMetierPour(domaine)) {
				DefinitionWorkflow defPreset = new DefinitionWorkflow(
						1, domaine, new OptionsWorkflow(false), List.of(),
						null, preset.definition());
				List<ErreurDefinition> errs = validateur.valider(defPreset, domaine);
				assertThat(validateur.estValide(errs))
						.as("preset %s.%s : %s", domaine, preset.code(), errs)
						.isTrue();
			}
		}

		// Variable commune acceptée sur REGLES_DOCUMENTS et REGLES_CONGES
		DefinitionWorkflow docVarCommune = new DefinitionWorkflow(
				1, "REGLES_DOCUMENTS", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition(
						"PREMIERE_CORRESPONDANCE",
						List.of(new ReglesMetierDefinition.RegleMetierItem(
								"DOC_MANAGER_LIBRE", "Managers en mode libre", null, true,
								new ConditionFeuille("demandeur_est_manager", "egal", true),
								Map.of("mode_file_traitement", "LIBRE", "sla_heures", 24)
						)),
						CatalogueReglesMetier.actionsParDefautMap("REGLES_DOCUMENTS")
				));
		assertThat(validateur.estValide(validateur.valider(docVarCommune, "REGLES_DOCUMENTS"))).isTrue();

		// Bornes et valeurs invalides sur REGLES_DOCUMENTS et REGLES_CONGES
		DefinitionWorkflow docInvalide = new DefinitionWorkflow(
				1, "REGLES_DOCUMENTS", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition(
						"PREMIERE_CORRESPONDANCE",
						List.of(new ReglesMetierDefinition.RegleMetierItem(
								"DOC_BAD", "Doc invalide", null, true, null,
								Map.of("mode_file_traitement", "INCONNU", "delai_carence_jours", 400, "sla_heures", 0)
						)),
						Map.of()
				));
		List<ErreurDefinition> errsDoc = validateur.valider(docInvalide, "REGLES_DOCUMENTS");
		assertThat(errsDoc).anyMatch(e -> e.chemin().endsWith("mode_file_traitement") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errsDoc).anyMatch(e -> e.chemin().endsWith("delai_carence_jours") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errsDoc).anyMatch(e -> e.chemin().endsWith("sla_heures") && "ACTION_VALEUR_INVALIDE".equals(e.code()));

		DefinitionWorkflow congeInvalide = new DefinitionWorkflow(
				1, "REGLES_CONGES", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition(
						"PREMIERE_CORRESPONDANCE",
						List.of(new ReglesMetierDefinition.RegleMetierItem(
								"CONGE_BAD", "Congé invalide", null, true, null,
								Map.of("delai_prevenance_jours", 181, "delai_max_retroactif_jours", 91,
										"duree_max_consecutifs_jours", 0.2, "plafond_solde_negatif_jours", 35.0)
						)),
						Map.of()
				));
		List<ErreurDefinition> errsConge = validateur.valider(congeInvalide, "REGLES_CONGES");
		assertThat(errsConge).anyMatch(e -> e.chemin().endsWith("delai_prevenance_jours") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errsConge).anyMatch(e -> e.chemin().endsWith("delai_max_retroactif_jours") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errsConge).anyMatch(e -> e.chemin().endsWith("duree_max_consecutifs_jours") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errsConge).anyMatch(e -> e.chemin().endsWith("plafond_solde_negatif_jours") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
	}

	@Test
	void catalogueBrms_exposeReglesFormationsEtReglesEvaluations_avecVariablesCommunesEtPresetsValides() {
		assertThat(catalogue.findByObjetType("REGLES_FORMATIONS")).isPresent()
				.get()
				.satisfies(t -> {
					assertThat(t.libelle()).isEqualTo("Formations");
					assertThat(t.serviceProprietaire()).isEqualTo("svc-referentiel-rh");
					assertThat(t.nature()).isEqualTo(NatureTypeObjet.REGLES_METIER);
					assertThat(t.inclureVariablesCommunes()).isTrue();
					assertThat(t.effets()).isEmpty();
					assertThat(t.variables()).hasSize(8);
				});
		assertThat(catalogue.findByObjetType("REGLES_EVALUATIONS")).isPresent()
				.get()
				.satisfies(t -> {
					assertThat(t.libelle()).isEqualTo("Évaluations");
					assertThat(t.serviceProprietaire()).isEqualTo("svc-evaluation");
					assertThat(t.nature()).isEqualTo(NatureTypeObjet.REGLES_METIER);
					assertThat(t.inclureVariablesCommunes()).isTrue();
					assertThat(t.effets()).isEmpty();
					assertThat(t.variables()).hasSize(6);
				});

		assertThat(catalogue.variablesPour("REGLES_FORMATIONS")).containsKey("demandeur_anciennete_mois");
		assertThat(catalogue.variablesPour("REGLES_FORMATIONS").get("origine").valeurs())
				.containsExactly("RESPONSABLE_OPERATIONNEL", "CHEF_DEPARTEMENT");
		assertThat(catalogue.variablesPour("REGLES_EVALUATIONS")).containsKey("demandeur_est_manager");
		assertThat(catalogue.actionsReglesMetierPour("REGLES_FORMATIONS")).hasSize(5);
		assertThat(catalogue.actionsReglesMetierPour("REGLES_EVALUATIONS")).hasSize(5);
		assertThat(catalogue.presetsReglesMetierPour("REGLES_FORMATIONS")).hasSize(3);
		assertThat(catalogue.presetsReglesMetierPour("REGLES_EVALUATIONS")).hasSize(3);

		for (String domaine : List.of("REGLES_FORMATIONS", "REGLES_EVALUATIONS")) {
			DefinitionWorkflow defParDefaut = new DefinitionWorkflow(
					1, domaine, new OptionsWorkflow(false), List.of(),
					null, CatalogueReglesMetier.definitionParDefaut(domaine));
			List<ErreurDefinition> errDef = validateur.valider(defParDefaut, domaine);
			assertThat(validateur.estValide(errDef)).as("défaut %s : %s", domaine, errDef).isTrue();

			for (PresetRegleMetierCatalogue preset : catalogue.presetsReglesMetierPour(domaine)) {
				DefinitionWorkflow defPreset = new DefinitionWorkflow(
						1, domaine, new OptionsWorkflow(false), List.of(),
						null, preset.definition());
				List<ErreurDefinition> errs = validateur.valider(defPreset, domaine);
				assertThat(validateur.estValide(errs))
						.as("preset %s.%s : %s", domaine, preset.code(), errs)
						.isTrue();
			}
		}

		// Bornes invalides sur REGLES_FORMATIONS et REGLES_EVALUATIONS
		DefinitionWorkflow formInvalide = new DefinitionWorkflow(
				1, "REGLES_FORMATIONS", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition(
						"PREMIERE_CORRESPONDANCE",
						List.of(new ReglesMetierDefinition.RegleMetierItem(
								"FORM_BAD", "Formation invalide", null, true, null,
								Map.of("anciennete_min_mois", 121, "max_formations_par_an", 51, "delai_carence_jours", 366)
						)),
						Map.of()
				));
		List<ErreurDefinition> errsForm = validateur.valider(formInvalide, "REGLES_FORMATIONS");
		assertThat(errsForm).anyMatch(e -> e.chemin().endsWith("anciennete_min_mois") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errsForm).anyMatch(e -> e.chemin().endsWith("max_formations_par_an") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errsForm).anyMatch(e -> e.chemin().endsWith("delai_carence_jours") && "ACTION_VALEUR_INVALIDE".equals(e.code()));

		DefinitionWorkflow evalInvalide = new DefinitionWorkflow(
				1, "REGLES_EVALUATIONS", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition(
						"PREMIERE_CORRESPONDANCE",
						List.of(new ReglesMetierDefinition.RegleMetierItem(
								"EVAL_BAD", "Éval invalide", null, true, null,
								Map.of("anciennete_min_mois", 61, "seuil_alerte_orange", 5, "seuil_alerte_rouge", 0)
						)),
						Map.of()
				));
		List<ErreurDefinition> errsEval = validateur.valider(evalInvalide, "REGLES_EVALUATIONS");
		assertThat(errsEval).anyMatch(e -> e.chemin().endsWith("anciennete_min_mois") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errsEval).anyMatch(e -> e.chemin().endsWith("seuil_alerte_orange") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
		assertThat(errsEval).anyMatch(e -> e.chemin().endsWith("seuil_alerte_rouge") && "ACTION_VALEUR_INVALIDE".equals(e.code()));
	}
}
