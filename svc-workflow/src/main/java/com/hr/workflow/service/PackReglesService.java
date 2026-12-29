package com.hr.workflow.service;

import com.hr.workflow.catalogue.CatalogueTypesObjet;
import com.hr.workflow.catalogue.CatalogueTypesObjet.TypeObjetCatalogue;
import com.hr.workflow.definition.DefinitionCodec;
import com.hr.workflow.definition.DefinitionValidateur;
import com.hr.workflow.definition.DefinitionWorkflow;
import com.hr.workflow.definition.ErreurDefinition;
import com.hr.workflow.domain.ActionJournalModele;
import com.hr.workflow.domain.StatutVersion;
import com.hr.workflow.dto.AdminWorkflowDtos.DetailImportPackDto;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Import / Export JSON signé SHA-256 des packs de règles métier dynamiques (Lot R3).
 * <p>
 * L'import ne publie jamais automatiquement une version et ne bascule jamais {@code WfActivation.mode}
 * vers {@code MOTEUR} : chaque modèle importé crée ou met à jour un {@code BROUILLON} prêt à être
 * relu, simulé et publié par un administrateur.
 */
@Service
public class PackReglesService {

	public static final int FORMAT_PACK = 1;
	public static final int MAX_MODELES_PAR_PACK = 20;
	public static final int MAX_OCTETS_PACK = 5 * 1024 * 1024;
	private static final Pattern CODE_MODELE_PATTERN = Pattern.compile("^[A-Z0-9_]{2,40}$");
	private static final BigInteger LONG_MIN = BigInteger.valueOf(Long.MIN_VALUE);
	private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

	private final WfModeleRepository modeleRepository;
	private final WfModeleVersionRepository versionRepository;
	private final WfJournalModeleRepository journalRepository;
	private final CatalogueTypesObjet catalogue;
	private final DefinitionCodec codec;
	private final DefinitionValidateur validateur;
	private final Clock clock;
	private final JsonMapper canoniqueMapper;
	private final JsonMapper importMapper;

	public PackReglesService(
			WfModeleRepository modeleRepository,
			WfModeleVersionRepository versionRepository,
			WfJournalModeleRepository journalRepository,
			CatalogueTypesObjet catalogue,
			DefinitionCodec codec,
			DefinitionValidateur validateur,
			Clock clock) {
		this.modeleRepository = modeleRepository;
		this.versionRepository = versionRepository;
		this.journalRepository = journalRepository;
		this.catalogue = catalogue;
		this.codec = codec;
		this.validateur = validateur;
		this.clock = clock;
		this.canoniqueMapper = JsonMapper.builder()
				.enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
				.enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
				.build();
		this.importMapper = JsonMapper.builder()
				.enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
				.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
				.build();
	}

	/**
	 * Vérifie la taille brute avant toute désérialisation Jackson (protection DoS), puis parse
	 * strictement la requête d'import de pack avec nombres décimaux exacts.
	 */
	public ImporterPackRequest deserialiserPack(String rawJson) {
		if (rawJson == null || rawJson.isBlank()) {
			throw WorkflowMetierException.badRequest("CORPS_INVALIDE", "Le JSON du pack de règles est obligatoire.");
		}
		if (rawJson.getBytes(StandardCharsets.UTF_8).length > MAX_OCTETS_PACK) {
			throw WorkflowMetierException.badRequest("PACK_TROP_GRAND",
					"Le pack de règles dépasse la taille maximale autorisée de 5 Mo.");
		}
		try {
			return importMapper.readValue(rawJson, ImporterPackRequest.class);
		} catch (JacksonException e) {
			throw WorkflowMetierException.badRequest("CORPS_INVALIDE",
					"JSON du pack de règles illisible ou propriété inconnue : " + e.getOriginalMessage());
		}
	}

	@Transactional(readOnly = true)
	public PackReglesDto exporter(List<String> objetTypes) {
		Set<String> filtreTypes = (objetTypes == null) ? Set.of() : objetTypes.stream()
				.filter(s -> s != null && !s.isBlank())
				.map(String::trim)
				.collect(Collectors.toSet());

		List<ModelePackDto> items = new ArrayList<>();
		for (WfModele modele : modeleRepository.findAll()) {
			if (!modele.isActif()) {
				continue;
			}
			boolean estRegles = catalogue.findByObjetType(modele.getObjetType())
					.map(TypeObjetCatalogue::estReglesMetier)
					.orElse(false);
			if (!estRegles) {
				continue;
			}
			if (!filtreTypes.isEmpty() && !filtreTypes.contains(modele.getObjetType())) {
				continue;
			}

			Optional<WfModeleVersion> versionOpt = versionRepository
					.findByModeleIdAndStatut(modele.getId(), StatutVersion.PUBLIEE)
					.or(() -> versionRepository.findByModeleIdAndStatut(modele.getId(), StatutVersion.BROUILLON));
			if (versionOpt.isEmpty()) {
				continue;
			}

			WfModeleVersion version = versionOpt.get();
			DefinitionWorkflow def = codec.deserialiser(version.getDefinition());
			items.add(new ModelePackDto(
					modele.getCode(),
					modele.getLibelle(),
					modele.getDescription(),
					modele.getObjetType(),
					version.getNumero(),
					version.getStatut().name(),
					def
			));
		}

		List<ModelePackDto> tries = trierCanonique(items);
		String sha256 = calculerSha256(tries);
		return new PackReglesDto(FORMAT_PACK, clock.instant(), tries.size(), sha256, tries);
	}

	@Transactional
	public ImportPackResponse importer(ImporterPackRequest req, UUID auteurCompteId, String auteurNom) {
		if (req == null || req.formatPack() == null || req.formatPack() != FORMAT_PACK) {
			throw WorkflowMetierException.badRequest("FORMAT_PACK_INVALIDE",
					"Seul le format de pack " + FORMAT_PACK + " est supporté.");
		}
		List<ModelePackDto> modeles = req.modeles();
		if (modeles == null || modeles.isEmpty()) {
			throw WorkflowMetierException.badRequest("PACK_VIDE",
					"Le pack de règles ne contient aucun modèle.");
		}
		if (modeles.size() > MAX_MODELES_PAR_PACK) {
			throw WorkflowMetierException.badRequest("PACK_TROP_GRAND",
					"Un pack de règles ne peut pas dépasser " + MAX_MODELES_PAR_PACK + " modèles.");
		}
		if (req.sha256() == null || req.sha256().isBlank()) {
			throw WorkflowMetierException.badRequest("PACK_CORROMPU",
					"L'empreinte SHA-256 du pack de règles est invalide ou altérée.");
		}

		List<ModelePackDto> tries = trierCanonique(modeles);
		String sha256Calcule = calculerSha256(tries);
		byte[] attendu = req.sha256().trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
		byte[] calcule = sha256Calcule.getBytes(StandardCharsets.UTF_8);
		if (!MessageDigest.isEqual(attendu, calcule)) {
			throw WorkflowMetierException.badRequest("PACK_CORROMPU",
					"L'empreinte SHA-256 du pack de règles est invalide ou altérée.");
		}

		// Validation complète de TOUS les modèles avant la moindre écriture en base
		List<ErreurDefinition> erreursPack = validerModelesPack(tries);
		if (!validateur.estValide(erreursPack)) {
			throw new WorkflowMetierException(
					"PACK_INVALIDE",
					"Le pack de règles contient des erreurs de validation. Aucune modification n'a été enregistrée.",
					422,
					erreursPack
			);
		}

		Instant maintenant = clock.instant();
		int crees = 0;
		int brouillonsMisAJour = 0;
		List<DetailImportPackDto> details = new ArrayList<>(tries.size());

		for (ModelePackDto item : tries) {
			String code = item.code().trim();
			String libelle = item.libelle().trim();
			String description = item.description() != null ? item.description().trim() : null;
			String objetType = item.objetType().trim();
			DefinitionWorkflow def = item.definition();
			String canonique = codec.serialiser(def);
			String empreinte = codec.calculerEmpreinte(def);

			Optional<WfModele> existantOpt = modeleRepository.findActifParObjetTypeEtSousType(objetType, null)
					.or(() -> modeleRepository.findFirstByObjetTypeAndSousTypeIsNullOrderByActifDescModifieLeDesc(objetType))
					.or(() -> modeleRepository.findByCode(code));

			if (existantOpt.isPresent()) {
				WfModele existant = existantOpt.get();
				existant.setModifieLe(maintenant);
				existant.setModifieParCompteId(auteurCompteId);
				modeleRepository.save(existant);
				Optional<WfModeleVersion> brouillonOpt = versionRepository
						.findByModeleIdAndStatut(existant.getId(), StatutVersion.BROUILLON);

				WfModeleVersion brouillon;
				String actionDetail;
				if (brouillonOpt.isPresent()) {
					brouillon = brouillonOpt.get();
					String empreinteAvant = brouillon.getEmpreinte();
					brouillon.setDefinition(canonique);
					brouillon.setFormatDefinition(1);
					brouillon.setEmpreinte(empreinte);
					brouillon.setModifieLe(maintenant);
					brouillon.setModifieParCompteId(auteurCompteId);
					brouillon.setModifieParNom(auteurNom);
					brouillon = versionRepository.saveAndFlush(brouillon);
					actionDetail = "BROUILLON_MIS_A_JOUR";

					enregistrerJournal(existant.getId(), brouillon.getId(), ActionJournalModele.MODIFICATION,
							Map.of("empreinte", empreinteAvant, "source", "IMPORT_PACK"),
							Map.of("empreinte", empreinte, "source", "IMPORT_PACK", "pack_sha256", sha256Calcule),
							auteurCompteId, auteurNom, maintenant);
				} else {
					WfModeleVersion derniere = versionRepository.findTopByModeleIdOrderByNumeroDesc(existant.getId())
							.orElse(null);
					int numero = derniere != null ? derniere.getNumero() + 1 : 1;
					brouillon = new WfModeleVersion();
					brouillon.setModele(existant);
					brouillon.setNumero(numero);
					brouillon.setStatut(StatutVersion.BROUILLON);
					brouillon.setDefinition(canonique);
					brouillon.setFormatDefinition(1);
					brouillon.setEmpreinte(empreinte);
					brouillon.setModifieLe(maintenant);
					brouillon.setModifieParCompteId(auteurCompteId);
					brouillon.setModifieParNom(auteurNom);
					brouillon = versionRepository.saveAndFlush(brouillon);
					actionDetail = "BROUILLON_CREE";

					enregistrerJournal(existant.getId(), brouillon.getId(), ActionJournalModele.CREATION,
							null,
							Map.of("version_numero", numero, "empreinte", empreinte, "source", "IMPORT_PACK", "pack_sha256", sha256Calcule),
							auteurCompteId, auteurNom, maintenant);
				}

				brouillonsMisAJour++;
				details.add(new DetailImportPackDto(
						existant.getCode(), existant.getLibelle(), objetType, actionDetail, existant.getId(), brouillon.getId(), brouillon.getNumero()));
			} else {
				WfModele modele = new WfModele();
				modele.setCode(code);
				modele.setLibelle(libelle);
				modele.setDescription(description);
				modele.setObjetType(objetType);
				modele.setSousType(null);
				modele.setActif(true);
				modele.setCreeLe(maintenant);
				modele.setCreeParCompteId(auteurCompteId);
				modele.setModifieLe(maintenant);
				modele.setModifieParCompteId(auteurCompteId);
				modele = modeleRepository.saveAndFlush(modele);

				WfModeleVersion v1 = new WfModeleVersion();
				v1.setModele(modele);
				v1.setNumero(1);
				v1.setStatut(StatutVersion.BROUILLON);
				v1.setDefinition(canonique);
				v1.setFormatDefinition(1);
				v1.setEmpreinte(empreinte);
				v1.setModifieLe(maintenant);
				v1.setModifieParCompteId(auteurCompteId);
				v1.setModifieParNom(auteurNom);
				v1 = versionRepository.saveAndFlush(v1);

				enregistrerJournal(modele.getId(), v1.getId(), ActionJournalModele.CREATION,
						null,
						Map.of("code", code, "objet_type", objetType, "version_numero", 1,
								"source", "IMPORT_PACK", "pack_sha256", sha256Calcule),
						auteurCompteId, auteurNom, maintenant);

				crees++;
				details.add(new DetailImportPackDto(
						code, libelle, objetType, "CREE", modele.getId(), v1.getId(), v1.getNumero()));
			}
		}

		return new ImportPackResponse(crees + brouillonsMisAJour, crees, brouillonsMisAJour, List.copyOf(details));
	}

	/** Calcule l'empreinte SHA-256 hexadécimale (64 car.) du JSON canonique trié par {@code objet_type} puis {@code code}. */
	public String calculerSha256(List<ModelePackDto> modeles) {
		List<ModelePackDto> tries = trierCanonique(modeles);
		try {
			JsonNode arbreNormalise = normaliserNoeud(canoniqueMapper.valueToTree(tries));
			String canonique = canoniqueMapper.writeValueAsString(arbreNormalise);
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hash = digest.digest(canonique.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		} catch (JacksonException e) {
			throw new IllegalStateException("Impossible de sérialiser le pack de règles", e);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 indisponible", e);
		}
	}

	private JsonNode normaliserNoeud(JsonNode node) {
		if (node == null || node.isNull()) {
			return canoniqueMapper.getNodeFactory().nullNode();
		}
		if (node.isObject()) {
			ObjectNode obj = canoniqueMapper.getNodeFactory().objectNode();
			TreeMap<String, JsonNode> tri = new TreeMap<>();
			for (Map.Entry<String, JsonNode> e : node.properties()) {
				tri.put(e.getKey(), normaliserNoeud(e.getValue()));
			}
			for (Map.Entry<String, JsonNode> e : tri.entrySet()) {
				obj.set(e.getKey(), e.getValue());
			}
			return obj;
		}
		if (node.isArray()) {
			ArrayNode arr = canoniqueMapper.getNodeFactory().arrayNode();
			for (JsonNode child : node) {
				arr.add(normaliserNoeud(child));
			}
			return arr;
		}
		if (node.isNumber()) {
			BigDecimal bd = node.decimalValue();
			if (bd.compareTo(BigDecimal.ZERO) == 0) {
				return canoniqueMapper.getNodeFactory().numberNode(0L);
			}
			BigDecimal stripped = bd.stripTrailingZeros();
			if (stripped.scale() <= 0) {
				BigInteger bi = stripped.toBigIntegerExact();
				if (bi.compareTo(LONG_MIN) >= 0 && bi.compareTo(LONG_MAX) <= 0) {
					return canoniqueMapper.getNodeFactory().numberNode(bi.longValue());
				}
				return canoniqueMapper.getNodeFactory().numberNode(bi);
			}
			return canoniqueMapper.getNodeFactory().numberNode(stripped);
		}
		return node;
	}

	private List<ErreurDefinition> validerModelesPack(List<ModelePackDto> modeles) {
		List<ErreurDefinition> erreurs = new ArrayList<>();
		Set<String> codesVus = new HashSet<>();
		Set<String> typesVus = new HashSet<>();

		for (int i = 0; i < modeles.size(); i++) {
			ModelePackDto item = modeles.get(i);
			String prefix = "modeles[" + i + "]";
			if (item == null) {
				erreurs.add(ErreurDefinition.erreur(prefix, "MODELE_NULL", "Entrée de modèle absente."));
				continue;
			}

			String objetType = item.objetType() != null ? item.objetType().trim() : "";
			boolean estRegles = catalogue.findByObjetType(objetType)
					.map(TypeObjetCatalogue::estReglesMetier)
					.orElse(false);
			if (!estRegles) {
				erreurs.add(ErreurDefinition.erreur(prefix + ".objet_type", "OBJET_TYPE_NON_REGLES_METIER",
						"Type d'objet inconnu ou non éligible aux packs de règles métier : " + objetType));
			} else if (!typesVus.add(objetType)) {
				erreurs.add(ErreurDefinition.erreur(prefix + ".objet_type", "OBJET_TYPE_EN_DOUBLE",
						"Le type d'objet '" + objetType + "' apparaît plusieurs fois dans le pack."));
			}

			String code = item.code() != null ? item.code().trim() : "";
			if (!CODE_MODELE_PATTERN.matcher(code).matches()) {
				erreurs.add(ErreurDefinition.erreur(prefix + ".code", "CODE_MODELE_INVALIDE",
						"Code modèle invalide (attendu ^[A-Z0-9_]{2,40}$)."));
			} else if (!codesVus.add(code)) {
				erreurs.add(ErreurDefinition.erreur(prefix + ".code", "CODE_MODELE_EN_DOUBLE",
						"Le code modèle '" + code + "' apparaît plusieurs fois dans le pack."));
			}

			String libelle = item.libelle() != null ? item.libelle().trim() : "";
			if (libelle.length() < 2 || libelle.length() > 80) {
				erreurs.add(ErreurDefinition.erreur(prefix + ".libelle", "LIBELLE_MODELE_INVALIDE",
						"Le libellé du modèle doit contenir entre 2 et 80 caractères."));
			}

			if (estRegles && CODE_MODELE_PATTERN.matcher(code).matches()) {
				Optional<WfModele> parCode = modeleRepository.findByCode(code);
				if (parCode.isPresent() && !objetType.equals(parCode.get().getObjetType())) {
					erreurs.add(ErreurDefinition.erreur(prefix + ".code", "CONFLIT_TYPE_OBJET",
							"Le code modèle '" + code + "' appartient déjà au type " + parCode.get().getObjetType() + "."));
				}
			}

			if (item.definition() == null) {
				erreurs.add(ErreurDefinition.erreur(prefix + ".definition", "DEFINITION_ABSENTE",
						"La définition de règles du modèle est obligatoire."));
			} else if (estRegles) {
				List<ErreurDefinition> errsDef = validateur.valider(item.definition(), objetType);
				for (ErreurDefinition err : errsDef) {
					if (err.estBloquante()) {
						String chemin = err.chemin() == null || err.chemin().isEmpty()
								? prefix + ".definition"
								: prefix + ".definition." + err.chemin();
						erreurs.add(ErreurDefinition.erreur(chemin, err.code(), err.message()));
					}
				}
			}
		}

		return erreurs;
	}

	private static List<ModelePackDto> trierCanonique(List<ModelePackDto> modeles) {
		return modeles.stream()
				.sorted(Comparator.comparing(
								(ModelePackDto m) -> m != null ? m.objetType() : null,
								Comparator.nullsFirst(String::compareTo))
						.thenComparing(
								(ModelePackDto m) -> m != null ? m.code() : null,
								Comparator.nullsFirst(String::compareTo)))
				.toList();
	}

	private void enregistrerJournal(
			UUID modeleId,
			UUID versionId,
			ActionJournalModele action,
			Map<String, Object> avant,
			Map<String, Object> apres,
			UUID auteurCompteId,
			String auteurNom,
			Instant horodatage) {
		WfJournalModele j = new WfJournalModele();
		j.setModeleId(modeleId);
		j.setVersionId(versionId);
		j.setAction(action);
		j.setAvant(avant);
		j.setApres(apres);
		j.setAuteurCompteId(auteurCompteId);
		j.setAuteurNom(auteurNom);
		j.setHorodatage(horodatage);
		journalRepository.save(j);
	}
}
