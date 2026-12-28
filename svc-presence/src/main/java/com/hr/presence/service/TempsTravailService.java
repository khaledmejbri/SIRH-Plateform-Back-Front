package com.hr.presence.service;

import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.Affectation;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.config.PresenceProperties;
import com.hr.presence.domain.EtatJourHeuresSup;
import com.hr.presence.domain.EtatSequencePointage;
import com.hr.presence.domain.PointageStatut;
import com.hr.presence.domain.PointageType;
import com.hr.presence.dto.PageResponse;
import com.hr.presence.dto.PointageResponse;
import com.hr.presence.dto.TempsTravailDtos.LigneTempsTravail;
import com.hr.presence.dto.TempsTravailDtos.OrphelinDto;
import com.hr.presence.dto.TempsTravailDtos.PageLignes;
import com.hr.presence.dto.TempsTravailDtos.PaireDto;
import com.hr.presence.dto.TempsTravailDtos.SyntheseCollaborateur;
import com.hr.presence.dto.TempsTravailDtos.TempsTravailResponse;
import com.hr.presence.entity.PresenceHeuresSupDemande;
import com.hr.presence.entity.PresenceHeuresSupJour;
import com.hr.presence.entity.PresencePointage;
import com.hr.presence.entity.PresenceSite;
import com.hr.presence.repository.PresenceHeuresSupDemandeRepository;
import com.hr.presence.repository.PresenceHeuresSupJourRepository;
import com.hr.presence.repository.PresencePointageRepository;
import com.hr.presence.repository.PresenceSiteRepository;
import com.hr.presence.service.CalculHeuresSupService.Paire;
import com.hr.presence.service.TempsTravailCalcul.JourTravail;
import com.hr.presence.web.PresenceMetierException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Temps de travail par collaborateur × journée × site (D-P17), calculé à la volée sans rien écrire en base.
 * Les pointages d'un même collaborateur sont fusionnés qu'ils portent l'identifiant de la fiche ou du compte
 * (comme {@link CalculHeuresSupService}) ; noms et affectations viennent du référentiel, par lot, et la liste reste
 * servie sans nom si le référentiel est indisponible (sauf pour le filtre d'unité, qui en dépend : 503).
 */
@Service
public class TempsTravailService {

	private static final Logger log = LoggerFactory.getLogger(TempsTravailService.class);

	/** Période par défaut quand « du » est absent : 7 derniers jours, aujourd'hui compris (D-P17.g). */
	static final int PERIODE_DEFAUT_JOURS = 7;
	static final int TAILLE_PAGE_MAX = 200;
	/** Marge autour de la période sur l'heure serveur : poste de nuit et rattachement après minuit. */
	private static final int MARGE_JOURS = 3;
	/** D-P17.a : seuls ces statuts sont retenus ; tous les REJETE_* sont exclus, comme les demandes manuelles en attente. */
	static final Set<PointageStatut> STATUTS_RETENUS = EnumSet.of(PointageStatut.VALIDE, PointageStatut.VALIDE_MANUEL);
	private static final DateTimeFormatter ISO_DECALAGE = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

	/** Ligne calculée avec l'affectation du collaborateur (colonnes d'unité de l'export CSV et règles TEMPS_TRAVAIL). */
	public record LigneDetaillee(LigneTempsTravail ligne, String direction, String departement, String service,
								 boolean manuel, Affectation affectation) {

		/** Constructeur rétro-compatible à 5 paramètres (sans l'affectation complète). */
		public LigneDetaillee(LigneTempsTravail ligne, String direction, String departement, String service,
							  boolean manuel) {
			this(ligne, direction, departement, service, manuel, null);
		}
	}

	private final PresencePointageRepository pointageRepository;
	private final PresenceSiteRepository siteRepository;
	private final PresenceHeuresSupJourRepository heuresSupJourRepository;
	private final PresenceHeuresSupDemandeRepository demandeRepository;
	private final ReferentielClient referentielClient;
	private final PresenceProperties properties;
	private final PresenceParametresService parametres;
	private final Clock clock;
	private final CalculHebdoRegimeService calculHebdoRegimeService;
	private ReglesTempsTravailService reglesTempsTravailService;
	private ReglesPointageService reglesPointageService;

	public TempsTravailService(
			PresencePointageRepository pointageRepository,
			PresenceSiteRepository siteRepository,
			PresenceHeuresSupJourRepository heuresSupJourRepository,
			PresenceHeuresSupDemandeRepository demandeRepository,
			ReferentielClient referentielClient,
			PresenceProperties properties,
			PresenceParametresService parametres,
			Clock clock) {
		this(pointageRepository, siteRepository, heuresSupJourRepository, demandeRepository,
				referentielClient, properties, parametres, clock, null);
	}

	@Autowired
	public TempsTravailService(
			PresencePointageRepository pointageRepository,
			PresenceSiteRepository siteRepository,
			PresenceHeuresSupJourRepository heuresSupJourRepository,
			PresenceHeuresSupDemandeRepository demandeRepository,
			ReferentielClient referentielClient,
			PresenceProperties properties,
			PresenceParametresService parametres,
			Clock clock,
			CalculHebdoRegimeService calculHebdoRegimeService) {
		this.pointageRepository = pointageRepository;
		this.siteRepository = siteRepository;
		this.heuresSupJourRepository = heuresSupJourRepository;
		this.demandeRepository = demandeRepository;
		this.referentielClient = referentielClient;
		this.properties = properties;
		this.parametres = parametres;
		this.clock = clock;
		this.calculHebdoRegimeService = calculHebdoRegimeService;
	}

	@Autowired(required = false)
	public void setReglesTempsTravailService(ReglesTempsTravailService reglesTempsTravailService) {
		this.reglesTempsTravailService = reglesTempsTravailService;
	}

	@Autowired(required = false)
	public void setReglesPointageService(ReglesPointageService reglesPointageService) {
		this.reglesPointageService = reglesPointageService;
	}

	// ---- Vue -----------------------------------------------------------------------------------------------------

	/**
	 * Page de lignes ; totaux et synthèse portent sur tout le résultat filtré (D-P17.h). Pas de transaction englobante :
	 * la vue appelle le référentiel (noms, unités) et ne doit pas garder une connexion à la base pendant ces appels ;
	 * chaque lecture du dépôt a sa propre transaction et les entités lues n'ont aucune association paresseuse.
	 */
	public TempsTravailResponse consulter(LocalDate du, LocalDate au, UUID collaborateurId, UUID siteId, UUID uniteId,
										  EtatJourHeuresSup etat, int page, int size) {
		LocalDate[] periode = periode(du, au);
		Set<String> identites = identitesFiltrees(collaborateurId, uniteId);
		List<LigneDetaillee> toutes = (identites != null && identites.isEmpty())
				? List.of()
				: calculerAvecJours(periode, identites, siteId, etat).stream().map(LigneAvecJour::detail).toList();
		return paginerEtSynthetiser(periode, toutes, page, size);
	}

	/** Variante restreinte à un ensemble explicite d'identités (ex. périmètre D-H03 d'un RO). */
	public TempsTravailResponse consulterPourIdentites(LocalDate du, LocalDate au, Set<String> identites,
													   UUID siteId, EtatJourHeuresSup etat, int page, int size) {
		LocalDate[] periode = periode(du, au);
		List<LigneDetaillee> toutes = (identites == null || identites.isEmpty())
				? List.of()
				: calculerAvecJours(periode, identites, siteId, etat).stream().map(LigneAvecJour::detail).toList();
		return paginerEtSynthetiser(periode, toutes, page, size);
	}

	private TempsTravailResponse paginerEtSynthetiser(LocalDate[] periode, List<LigneDetaillee> toutes, int page, int size) {
		int taille = Math.clamp(size, 1, TAILLE_PAGE_MAX);
		int numero = Math.max(page, 0);
		int debut = (int) Math.min((long) numero * taille, toutes.size());
		List<LigneTempsTravail> contenu = toutes.subList(debut, Math.min(debut + taille, toutes.size())).stream()
				.map(LigneDetaillee::ligne).toList();
		int totalPages = (toutes.size() + taille - 1) / taille;

		long totalMinutes = toutes.stream().mapToLong(l -> l.ligne().minutesTravaillees()).sum();
		int incompletes = (int) toutes.stream().filter(l -> l.ligne().etat() == EtatJourHeuresSup.INCOMPLET).count();
		int enCours = (int) toutes.stream().filter(l -> l.ligne().etat() == EtatJourHeuresSup.EN_COURS).count();
		return new TempsTravailResponse(
				new PageLignes(contenu, toutes.size(), totalPages, numero, taille),
				totalMinutes, toutes.size(), incompletes, enCours, synthese(toutes, periode));
	}

	/** Toutes les lignes filtrées, dans l'ordre de la vue (export CSV). */
	public List<LigneDetaillee> exporter(LocalDate du, LocalDate au, UUID collaborateurId, UUID siteId, UUID uniteId,
										 EtatJourHeuresSup etat) {
		return calculer(du, au, collaborateurId, siteId, uniteId, etat);
	}

	private List<SyntheseCollaborateur> synthese(List<LigneDetaillee> lignes, LocalDate[] periode) {
		Map<String, long[]> cumuls = new LinkedHashMap<>();
		Map<String, LigneTempsTravail> modeles = new HashMap<>();
		Map<UUID, Map<LocalDate, Long>> minutesParCollabJour = new HashMap<>();
		for (LigneDetaillee l : lignes) {
			String id = l.ligne().collaborateurId();
			long[] c = cumuls.computeIfAbsent(id, k -> new long[5]);
			c[0]++;
			c[1] += l.ligne().minutesTravaillees();
			if (l.ligne().etat() == EtatJourHeuresSup.INCOMPLET) {
				c[2]++;
			}
			if (l.ligne().retardMinutes() != null && l.ligne().retardMinutes() > 0) {
				c[3]++;
				c[4] += l.ligne().retardMinutes();
			}
			modeles.putIfAbsent(id, l.ligne());
			UUID uuid = versUuid(id);
			if (uuid != null) {
				minutesParCollabJour.computeIfAbsent(uuid, k -> new HashMap<>())
						.merge(l.ligne().jour(), (long) l.ligne().minutesTravaillees(), Long::sum);
			}
		}

		Map<UUID, CalculHebdoRegimeService.ResultatPeriodeCollaborateur> calculsHebdo = Map.of();
		if (calculHebdoRegimeService != null && !minutesParCollabJour.isEmpty()) {
			Set<LocalDate> joursFeries = Set.of();
			Map<UUID, List<ReferentielClient.CongeApprouve>> congesParCollab = Map.of();
			try {
				ReferentielClient.CalendrierPresence cal = referentielClient.calendrierPresence(
						List.copyOf(minutesParCollabJour.keySet()), periode[0], periode[1]);
				if (cal != null) {
					if (cal.joursFeries() != null) {
						joursFeries = Set.copyOf(cal.joursFeries());
					}
					if (cal.conges() != null) {
						Map<UUID, List<ReferentielClient.CongeApprouve>> tmp = new HashMap<>();
						for (ReferentielClient.CongeApprouve cg : cal.conges()) {
							if (cg != null && cg.collaborateurId() != null) {
								tmp.computeIfAbsent(cg.collaborateurId(), k -> new ArrayList<>()).add(cg);
							}
						}
						congesParCollab = tmp;
					}
				}
			} catch (Exception ex) {
				log.debug("Calendrier présence non résolu pour synthèse temps de travail : {}", ex.getMessage());
			}
			Map<String, PolitiqueTempsTravail> politiques = Map.of();
			if (reglesTempsTravailService != null) {
				Map<UUID, Affectation> affectationsParFiche = new LinkedHashMap<>();
				for (LigneDetaillee l : lignes) {
					UUID uuid = versUuid(l.ligne().collaborateurId());
					if (uuid != null && !affectationsParFiche.containsKey(uuid)) {
						affectationsParFiche.put(uuid, l.affectation() != null
								? l.affectation()
								: new Affectation(
										uuid, null, l.ligne().collaborateurMatricule(), l.ligne().collaborateurNom(),
										l.direction(), l.departement(), l.service()));
					}
				}
				politiques = reglesTempsTravailService.resoudrePolitiques(
						minutesParCollabJour.keySet(), periode[0], periode[1], affectationsParFiche);
			}
			LocalDate aujourdhui = clock.instant().atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
			calculsHebdo = calculHebdoRegimeService.calculerPourCollaborateurs(
					minutesParCollabJour.keySet(), periode[0], periode[1],
					minutesParCollabJour, joursFeries, congesParCollab, aujourdhui, politiques);
		}

		Map<UUID, CalculHebdoRegimeService.ResultatPeriodeCollaborateur> finalCalculs = calculsHebdo;
		return cumuls.entrySet().stream()
				.map(e -> {
					LigneTempsTravail m = modeles.get(e.getKey());
					UUID uuid = versUuid(e.getKey());
					CalculHebdoRegimeService.ResultatPeriodeCollaborateur res = uuid != null ? finalCalculs.get(uuid) : null;
					if (res != null) {
						return new SyntheseCollaborateur(e.getKey(), m.collaborateurNom(), m.collaborateurMatricule(),
								(int) e.getValue()[0], e.getValue()[1], (int) e.getValue()[2],
								(int) e.getValue()[3], e.getValue()[4],
								res.regimeCodePrincipal(), res.regimeLibellePrincipal(),
								res.minutesNormales(), res.minutesHeuresSup(), res.minutesHeures100());
					}
					return new SyntheseCollaborateur(e.getKey(), m.collaborateurNom(), m.collaborateurMatricule(),
							(int) e.getValue()[0], e.getValue()[1], (int) e.getValue()[2],
							(int) e.getValue()[3], e.getValue()[4]);
				})
				.sorted(Comparator.comparing((SyntheseCollaborateur s) -> s.collaborateurNom() == null ? "￿" : s.collaborateurNom().toLowerCase())
						.thenComparing(SyntheseCollaborateur::collaborateurId))
				.toList();
	}

	// ---- Période -------------------------------------------------------------------------------------------------

	/** Période par défaut : 7 derniers jours ; fin avant début 400 ; au-delà du plafond 400 (D-P17.g). */
	LocalDate[] periode(LocalDate du, LocalDate au) {
		return periode(du, au, PERIODE_DEFAUT_JOURS);
	}

	/** Idem avec une durée par défaut choisie par l'appelant (31 jours pour les fiches de présence, D-N01.b). */
	public LocalDate[] periode(LocalDate du, LocalDate au, int defautJours) {
		LocalDate aujourdhui = clock.instant().atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
		LocalDate fin = au != null ? au : aujourdhui;
		LocalDate debut = du != null ? du : fin.minusDays(defautJours - 1L);
		if (fin.isBefore(debut)) {
			throw PresenceMetierException.badRequest("PERIODE_INVALIDE", "La date de fin précède la date de début");
		}
		int max = properties.getTempsTravail().getPeriodeMaxJours();
		if (ChronoUnit.DAYS.between(debut, fin) + 1 > max) {
			throw PresenceMetierException.badRequest("PERIODE_TROP_LONGUE", "La période ne peut pas dépasser " + max + " jours");
		}
		return new LocalDate[] {debut, fin};
	}

	// ---- Calcul --------------------------------------------------------------------------------------------------

	private List<LigneDetaillee> calculer(LocalDate du, LocalDate au, UUID collaborateurId, UUID siteId, UUID uniteId,
										  EtatJourHeuresSup etatFiltre) {
		LocalDate[] periode = periode(du, au);
		Set<String> identites = identitesFiltrees(collaborateurId, uniteId);
		if (identites != null && identites.isEmpty()) {
			return List.of();
		}
		return calculerAvecJours(periode, identites, siteId, etatFiltre).stream().map(LigneAvecJour::detail).toList();
	}

	/** Ligne de la vue et journée de travail dont elle est issue (pointages retenus, pour la présence d'un collaborateur). */
	public record LigneAvecJour(LigneDetaillee detail, JourTravail jour) {
	}

	/**
	 * Lignes d'une période déjà validée pour des identités (fiche et compte) connues ; {@code null} = tout le monde.
	 * Point d'entrée de la présence d'un collaborateur (synthèse, journées, fiche d'équipe).
	 */
	public List<LigneAvecJour> calculerAvecJours(LocalDate[] periode, Set<String> identites, UUID siteId,
												 EtatJourHeuresSup etatFiltre) {
		Instant from = periode[0].minusDays(MARGE_JOURS).atStartOfDay(ClockConfig.ZONE_TUNIS).toInstant();
		Instant to = periode[1].plusDays(MARGE_JOURS + 1L).atStartOfDay(ClockConfig.ZONE_TUNIS).toInstant();
		List<PresencePointage> pointages = pointageRepository.findAll(
				PresencePointageRepository.filtreTempsTravail(STATUTS_RETENUS, from, to, siteId, identites),
				Sort.by(Sort.Direction.ASC, "serverTs"));
		if (pointages.isEmpty()) {
			return List.of();
		}

		Map<String, Affectation> parIdentifiant = indexerParIdentifiant(pointages);
		java.util.function.Function<String, String> cle = id -> {
			Affectation a = parIdentifiant.get(id);
			return a != null ? a.collaborateurId().toString() : id;
		};

		int dureeMax = properties.getTempsTravail().getDureeMaxSansHoraireHeures();
		Duration delaiGrace = parametres.delaiGraceRetard();

		// D-P44 : résolution par lot hors transaction des politiques POINTAGE et heures_jour_reference
		Set<UUID> siteIdsPointages = pointages.stream()
				.map(PresencePointage::getSiteId)
				.filter(Objects::nonNull)
				.collect(Collectors.toSet());
		Map<UUID, PresenceSite> sites = siteIdsPointages.isEmpty()
				? Map.of()
				: siteRepository.findAllById(siteIdsPointages).stream()
						.collect(Collectors.toMap(PresenceSite::getId, s -> s));

		Map<String, PolitiquePointage> politiquesPointage = Map.of();
		Map<String, java.math.BigDecimal> heuresRefParCollab = Map.of();
		if (reglesPointageService != null) {
			Set<ReglesPointageService.CleCollabSite> couples = pointages.stream()
					.map(p -> new ReglesPointageService.CleCollabSite(cle.apply(p.getCollaborateurId()), p.getSiteId()))
					.collect(Collectors.toCollection(LinkedHashSet::new));
			Map<UUID, Affectation> affectationsParFiche = new LinkedHashMap<>();
			for (Affectation a : parIdentifiant.values()) {
				if (a != null && a.collaborateurId() != null) {
					affectationsParFiche.putIfAbsent(a.collaborateurId(), a);
				}
			}
			politiquesPointage = reglesPointageService.resoudreLotPourTempsTravail(
					couples, sites, affectationsParFiche, periode[0], periode[1]);
			Set<String> collabsUniques = couples.stream()
					.map(ReglesPointageService.CleCollabSite::collaborateurId)
					.collect(Collectors.toCollection(LinkedHashSet::new));
			heuresRefParCollab = reglesPointageService.heuresJourReference(collabsUniques, periode[1]);
		}

		Map<String, PolitiquePointage> finalPolitiquesPointage = politiquesPointage;
		Map<String, java.math.BigDecimal> finalHeuresRef = heuresRefParCollab;
		List<JourTravail> jours = TempsTravailCalcul.regrouper(
						pointages,
						cle,
						dureeMax,
						delaiGrace,
						(collabId, sId) -> finalPolitiquesPointage.getOrDefault(
								PolitiquePointage.cle(collabId, sId), PolitiquePointage.STANDARD),
						finalHeuresRef::get).stream()
				.filter(j -> !j.jour().isBefore(periode[0]) && !j.jour().isAfter(periode[1]))
				.toList();
		if (jours.isEmpty()) {
			return List.of();
		}

		Map<String, Integer> ouvertures = ouverturesApres(jours, parIdentifiant, cle);
		Instant maintenant = clock.instant();

		List<LigneAvecJour> lignes = new ArrayList<>();
		for (JourTravail j : jours) {
			PresenceSite site = j.siteId() != null ? sites.get(j.siteId()) : null;
			int tolerance = site != null ? site.getToleranceApresMinutes() : PresenceSite.TOLERANCE_DEFAUT_MINUTES;
			int ouverture = ouvertures.getOrDefault(cleOuverture(j.collaborateur(), j.siteId(), j.jour()), 0);
			EtatJourHeuresSup etat = TempsTravailCalcul.etat(j, maintenant, tolerance, ouverture, dureeMax);
			if (etatFiltre != null && etat != etatFiltre) {
				continue;
			}
			String enCoursJusquA = null;
			if (etat == EtatJourHeuresSup.EN_COURS) {
				Instant fermeture = TempsTravailCalcul.fermetureFenetre(j, tolerance, ouverture, dureeMax);
				enCoursJusquA = fermeture != null ? iso(fermeture) : null;
			}
			lignes.add(new LigneAvecJour(versLigne(j, etat, enCoursJusquA, site, parIdentifiant.get(j.collaborateur())), j));
		}
		lignes.sort(Comparator.comparing((LigneAvecJour l) -> l.detail().ligne().jour()).reversed()
				.thenComparing(l -> l.detail().ligne().collaborateurNom() == null ? "￿" : l.detail().ligne().collaborateurNom().toLowerCase())
				.thenComparing(l -> l.detail().ligne().collaborateurId())
				.thenComparing(l -> l.detail().ligne().siteLibelle() == null ? "" : l.detail().ligne().siteLibelle()));
		return lignes;
	}

	/**
	 * Identités (fiche et compte, en texte) auxquelles restreindre les pointages ; {@code null} sans filtre.
	 * Le filtre d'unité exige le référentiel (503 s'il est injoignable) ; celui de collaborateur s'élargit au compte
	 * quand le référentiel répond, sinon il se limite à l'identifiant fourni.
	 */
	private Set<String> identitesFiltrees(UUID collaborateurId, UUID uniteId) {
		Set<String> identites = null;
		if (uniteId != null) {
			identites = new LinkedHashSet<>();
			for (ReferentielClient.MembreUnite m : referentielClient.membresDeUnite(uniteId)) {
				identites.add(m.collaborateurId().toString());
				if (m.compteId() != null) {
					identites.add(m.compteId().toString());
				}
			}
		}
		if (collaborateurId != null) {
			Set<String> collab = identitesDe(collaborateurId);
			if (identites == null) {
				identites = collab;
			} else {
				identites.retainAll(collab);
			}
		}
		return identites;
	}

	/**
	 * Fiche du collaborateur et, quand le référentiel répond, son compte (les pointages anciens portent l'un ou l'autre).
	 * Référentiel indisponible : la fiche seule, la lecture reste servie.
	 */
	public Set<String> identitesDe(UUID ficheId) {
		Set<String> collab = new LinkedHashSet<>();
		collab.add(ficheId.toString());
		try {
			for (Affectation a : referentielClient.affectations(List.of(ficheId))) {
				collab.add(a.collaborateurId().toString());
				if (a.compteId() != null) {
					collab.add(a.compteId().toString());
				}
			}
		} catch (PresenceMetierException ex) {
			log.warn("Filtre collaborateur sans élargissement au compte : {}", ex.getMessage());
		}
		return collab;
	}

	/** Affectations indexées par identifiant de fiche ET de compte. */
	private Map<String, Affectation> indexerParIdentifiant(List<PresencePointage> pointages) {
		Map<String, Affectation> parIdentifiant = new HashMap<>();
		resoudreAffectations(pointages).values().forEach(a -> {
			parIdentifiant.put(a.collaborateurId().toString(), a);
			if (a.compteId() != null) {
				parIdentifiant.put(a.compteId().toString(), a);
			}
		});
		return parIdentifiant;
	}

	/**
	 * D-P18.b : annote les pointages d'une page de la liste admin. Même appariement que le Temps de travail
	 * (D-P17.c, même code) calculé avec le contexte voisin (jours autour de la page, fiche ET compte), pour qu'une
	 * paire à cheval sur deux pages soit jugée correctement. Seuls VALIDE et VALIDE_MANUEL portent un état ;
	 * une ENTREE orpheline encore dans sa fenêtre (D-P17.e) est « EN_COURS », pas en anomalie.
	 */
	public PageResponse<PointageResponse> annoterSequences(PageResponse<PointageResponse> page) {
		List<PointageResponse> retenus = page.content().stream()
				.filter(p -> p.statut() != null && STATUTS_RETENUS.contains(p.statut()) && p.serverTs() != null
						&& p.collaborateurId() != null)
				.toList();
		if (retenus.isEmpty()) {
			return page;
		}
		Map<UUID, EtatSequencePointage> etats = etatsSequence(retenus);
		List<PointageResponse> annotes = page.content().stream()
				.map(p -> etats.containsKey(p.id()) ? p.avecEtatSequence(etats.get(p.id())) : p).toList();
		return new PageResponse<>(annotes, page.page(), page.size(), page.totalElements(), page.totalPages());
	}

	private Map<UUID, EtatSequencePointage> etatsSequence(List<PointageResponse> retenus) {
		Instant min = retenus.stream().map(PointageResponse::serverTs).min(Comparator.naturalOrder()).orElseThrow();
		Instant max = retenus.stream().map(PointageResponse::serverTs).max(Comparator.naturalOrder()).orElseThrow();
		Instant from = TempsTravailCalcul.dateTunis(min).minusDays(MARGE_JOURS).atStartOfDay(ClockConfig.ZONE_TUNIS).toInstant();
		Instant to = TempsTravailCalcul.dateTunis(max).plusDays(MARGE_JOURS + 1L).atStartOfDay(ClockConfig.ZONE_TUNIS).toInstant();

		// Identités de la page, élargies à la fiche et au compte quand le référentiel répond
		Set<String> identites = new LinkedHashSet<>();
		retenus.forEach(p -> identites.add(p.collaborateurId()));
		List<PresencePointage> amorce = pointageRepository.findAllById(retenus.stream().map(PointageResponse::id).toList());
		indexerParIdentifiant(amorce).keySet().forEach(identites::add);

		List<PresencePointage> contexte = pointageRepository.findAll(
				PresencePointageRepository.filtreTempsTravail(STATUTS_RETENUS, from, to, null, identites),
				Sort.by(Sort.Direction.ASC, "serverTs"));
		Map<String, Affectation> parIdentifiant = indexerParIdentifiant(contexte);
		java.util.function.Function<String, String> cle = id -> {
			Affectation a = parIdentifiant.get(id);
			return a != null ? a.collaborateurId().toString() : id;
		};
		int dureeMax = properties.getTempsTravail().getDureeMaxSansHoraireHeures();
		Set<UUID> siteIdsContexte = contexte.stream()
				.map(PresencePointage::getSiteId)
				.filter(Objects::nonNull)
				.collect(Collectors.toSet());
		Map<UUID, PresenceSite> sites = siteIdsContexte.isEmpty()
				? Map.of()
				: siteRepository.findAllById(siteIdsContexte).stream()
						.collect(Collectors.toMap(PresenceSite::getId, s -> s));

		// M4 : résoudre aussi les politiques POINTAGE en lot pour éviter de marquer POINTAGE_UNIQUE_PRESENCE en anomalie.
		Map<String, PolitiquePointage> politiquesPointage = Map.of();
		Map<String, java.math.BigDecimal> heuresRefParCollab = Map.of();
		if (reglesPointageService != null && !contexte.isEmpty()) {
			Set<ReglesPointageService.CleCollabSite> couples = contexte.stream()
					.map(p -> new ReglesPointageService.CleCollabSite(cle.apply(p.getCollaborateurId()), p.getSiteId()))
					.collect(Collectors.toCollection(LinkedHashSet::new));
			Map<UUID, Affectation> affectationsParFiche = new LinkedHashMap<>();
			for (Affectation a : parIdentifiant.values()) {
				if (a != null && a.collaborateurId() != null) {
					affectationsParFiche.putIfAbsent(a.collaborateurId(), a);
				}
			}
			LocalDate dateMin = TempsTravailCalcul.dateTunis(min);
			LocalDate dateMax = TempsTravailCalcul.dateTunis(max);
			politiquesPointage = reglesPointageService.resoudreLotPourTempsTravail(
					couples, sites, affectationsParFiche, dateMin, dateMax);
			Set<String> collabsUniques = couples.stream()
					.map(ReglesPointageService.CleCollabSite::collaborateurId)
					.collect(Collectors.toCollection(LinkedHashSet::new));
			heuresRefParCollab = reglesPointageService.heuresJourReference(collabsUniques, dateMax);
		}

		Map<String, PolitiquePointage> finalPolitiquesPointage = politiquesPointage;
		Map<String, java.math.BigDecimal> finalHeuresRef = heuresRefParCollab;
		List<JourTravail> jours = TempsTravailCalcul.regrouper(
				contexte,
				cle,
				dureeMax,
				parametres.delaiGraceRetard(),
				(collabId, sId) -> finalPolitiquesPointage.getOrDefault(
						PolitiquePointage.cle(collabId, sId), PolitiquePointage.STANDARD),
				finalHeuresRef::get);
		Map<String, Integer> ouvertures = jours.isEmpty() ? Map.of() : ouverturesApres(jours, parIdentifiant, cle);
		Instant maintenant = clock.instant();

		Map<UUID, EtatSequencePointage> etats = new HashMap<>();
		for (JourTravail j : jours) {
			if (j.orphelins().isEmpty()) {
				continue;
			}
			PresenceSite site = j.siteId() != null ? sites.get(j.siteId()) : null;
			int tolerance = site != null ? site.getToleranceApresMinutes() : PresenceSite.TOLERANCE_DEFAUT_MINUTES;
			int ouverture = ouvertures.getOrDefault(cleOuverture(j.collaborateur(), j.siteId(), j.jour()), 0);
			boolean enCours = TempsTravailCalcul.etat(j, maintenant, tolerance, ouverture, dureeMax) == EtatJourHeuresSup.EN_COURS;
			Instant derniereSortiePaire = j.paires().stream().map(p -> p.sortie().getServerTs())
					.max(Comparator.naturalOrder()).orElse(null);
			// l'ENTREE finale (après la dernière paire) est la seule qui garde la fenêtre ouverte
			PresencePointage finale = j.orphelins().stream()
					.filter(o -> o.getType() == PointageType.ENTREE
							&& (derniereSortiePaire == null || o.getServerTs().isAfter(derniereSortiePaire)))
					.max(Comparator.comparing(PresencePointage::getServerTs)).orElse(null);
			for (PresencePointage o : j.orphelins()) {
				EtatSequencePointage etat;
				if (o.getType() == PointageType.SORTIE) {
					etat = EtatSequencePointage.SORTIE_SANS_ENTREE;
				} else if (o.getType() == PointageType.ENTREE) {
					if (enCours && o == finale) {
						etat = EtatSequencePointage.EN_COURS;
					} else {
						etat = EtatSequencePointage.ENTREE_SANS_SORTIE;
					}
				} else {
					continue;
				}
				etats.put(o.getId(), etat);
			}
		}
		return etats;
	}

	/** Affectations par identifiant brut des pointages (fiche ou compte) ; carte vide si le référentiel échoue. */
	private Map<String, Affectation> resoudreAffectations(List<PresencePointage> pointages) {
		List<UUID> ids = pointages.stream().map(PresencePointage::getCollaborateurId).distinct()
				.map(TempsTravailService::versUuid).filter(Objects::nonNull).toList();
		Map<String, Affectation> out = new HashMap<>();
		if (ids.isEmpty()) {
			return out;
		}
		try {
			for (Affectation a : referentielClient.affectations(ids)) {
				out.put(a.collaborateurId().toString(), a);
			}
		} catch (PresenceMetierException ex) {
			log.warn("Temps de travail servi sans noms : {}", ex.getMessage());
		}
		return out;
	}

	/**
	 * Ouverture « après » des heures sup validées (D-P17.e), par collaborateur × site × journée : repousse la
	 * fermeture de la fenêtre d'un jour avec horaire. Une requête pour toute la période, pas de N+1.
	 */
	private Map<String, Integer> ouverturesApres(List<JourTravail> jours, Map<String, Affectation> parIdentifiant,
												 java.util.function.Function<String, String> cle) {
		Set<String> pointeurs = new HashSet<>();
		jours.forEach(j -> {
			pointeurs.add(j.collaborateur());
			Affectation a = parIdentifiant.get(j.collaborateur());
			if (a != null && a.compteId() != null) {
				pointeurs.add(a.compteId().toString());
			}
		});
		LocalDate min = jours.stream().map(JourTravail::jour).min(Comparator.naturalOrder()).orElseThrow();
		LocalDate max = jours.stream().map(JourTravail::jour).max(Comparator.naturalOrder()).orElseThrow();
		List<PresenceHeuresSupJour> lignes = heuresSupJourRepository.findAll(
				PresenceHeuresSupJourRepository.comptage(min, max, null, null, null, pointeurs, null, null));
		if (lignes.isEmpty()) {
			return Map.of();
		}
		Map<UUID, PresenceHeuresSupDemande> demandes = demandeRepository
				.findAllById(lignes.stream().map(PresenceHeuresSupJour::getDemandeId).collect(Collectors.toSet())).stream()
				.collect(Collectors.toMap(PresenceHeuresSupDemande::getId, d -> d));
		Map<String, Integer> out = new HashMap<>();
		for (PresenceHeuresSupJour l : lignes) {
			PresenceHeuresSupDemande d = demandes.get(l.getDemandeId());
			if (d == null) {
				continue;
			}
			out.merge(cleOuverture(cle.apply(l.getCollaborateurId()), l.getSiteId(), l.getJournee()),
					d.getOuvertureApresMinutes(), Math::max);
		}
		return out;
	}

	private static String cleOuverture(String collaborateur, UUID siteId, LocalDate jour) {
		return collaborateur + "|" + siteId + "|" + jour;
	}

	// ---- Mise en forme -------------------------------------------------------------------------------------------

	private static LigneDetaillee versLigne(JourTravail j, EtatJourHeuresSup etat, String enCoursJusquA, PresenceSite site, Affectation a) {
		List<PaireDto> paires = j.paires().stream().map(TempsTravailService::versPaire).toList();
		List<PaireDto> pauses = j.pauses().stream().map(TempsTravailService::versPaire).toList();
		List<OrphelinDto> orphelins = j.orphelins().stream()
				.map(o -> new OrphelinDto(o.getType().name(), iso(o.getServerTs()), TempsTravailCalcul.estManuel(o))).toList();
		String direction = a != null ? a.directionLibelle() : null;
		String departement = a != null ? a.departementLibelle() : null;
		String service = a != null ? a.serviceLibelle() : null;
		LigneTempsTravail ligne = new LigneTempsTravail(
				j.collaborateur(),
				a != null ? a.nom() : null,
				a != null ? a.matricule() : null,
				j.siteId(),
				site != null ? site.getCode() : null,
				site != null ? site.getLibelle() : null,
				j.jour(),
				j.premiereEntree() != null ? iso(j.premiereEntree()) : null,
				j.derniereSortie() != null ? iso(j.derniereSortie()) : null,
				paires, orphelins, (int) j.minutes(), etat, direction, departement, service, enCoursJusquA,
				j.retardMinutes(), pauses, (int) j.minutesPause());
		return new LigneDetaillee(ligne, direction, departement, service, j.manuel(), a);
	}

	private static PaireDto versPaire(Paire p) {
		long secondes = java.time.Duration.between(p.entree().getServerTs(), p.sortie().getServerTs()).getSeconds();
		return new PaireDto(iso(p.entree().getServerTs()), iso(p.sortie().getServerTs()),
				TempsTravailCalcul.estManuel(p.entree()), TempsTravailCalcul.estManuel(p.sortie()), (int) (secondes / 60));
	}

	static String iso(Instant instant) {
		return ISO_DECALAGE.format(ZonedDateTime.ofInstant(instant, ClockConfig.ZONE_TUNIS).withNano(0));
	}

	private static UUID versUuid(String texte) {
		try {
			return UUID.fromString(texte);
		} catch (IllegalArgumentException ex) {
			return null;
		}
	}
}
