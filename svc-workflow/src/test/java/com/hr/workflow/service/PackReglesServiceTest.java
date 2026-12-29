package com.hr.workflow.service;

import com.hr.workflow.catalogue.CatalogueReglesMetier;
import com.hr.workflow.catalogue.CatalogueTypesObjet;
import com.hr.workflow.definition.Condition.ConditionFeuille;
import com.hr.workflow.definition.DefinitionCodec;
import com.hr.workflow.definition.DefinitionValidateur;
import com.hr.workflow.definition.DefinitionWorkflow;
import com.hr.workflow.definition.DefinitionWorkflow.OptionsWorkflow;
import com.hr.workflow.definition.ReglesMetierDefinition;
import com.hr.workflow.definition.ReglesMetierDefinition.RegleMetierItem;
import com.hr.workflow.domain.ActionJournalModele;
import com.hr.workflow.domain.StatutVersion;
import com.hr.workflow.dto.AdminWorkflowDtos.ImportPackResponse;
import com.hr.workflow.dto.AdminWorkflowDtos.ImporterPackRequest;
import com.hr.workflow.dto.AdminWorkflowDtos.ModelePackDto;
import com.hr.workflow.dto.AdminWorkflowDtos.PackReglesDto;
import com.hr.workflow.entity.WfJournalModele;
import com.hr.workflow.entity.WfModele;
import com.hr.workflow.entity.WfModeleVersion;
import com.hr.workflow.repository.WfJournalModeleRepository;
import com.hr.workflow.repository.WfModeleRepository;
import com.hr.workflow.repository.WfModeleVersionRepository;
import com.hr.workflow.web.WorkflowMetierException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PackReglesServiceTest {

	@Mock private WfModeleRepository modeleRepository;
	@Mock private WfModeleVersionRepository versionRepository;
	@Mock private WfJournalModeleRepository journalRepository;

	private final CatalogueTypesObjet catalogue = new CatalogueTypesObjet();
	private final DefinitionCodec codec = new DefinitionCodec();
	private final DefinitionValidateur validateur = new DefinitionValidateur(catalogue, codec);
	private final Clock clock = Clock.fixed(Instant.parse("2026-12-29T10:00:00Z"), ZoneOffset.UTC);
	private final JsonMapper jsonMapper = JsonMapper.builder().build();

	private PackReglesService service;

	@BeforeEach
	void setUp() {
		service = new PackReglesService(
				modeleRepository, versionRepository, journalRepository,
				catalogue, codec, validateur, clock);
		lenient().when(journalRepository.save(any(WfJournalModele.class))).thenAnswer(inv -> inv.getArgument(0));
	}

	private DefinitionWorkflow defFormations() {
		ReglesMetierDefinition rm = new ReglesMetierDefinition(
				"PREMIERE_CORRESPONDANCE",
				List.of(new RegleMetierItem(
						"PLAFOND_RO", "Plafond RO", "Plafond standard", true,
						new ConditionFeuille("origine", "egal", "RESPONSABLE_OPERATIONNEL"),
						Map.of("plafond_cout_formation", new BigDecimal("3000"), "max_formations_par_an", 2)
				)),
				Map.of("anciennete_min_mois", 6, "justification_obligatoire", false)
		);
		return new DefinitionWorkflow(1, "REGLES_FORMATIONS", new OptionsWorkflow(false), List.of(), null, rm);
	}

	private DefinitionWorkflow defEvaluations() {
		ReglesMetierDefinition rm = CatalogueReglesMetier.PRESETS_REGLES_EVALUATIONS.get(2).definition();
		return new DefinitionWorkflow(1, "REGLES_EVALUATIONS", new OptionsWorkflow(false), List.of(), null, rm);
	}

	@Test
	void exportPuisImport_allerRetourJson_creeBrouillonsSansAutoPublication() {
		UUID idForm = UUID.randomUUID();
		WfModele mForm = new WfModele();
		mForm.setId(idForm);
		mForm.setCode("REG_FORM_STD");
		mForm.setLibelle("Règles formations standard");
		mForm.setDescription("Politique formations");
		mForm.setObjetType("REGLES_FORMATIONS");
		mForm.setActif(true);

		WfModeleVersion vForm = new WfModeleVersion();
		vForm.setId(UUID.randomUUID());
		vForm.setModele(mForm);
		vForm.setNumero(2);
		vForm.setStatut(StatutVersion.PUBLIEE);
		vForm.setDefinition(codec.serialiser(defFormations()));

		UUID idEval = UUID.randomUUID();
		WfModele mEval = new WfModele();
		mEval.setId(idEval);
		mEval.setCode("REG_EVAL_STD");
		mEval.setLibelle("Règles évaluations standard");
		mEval.setObjetType("REGLES_EVALUATIONS");
		mEval.setActif(true);

		WfModeleVersion vEval = new WfModeleVersion();
		vEval.setId(UUID.randomUUID());
		vEval.setModele(mEval);
		vEval.setNumero(1);
		vEval.setStatut(StatutVersion.BROUILLON);
		vEval.setDefinition(codec.serialiser(defEvaluations()));

		WfModele mConge = new WfModele();
		mConge.setId(UUID.randomUUID());
		mConge.setCode("M01_CONGE");
		mConge.setObjetType("CONGE");
		mConge.setActif(true);

		when(modeleRepository.findAll()).thenReturn(List.of(mForm, mEval, mConge));
		when(versionRepository.findByModeleIdAndStatut(idForm, StatutVersion.PUBLIEE)).thenReturn(Optional.of(vForm));
		when(versionRepository.findByModeleIdAndStatut(idEval, StatutVersion.PUBLIEE)).thenReturn(Optional.empty());
		when(versionRepository.findByModeleIdAndStatut(idEval, StatutVersion.BROUILLON)).thenReturn(Optional.of(vEval));

		PackReglesDto pack = service.exporter(null);

		assertThat(pack.formatPack()).isEqualTo(1);
		assertThat(pack.nbModeles()).isEqualTo(2);
		assertThat(pack.sha256()).hasSize(64).matches("^[0-9a-f]{64}$");
		// Tri canonique : REGLES_EVALUATIONS avant REGLES_FORMATIONS
		assertThat(pack.modeles()).extracting(ModelePackDto::objetType)
				.containsExactly("REGLES_EVALUATIONS", "REGLES_FORMATIONS");
		assertThat(pack.modeles().get(0).statutVersionSource()).isEqualTo("BROUILLON");
		assertThat(pack.modeles().get(1).statutVersionSource()).isEqualTo("PUBLIEE");

		// Vérification filtrage par objet_types
		PackReglesDto filtre = service.exporter(List.of("REGLES_FORMATIONS"));
		assertThat(filtre.nbModeles()).isEqualTo(1);
		assertThat(filtre.modeles().get(0).objetType()).isEqualTo("REGLES_FORMATIONS");

		// Aller-retour JSON complet (comme sur un second environnement vide)
		String json = jsonMapper.writeValueAsString(pack);
		PackReglesDto relu = jsonMapper.readValue(json, PackReglesDto.class);
		ImporterPackRequest importReq = new ImporterPackRequest(relu.formatPack(), relu.sha256(), relu.modeles());

		when(modeleRepository.findByCode(any())).thenReturn(Optional.empty());
		when(modeleRepository.findActifParObjetTypeEtSousType(any(), any())).thenReturn(Optional.empty());
		when(modeleRepository.saveAndFlush(any(WfModele.class))).thenAnswer(inv -> {
			WfModele m = inv.getArgument(0);
			if (m.getId() == null) m.setId(UUID.randomUUID());
			return m;
		});
		when(versionRepository.saveAndFlush(any(WfModeleVersion.class))).thenAnswer(inv -> {
			WfModeleVersion v = inv.getArgument(0);
			if (v.getId() == null) v.setId(UUID.randomUUID());
			return v;
		});

		UUID auteurId = UUID.randomUUID();
		ImportPackResponse rep = service.importer(importReq, auteurId, "Admin Test");

		assertThat(rep.importes()).isEqualTo(2);
		assertThat(rep.crees()).isEqualTo(2);
		assertThat(rep.brouillonsMisAJour()).isZero();
		assertThat(rep.details()).allSatisfy(d -> {
			assertThat(d.action()).isEqualTo("CREE");
			assertThat(d.numeroVersion()).isEqualTo(1);
			assertThat(d.libelle()).isNotBlank();
		});

		// Vérifie qu'aucune version n'est auto-publiée : uniquement BROUILLON
		ArgumentCaptor<WfModeleVersion> versionCaptor = ArgumentCaptor.forClass(WfModeleVersion.class);
		verify(versionRepository, times(2)).saveAndFlush(versionCaptor.capture());
		assertThat(versionCaptor.getAllValues()).allSatisfy(v -> {
			assertThat(v.getStatut()).isEqualTo(StatutVersion.BROUILLON);
			assertThat(v.getPublieLe()).isNull();
		});
		verify(journalRepository, times(2)).save(any(WfJournalModele.class));
	}

	@Test
	void importer_rejetPackCorrompu_siUnCaractereAltere() {
		ModelePackDto item = new ModelePackDto(
				"REG_FORM_STD", "Règles formations", null, "REGLES_FORMATIONS", 1, "PUBLIEE", defFormations());
		String sha = service.calculerSha256(List.of(item));

		// Altère 1 seul caractère du libellé
		ModelePackDto altere = new ModelePackDto(
				"REG_FORM_STD", "Règles formationS", null, "REGLES_FORMATIONS", 1, "PUBLIEE", defFormations());
		ImporterPackRequest req = new ImporterPackRequest(1, sha, List.of(altere));

		assertThatThrownBy(() -> service.importer(req, UUID.randomUUID(), "Admin"))
				.isInstanceOf(WorkflowMetierException.class)
				.hasFieldOrPropertyWithValue("httpStatus", 400)
				.hasFieldOrPropertyWithValue("code", "PACK_CORROMPU")
				.hasMessage("L'empreinte SHA-256 du pack de règles est invalide ou altérée.");

		verify(modeleRepository, never()).saveAndFlush(any());
		verify(versionRepository, never()).saveAndFlush(any());
	}

	@Test
	void importer_rejetAtomique422_siUnModeleInvalide_aucuneEcriture() {
		ModelePackDto valide = new ModelePackDto(
				"REG_FORM_OK", "Formations OK", null, "REGLES_FORMATIONS", 1, "PUBLIEE", defFormations());
		DefinitionWorkflow evalInvalide = new DefinitionWorkflow(
				1, "REGLES_EVALUATIONS", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition("PREMIERE_CORRESPONDANCE", List.of(),
						Map.of("seuil_alerte_orange", 9)) // hors borne 1..4
		);
		ModelePackDto invalide = new ModelePackDto(
				"code_minuscule", "Éval KO", null, "REGLES_EVALUATIONS", 1, "PUBLIEE", evalInvalide);

		List<ModelePackDto> modeles = List.of(valide, invalide);
		String sha = service.calculerSha256(modeles);
		ImporterPackRequest req = new ImporterPackRequest(1, sha, modeles);

		when(modeleRepository.findByCode("REG_FORM_OK")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.importer(req, UUID.randomUUID(), "Admin"))
				.isInstanceOf(WorkflowMetierException.class)
				.satisfies(ex -> {
					WorkflowMetierException wme = (WorkflowMetierException) ex;
					assertThat(wme.getHttpStatus()).isEqualTo(422);
					assertThat(wme.getCode()).isEqualTo("PACK_INVALIDE");
					assertThat(wme.getErreurs()).isNotEmpty();
					assertThat(wme.getErreurs()).anyMatch(e -> "CODE_MODELE_INVALIDE".equals(e.code()));
				});

		verify(modeleRepository, never()).saveAndFlush(any());
		verify(versionRepository, never()).saveAndFlush(any());
		verify(journalRepository, never()).save(any());
	}

	@Test
	void importer_metAJourBrouillonExistant_etCreeBrouillonSiSeulementPubliee() {
		// Cas 1 : modèle existant avec un BROUILLON -> mis à jour
		UUID idForm = UUID.randomUUID();
		WfModele mForm = new WfModele();
		mForm.setId(idForm);
		mForm.setCode("REG_FORM_EX");
		mForm.setLibelle("Formations existant");
		mForm.setObjetType("REGLES_FORMATIONS");
		mForm.setActif(true);

		WfModeleVersion brouillonForm = new WfModeleVersion();
		brouillonForm.setId(UUID.randomUUID());
		brouillonForm.setModele(mForm);
		brouillonForm.setNumero(3);
		brouillonForm.setStatut(StatutVersion.BROUILLON);
		brouillonForm.setEmpreinte("ancienne");

		// Cas 2 : modèle existant avec seulement une PUBLIEE -> crée un nouveau BROUILLON v3
		UUID idEval = UUID.randomUUID();
		WfModele mEval = new WfModele();
		mEval.setId(idEval);
		mEval.setCode("REG_EVAL_EX");
		mEval.setLibelle("Évaluations existant");
		mEval.setObjetType("REGLES_EVALUATIONS");
		mEval.setActif(true);

		WfModeleVersion publieeEval = new WfModeleVersion();
		publieeEval.setId(UUID.randomUUID());
		publieeEval.setModele(mEval);
		publieeEval.setNumero(2);
		publieeEval.setStatut(StatutVersion.PUBLIEE);

		ModelePackDto itemForm = new ModelePackDto(
				"REG_FORM_EX", "Formations maj", null, "REGLES_FORMATIONS", 1, "PUBLIEE", defFormations());
		ModelePackDto itemEval = new ModelePackDto(
				"REG_EVAL_EX", "Évaluations maj", null, "REGLES_EVALUATIONS", 1, "PUBLIEE", defEvaluations());
		List<ModelePackDto> modeles = List.of(itemForm, itemEval);
		String sha = service.calculerSha256(modeles);

		when(modeleRepository.findByCode("REG_FORM_EX")).thenReturn(Optional.of(mForm));
		when(modeleRepository.findByCode("REG_EVAL_EX")).thenReturn(Optional.of(mEval));
		when(modeleRepository.findActifParObjetTypeEtSousType("REGLES_FORMATIONS", null)).thenReturn(Optional.of(mForm));
		when(modeleRepository.findActifParObjetTypeEtSousType("REGLES_EVALUATIONS", null)).thenReturn(Optional.of(mEval));

		when(versionRepository.findByModeleIdAndStatut(idForm, StatutVersion.BROUILLON))
				.thenReturn(Optional.of(brouillonForm));
		when(versionRepository.findByModeleIdAndStatut(idEval, StatutVersion.BROUILLON))
				.thenReturn(Optional.empty());
		when(versionRepository.findTopByModeleIdOrderByNumeroDesc(idEval))
				.thenReturn(Optional.of(publieeEval));
		when(versionRepository.saveAndFlush(any(WfModeleVersion.class))).thenAnswer(inv -> {
			WfModeleVersion v = inv.getArgument(0);
			if (v.getId() == null) v.setId(UUID.randomUUID());
			return v;
		});

		ImportPackResponse rep = service.importer(new ImporterPackRequest(1, sha, modeles), UUID.randomUUID(), "Admin");

		assertThat(rep.importes()).isEqualTo(2);
		assertThat(rep.crees()).isZero();
		assertThat(rep.brouillonsMisAJour()).isEqualTo(2);
		assertThat(rep.details()).extracting(d -> d.objetType() + ":" + d.action() + ":v" + d.numeroVersion())
				.containsExactly("REGLES_EVALUATIONS:BROUILLON_CREE:v3", "REGLES_FORMATIONS:BROUILLON_MIS_A_JOUR:v3");

		// Journalisation tracée
		ArgumentCaptor<WfJournalModele> jCap = ArgumentCaptor.forClass(WfJournalModele.class);
		verify(journalRepository, times(2)).save(jCap.capture());
		assertThat(jCap.getAllValues()).extracting(WfJournalModele::getAction)
				.containsExactly(ActionJournalModele.CREATION, ActionJournalModele.MODIFICATION);
		// Met à jour la date de modification sur les modèles existants (M3)
		assertThat(mForm.getModifieLe()).isEqualTo(clock.instant());
		assertThat(mEval.getModifieLe()).isEqualTo(clock.instant());
		// Libellés présents dans details (B2)
		assertThat(rep.details()).extracting(d -> d.libelle())
				.containsExactly("Évaluations existant", "Formations existant");
		// Ne touche jamais à la version publiée
		assertThat(publieeEval.getStatut()).isEqualTo(StatutVersion.PUBLIEE);
	}

	@Test
	void exportPuisImport_normaliseNombresDecimaux6_0Et0_0EnEntiersSansErreurSha256() {
		UUID idModele = UUID.randomUUID();
		WfModele modele = new WfModele();
		modele.setId(idModele);
		modele.setCode("REG_FORM_DEC");
		modele.setLibelle("Règles formations décimaux");
		modele.setObjetType("REGLES_FORMATIONS");
		modele.setActif(true);

		DefinitionWorkflow def = new DefinitionWorkflow(
				1, "REGLES_FORMATIONS", new OptionsWorkflow(false), List.of(), null,
				new ReglesMetierDefinition(
						"PREMIERE_CORRESPONDANCE",
						List.of(),
						Map.of("anciennete_min_mois", new BigDecimal("6.0"), "delai_carence_jours", new BigDecimal("0.0"))
				)
		);
		WfModeleVersion version = new WfModeleVersion();
		version.setId(UUID.randomUUID());
		version.setModele(modele);
		version.setNumero(1);
		version.setStatut(StatutVersion.PUBLIEE);
		version.setDefinition(codec.serialiser(def));

		when(modeleRepository.findAll()).thenReturn(List.of(modele));
		when(versionRepository.findByModeleIdAndStatut(idModele, StatutVersion.PUBLIEE)).thenReturn(Optional.of(version));

		PackReglesDto export = service.exporter(List.of("REGLES_FORMATIONS"));
		String jsonExport = jsonMapper.writeValueAsString(export);
		String jsonNormalise = jsonExport.replace(":6.0", ":6").replace(":0.0", ":0");
		assertThat(jsonNormalise).contains("\"anciennete_min_mois\":6").contains("\"delai_carence_jours\":0");

		ImporterPackRequest req = service.deserialiserPack(jsonNormalise);

		when(modeleRepository.findActifParObjetTypeEtSousType("REGLES_FORMATIONS", null)).thenReturn(Optional.empty());
		when(modeleRepository.findFirstByObjetTypeAndSousTypeIsNullOrderByActifDescModifieLeDesc("REGLES_FORMATIONS"))
				.thenReturn(Optional.empty());
		when(modeleRepository.findByCode("REG_FORM_DEC")).thenReturn(Optional.empty());
		when(modeleRepository.saveAndFlush(any(WfModele.class))).thenAnswer(inv -> {
			WfModele m = inv.getArgument(0);
			if (m.getId() == null) m.setId(UUID.randomUUID());
			return m;
		});
		when(versionRepository.saveAndFlush(any(WfModeleVersion.class))).thenAnswer(inv -> {
			WfModeleVersion v = inv.getArgument(0);
			if (v.getId() == null) v.setId(UUID.randomUUID());
			return v;
		});

		ImportPackResponse rep = service.importer(req, UUID.randomUUID(), "Admin");
		assertThat(rep.importes()).isEqualTo(1);
		assertThat(rep.crees()).isEqualTo(1);
		assertThat(rep.details().get(0).libelle()).isEqualTo("Règles formations décimaux");
	}

	@Test
	void deserialiserPack_rejettePackTropGrand_avantDeserialisation() {
		String tropGrand = "a".repeat(PackReglesService.MAX_OCTETS_PACK + 1);
		assertThatThrownBy(() -> service.deserialiserPack(tropGrand))
				.isInstanceOf(WorkflowMetierException.class)
				.hasFieldOrPropertyWithValue("httpStatus", 400)
				.hasFieldOrPropertyWithValue("code", "PACK_TROP_GRAND");
	}

	@Test
	void deserialiserPack_rejetteProprieteInconnue_maisAccepteMetadonneesExport() {
		String avecInconnu = "{\"format_pack\":1,\"sha256\":\"abc\",\"modeles\":[],\"champ_injecte\":true}";
		assertThatThrownBy(() -> service.deserialiserPack(avecInconnu))
				.isInstanceOf(WorkflowMetierException.class)
				.hasFieldOrPropertyWithValue("httpStatus", 400)
				.hasFieldOrPropertyWithValue("code", "CORPS_INVALIDE");

		String avecMetaExport = "{\"format_pack\":1,\"exporte_le\":\"2026-12-29T10:00:00Z\",\"nb_modeles\":0,\"sha256\":\"abc\",\"modeles\":[]}";
		ImporterPackRequest req = service.deserialiserPack(avecMetaExport);
		assertThat(req.formatPack()).isEqualTo(1);
	}
}
