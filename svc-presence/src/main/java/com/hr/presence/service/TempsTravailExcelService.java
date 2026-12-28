package com.hr.presence.service;

import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.Affectation;
import com.hr.presence.client.ReferentielClient.CalendrierPresence;
import com.hr.presence.client.ReferentielClient.CongeApprouve;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.domain.EtatJourHeuresSup;
import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.repository.PresenceHeuresSupJourRepository;
import com.hr.presence.service.CalculHebdoRegimeService.JourCalcule;
import com.hr.presence.service.CalculHebdoRegimeService.ResultatPeriodeCollaborateur;
import com.hr.presence.service.CalculHebdoRegimeService.StatutJourPresence;
import com.hr.presence.service.CalculHebdoRegimeService.TrancheHebdo;
import com.hr.presence.service.TempsTravailService.LigneAvecJour;
import com.hr.presence.web.PresenceMetierException;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.DefaultIndexedColorMap;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFFormulaEvaluator;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Export Excel (.xlsx) « Pointage MM-YYYY » de la vue « Temps de travail » (mois civil 1er → dernier jour).
 * <p>
 * Colonnes dynamiques (28 à 31 jours réels selon le mois) et vraies formules Excel
 * évaluées par {@link XSSFFormulaEvaluator#evaluateAllFormulaCells(XSSFWorkbook)}.
 */
@Service
public class TempsTravailExcelService {

	public static final int MAX_COLLABORATEURS = 200;
	private static final BigDecimal PLAFOND_MENSUEL_HEURES = new BigDecimal("208.00");

	private static final String[] ENTETES_IDENTITE = {
			"Matricule", "Nom", "Prénom", "Qualification", "Affectation", "MOIS"
	};
	private static final String[] ENTETES_SYNTHESE = {
			"JOUR TRAVAILLE", "TOTAL HN", "HN/SEMAINE", "Absence", "HS 175%", "JF",
			"Observation", "Heures au-delà du plafond", "Heure 100%"
	};

	private final TempsTravailService tempsTravailService;
	private final ReferentielClient referentielClient;
	private final Clock clock;
	private final CalculHebdoRegimeService calculHebdoRegimeService;
	private ReglesTempsTravailService reglesTempsTravailService;

	/** Constructeur rétro-compatible à 5 paramètres (tests unitaires historiques). */
	public TempsTravailExcelService(
			TempsTravailService tempsTravailService,
			CalculHeuresSupService calculHeuresSupService,
			PresenceHeuresSupJourRepository heuresSupJourRepository,
			ReferentielClient referentielClient,
			Clock clock) {
		this(tempsTravailService, calculHeuresSupService, heuresSupJourRepository,
				referentielClient, clock, new CalculHebdoRegimeService(null, null));
	}

	@Autowired
	public TempsTravailExcelService(
			TempsTravailService tempsTravailService,
			CalculHeuresSupService calculHeuresSupService,
			PresenceHeuresSupJourRepository heuresSupJourRepository,
			ReferentielClient referentielClient,
			Clock clock,
			CalculHebdoRegimeService calculHebdoRegimeService) {
		this.tempsTravailService = tempsTravailService;
		this.referentielClient = referentielClient;
		this.clock = clock;
		this.calculHebdoRegimeService = calculHebdoRegimeService;
	}

	@Autowired(required = false)
	public void setReglesTempsTravailService(ReglesTempsTravailService reglesTempsTravailService) {
		this.reglesTempsTravailService = reglesTempsTravailService;
	}

	/** Valide et parse le paramètre {@code mois} ({@code YYYY-MM}) ; lève HTTP 400 sinon. */
	public static YearMonth validerMois(String mois) {
		if (mois == null || mois.isBlank()) {
			throw PresenceMetierException.badRequest("MOIS_OBLIGATOIRE",
					"Le mois (format AAAA-MM) est obligatoire pour exporter le pointage");
		}
		String nettoye = mois.trim();
		if (nettoye.length() != 7 || nettoye.charAt(4) != '-') {
			throw PresenceMetierException.badRequest("MOIS_INVALIDE",
					"Le mois doit être au format AAAA-MM (ex. 2026-10)");
		}
		try {
			return YearMonth.parse(nettoye);
		} catch (DateTimeParseException ex) {
			throw PresenceMetierException.badRequest("MOIS_INVALIDE",
					"Le mois doit être au format AAAA-MM (ex. 2026-10)");
		}
	}

	/** Valide et dédoublonne la liste des collaborateurs ; lève HTTP 400 si vide ou trop longue. */
	public static List<UUID> validerCollaborateurs(List<UUID> collaborateurIds) {
		if (collaborateurIds == null || collaborateurIds.isEmpty()) {
			throw PresenceMetierException.badRequest("COLLABORATEURS_REQUIS",
					"Sélectionnez au moins un collaborateur pour exporter le pointage");
		}
		List<UUID> uniques = new ArrayList<>(new LinkedHashSet<>(
				collaborateurIds.stream().filter(Objects::nonNull).toList()));
		if (uniques.isEmpty()) {
			throw PresenceMetierException.badRequest("COLLABORATEURS_REQUIS",
					"Sélectionnez au moins un collaborateur pour exporter le pointage");
		}
		if (uniques.size() > MAX_COLLABORATEURS) {
			throw PresenceMetierException.badRequest("TROP_DE_COLLABORATEURS",
					"L'export est limité à " + MAX_COLLABORATEURS + " collaborateurs par fichier");
		}
		return List.copyOf(uniques);
	}

	/** Nom du fichier téléchargé : {@code pointage-MM-YYYY.xlsx} (ex. {@code pointage-10-2026.xlsx}). */
	public static String nomFichier(YearMonth ym) {
		return String.format(Locale.ROOT, "pointage-%02d-%04d.xlsx", ym.getMonthValue(), ym.getYear());
	}

	/** Libellé de la feuille et du titre : {@code Pointage MM-YYYY} (ex. {@code Pointage 10-2026}). */
	public static String titreFeuille(YearMonth ym) {
		return String.format(Locale.ROOT, "Pointage %02d-%04d", ym.getMonthValue(), ym.getYear());
	}

	public byte[] exporter(String moisBrut, List<UUID> collaborateurIdsBruts, UUID siteId, UUID uniteId,
						   EtatJourHeuresSup etatFiltre) {
		YearMonth ym = validerMois(moisBrut);
		List<UUID> collaborateurIds = validerCollaborateurs(collaborateurIdsBruts);

		LocalDate debut = ym.atDay(1);
		LocalDate fin = ym.atEndOfMonth();

		// 1. Affectations et métadonnées des collaborateurs demandés
		Map<UUID, Affectation> affectationsParFiche = new LinkedHashMap<>();
		Map<String, UUID> identiteVersFiche = new HashMap<>();
		for (UUID id : collaborateurIds) {
			identiteVersFiche.put(id.toString(), id);
		}
		for (Affectation a : referentielClient.affectations(collaborateurIds)) {
			if (a != null && a.collaborateurId() != null) {
				affectationsParFiche.put(a.collaborateurId(), a);
				identiteVersFiche.put(a.collaborateurId().toString(), a.collaborateurId());
				if (a.compteId() != null) {
					identiteVersFiche.put(a.compteId().toString(), a.collaborateurId());
				}
			}
		}

		// Si un filtre d'unité est fourni, restreindre les collaborateurs exportés à cette unité
		List<UUID> collaborateursRetenus = collaborateurIds;
		if (uniteId != null) {
			Set<UUID> membresUnite = new LinkedHashSet<>();
			for (ReferentielClient.MembreUnite m : referentielClient.membresDeUnite(uniteId)) {
				if (m != null && m.collaborateurId() != null) {
					membresUnite.add(m.collaborateurId());
				}
			}
			collaborateursRetenus = collaborateurIds.stream().filter(membresUnite::contains).toList();
		}

		// 2. Calendrier de présence (jours fériés actifs, congés approuvés)
		CalendrierPresence calendrier = collaborateursRetenus.isEmpty()
				? new CalendrierPresence(List.of("LUN", "MAR", "MER", "JEU", "VEN"), List.of(), List.of())
				: referentielClient.calendrierPresence(collaborateursRetenus, debut, fin);
		Set<LocalDate> joursFeries = calendrier != null && calendrier.joursFeries() != null
				? new LinkedHashSet<>(calendrier.joursFeries())
				: Set.of();
		Map<UUID, List<CongeApprouve>> congesParCollab = new HashMap<>();
		if (calendrier != null && calendrier.conges() != null) {
			for (CongeApprouve c : calendrier.conges()) {
				if (c != null && c.collaborateurId() != null && c.dateDebut() != null && c.dateFin() != null) {
					congesParCollab.computeIfAbsent(c.collaborateurId(), k -> new ArrayList<>()).add(c);
				}
			}
		}

		// 3. Pointages et minutes travaillées par (collaborateurId, jour) sur [debut, fin]
		Set<String> identitesRequetees = new LinkedHashSet<>();
		for (UUID id : collaborateursRetenus) {
			identitesRequetees.add(id.toString());
			Affectation a = affectationsParFiche.get(id);
			if (a != null && a.compteId() != null) {
				identitesRequetees.add(a.compteId().toString());
			}
		}

		Map<UUID, Map<LocalDate, Long>> minutesParCollabJour = new HashMap<>();
		if (!identitesRequetees.isEmpty()) {
			List<LigneAvecJour> lignes = tempsTravailService.calculerAvecJours(
					new LocalDate[] {debut, fin}, identitesRequetees, siteId, etatFiltre);
			for (LigneAvecJour l : lignes) {
				String collabBrut = l.detail().ligne().collaborateurId();
				UUID ficheId = identiteVersFiche.get(collabBrut);
				if (ficheId == null) {
					try {
						ficheId = UUID.fromString(collabBrut);
					} catch (IllegalArgumentException ignored) {
						continue;
					}
				}
				LocalDate jour = l.detail().ligne().jour();
				long minutes = l.detail().ligne().minutesTravaillees();
				minutesParCollabJour.computeIfAbsent(ficheId, k -> new HashMap<>())
						.merge(jour, minutes, Long::sum);
			}
		}

		// 4. Résolution en lot des règles dynamiques TEMPS_TRAVAIL hors transaction (D-P43)
		Map<String, PolitiqueTempsTravail> politiques = Map.of();
		if (reglesTempsTravailService != null && !collaborateursRetenus.isEmpty()) {
			politiques = reglesTempsTravailService.resoudrePolitiques(
					collaborateursRetenus, debut, fin, affectationsParFiche);
		}

		LocalDate aujourdhui = clock.instant().atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
		Map<UUID, ResultatPeriodeCollaborateur> resultatsHebdo = calculerResultatsHebdo(
				collaborateursRetenus, debut, fin, minutesParCollabJour, joursFeries, congesParCollab,
				aujourdhui, politiques);

		if (!politiques.isEmpty()) {
			Map<String, PolitiqueTempsTravail> finalPolitiques = politiques;
			collaborateursRetenus = collaborateursRetenus.stream()
					.filter(id -> politiquePrincipale(id, resultatsHebdo.get(id), finalPolitiques).inclureDansExportExcel())
					.toList();
		}

		return genererClasseur(
				ym,
				debut,
				fin,
				collaborateursRetenus,
				affectationsParFiche,
				resultatsHebdo);
	}

	private static PolitiqueTempsTravail politiquePrincipale(
			UUID collabId,
			ResultatPeriodeCollaborateur res,
			Map<String, PolitiqueTempsTravail> politiques) {
		if (politiques == null || politiques.isEmpty() || collabId == null) {
			return PolitiqueTempsTravail.STANDARD;
		}
		if (res != null && res.jours() != null && !res.jours().isEmpty()) {
			Map<String, Integer> comptage = new LinkedHashMap<>();
			for (JourCalcule jc : res.jours()) {
				if (jc.regime() != null && jc.regime().getCode() != null) {
					comptage.merge(jc.regime().getCode(), 1, Integer::sum);
				}
			}
			String codeMajoritaire = null;
			int max = -1;
			for (Map.Entry<String, Integer> e : comptage.entrySet()) {
				if (e.getValue() > max) {
					max = e.getValue();
					codeMajoritaire = e.getKey();
				}
			}
			if (codeMajoritaire != null) {
				PolitiqueTempsTravail pol = politiques.get(PolitiqueTempsTravail.cle(collabId, codeMajoritaire));
				if (pol != null) {
					return pol;
				}
			}
		}
		String prefixe = collabId + "|";
		for (Map.Entry<String, PolitiqueTempsTravail> e : politiques.entrySet()) {
			if (e.getKey() != null && e.getKey().startsWith(prefixe) && e.getValue() != null) {
				return e.getValue();
			}
		}
		return PolitiqueTempsTravail.STANDARD;
	}

	private Map<UUID, ResultatPeriodeCollaborateur> calculerResultatsHebdo(
			List<UUID> collaborateurs,
			LocalDate debut,
			LocalDate fin,
			Map<UUID, Map<LocalDate, Long>> minutesParCollabJour,
			Set<LocalDate> joursFeries,
			Map<UUID, List<CongeApprouve>> congesParCollab,
			LocalDate aujourdhui,
			Map<String, PolitiqueTempsTravail> politiques) {
		if (collaborateurs.isEmpty()) {
			return Map.of();
		}
		if (calculHebdoRegimeService != null) {
			try {
				return calculHebdoRegimeService.calculerPourCollaborateurs(
						collaborateurs, debut, fin, minutesParCollabJour, joursFeries, congesParCollab,
						aujourdhui, politiques);
			} catch (NullPointerException ignored) {
				// Fallback si instancié sans repositories dans un test unitaire
			}
		}
		CalculHebdoRegimeService fallbackService = new CalculHebdoRegimeService(null, null);
		PresenceRegimeTravail regimeDefaut = regime48hFallback();
		Map<UUID, ResultatPeriodeCollaborateur> out = new LinkedHashMap<>();
		for (UUID id : collaborateurs) {
			out.put(id, fallbackService.calculerCollaborateur(
					id,
					debut, fin,
					minutesParCollabJour.getOrDefault(id, Map.of()),
					joursFeries,
					congesParCollab.getOrDefault(id, List.of()),
					List.of(),
					Map.of(regimeDefaut.getId(), regimeDefaut),
					regimeDefaut,
					aujourdhui,
					politiques));
		}
		return out;
	}

	private static PresenceRegimeTravail regime48hFallback() {
		PresenceRegimeTravail r = new PresenceRegimeTravail();
		r.setId(new UUID(0L, 72L));
		r.setCode("REGIME_48H");
		r.setLibelle("Régime 48 h / semaine");
		r.setModeCalcul(ModeCalculRegime.HEBDOMADAIRE);
		r.setHeuresHebdomadaires(new BigDecimal("48.00"));
		r.setHeuresJourReference(new BigDecimal("8.00"));
		r.setPlafondMensuelHeures(PLAFOND_MENSUEL_HEURES);
		r.setSeuilJourTravailleHeures(new BigDecimal("6.00"));
		r.setJoursOuvres("LUN,MAR,MER,JEU,VEN,SAM");
		r.setGenereHeuresSup(true);
		r.setEstDefaut(true);
		r.setActif(true);
		return r;
	}

	private byte[] genererClasseur(
			YearMonth ym,
			LocalDate debut,
			LocalDate fin,
			List<UUID> collaborateurs,
			Map<UUID, Affectation> affectationsParFiche,
			Map<UUID, ResultatPeriodeCollaborateur> resultatsHebdo) {
		try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			String nomFeuille = titreFeuille(ym);
			Sheet sheet = wb.createSheet(nomFeuille);
			StylesClasseur styles = new StylesClasseur(wb);

			List<LocalDate> datesCycle = new ArrayList<>();
			for (LocalDate d = debut; !d.isAfter(fin); d = d.plusDays(1)) {
				datesCycle.add(d);
			}
			int nJours = datesCycle.size();
			int colDebutJours = ENTETES_IDENTITE.length; // 6 (G)
			int colFinJours = colDebutJours + nJours - 1;
			int colSynthDebut = colFinJours + 1;
			int nbColonnes = colSynthDebut + ENTETES_SYNTHESE.length;

			int colJourTrav = colSynthDebut;
			int colTotalHn = colSynthDebut + 1;
			int colHnSemaine = colSynthDebut + 2;
			int colAbsence = colSynthDebut + 3;
			int colHs175 = colSynthDebut + 4;
			int colJf = colSynthDebut + 5;
			int colObservation = colSynthDebut + 6;
			int colAuDela208 = colSynthDebut + 7;
			int colHeure100 = colSynthDebut + 8;

			// --- Ligne 0 (index 0) : Titre A1:E1 + dimanches en jaune ---
			Row row0 = sheet.createRow(0);
			for (int col = 0; col < nbColonnes; col++) {
				Cell c = row0.createCell(col);
				if (estDimancheColonne(col, colDebutJours, datesCycle)) {
					c.setCellStyle(styles.dimancheEntete);
				}
			}
			Cell titreCell = row0.getCell(0);
			titreCell.setCellValue(nomFeuille);
			titreCell.setCellStyle(styles.titre);
			sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, 4));

			// --- Ligne 1 (index 1) : 208 en colAbsence et colAuDela208 + dimanches en jaune ---
			Row row1 = sheet.createRow(1);
			for (int col = 0; col < nbColonnes; col++) {
				Cell c = row1.createCell(col);
				if (estDimancheColonne(col, colDebutJours, datesCycle)) {
					c.setCellStyle(styles.dimancheEntete);
				}
			}
			Cell cell208Abs = row1.getCell(colAbsence);
			cell208Abs.setCellValue(208);
			cell208Abs.setCellStyle(styles.referenceNombre);

			Cell cell208AuDela = row1.getCell(colAuDela208);
			cell208AuDela.setCellValue(208);
			cell208AuDela.setCellStyle(styles.referenceNombre);

			// --- Ligne 2 (index 2) : en-têtes dynamiques ---
			Row row2 = sheet.createRow(2);
			for (int i = 0; i < ENTETES_IDENTITE.length; i++) {
				ecrireEntete(row2, i, ENTETES_IDENTITE[i], styles.entete);
			}
			for (int i = 0; i < nJours; i++) {
				int col = colDebutJours + i;
				LocalDate d = datesCycle.get(i);
				boolean dim = d.getDayOfWeek() == DayOfWeek.SUNDAY;
				ecrireEntete(row2, col, String.valueOf(d.getDayOfMonth()), dim ? styles.dimancheEntete : styles.entete);
			}
			for (int i = 0; i < ENTETES_SYNTHESE.length; i++) {
				ecrireEntete(row2, colSynthDebut + i, ENTETES_SYNTHESE[i], styles.entete);
			}

			String lettreDebutJours = CellReference.convertNumToColString(colDebutJours);
			String lettreFinJours = CellReference.convertNumToColString(colFinJours);
			String lettreTotalHn = CellReference.convertNumToColString(colTotalHn);
			String lettreHnSemaine = CellReference.convertNumToColString(colHnSemaine);
			String lettreAbsenceRef = CellReference.convertNumToColString(colAbsence);
			String lettreAuDela208 = CellReference.convertNumToColString(colAuDela208);

			// --- Lignes collaborateurs (index >= 3) ---
			String moisIso = ym.atDay(1).toString();
			int rowIdx = 3;
			for (UUID collabId : collaborateurs) {
				Row row = sheet.createRow(rowIdx);
				int excelRow = rowIdx + 1;
				rowIdx++;

				Affectation a = affectationsParFiche.get(collabId);
				ResultatPeriodeCollaborateur res = resultatsHebdo.get(collabId);

				String matricule = a != null && a.matricule() != null ? a.matricule() : "";
				String nom = "";
				if (a != null) {
					if (a.nomFamille() != null && !a.nomFamille().isBlank()) {
						nom = a.nomFamille();
					} else if (a.nom() != null) {
						nom = a.nom();
					}
				}
				String prenom = a != null && a.prenom() != null ? a.prenom() : "";
				String qualification = a != null ? a.qualificationAffichee() : "";
				String affectation = a != null ? a.affectationAffichee() : "";

				ecrireTexte(row, 0, matricule, styles.celluleTexte);
				ecrireTexte(row, 1, nom, styles.celluleTexte);
				ecrireTexte(row, 2, prenom, styles.celluleTexte);
				ecrireTexte(row, 3, qualification, styles.celluleTexte);
				ecrireTexte(row, 4, affectation, styles.celluleTexte);
				ecrireTexte(row, 5, moisIso, styles.celluleCentre);

				// Colonnes jours dynamiques
				Map<LocalDate, JourCalcule> jourParDate = new HashMap<>();
				for (JourCalcule jc : res.jours()) {
					jourParDate.put(jc.date(), jc);
				}

				BigDecimal totalCredits = BigDecimal.ZERO;
				for (int i = 0; i < nJours; i++) {
					int col = colDebutJours + i;
					LocalDate date = datesCycle.get(i);
					Cell cell = row.createCell(col);
					boolean dimanche = date.getDayOfWeek() == DayOfWeek.SUNDAY;
					CellStyle styleNormal = dimanche ? styles.dimancheCellule : styles.celluleCentre;

					JourCalcule jc = jourParDate.get(date);
					if (jc == null) {
						cell.setCellStyle(styleNormal);
						continue;
					}
					if (jc.heuresCreditees().compareTo(BigDecimal.ZERO) > 0) {
						totalCredits = totalCredits.add(jc.heuresCreditees());
					}
					switch (jc.statut()) {
						case TRAVAILLE -> {
							cell.setCellValue(jc.heuresPointees().setScale(2, RoundingMode.HALF_UP).doubleValue());
							cell.setCellStyle(styleNormal);
						}
						case CONGE -> {
							cell.setCellValue("C");
							cell.setCellStyle(styles.congeBleu);
						}
						case JOUR_FERIE -> {
							cell.setCellValue("JF");
							cell.setCellStyle(styleNormal);
						}
						case JOUR_FERIE_EXCLU -> {
							String texte = jc.texteCelluleExcel() != null ? jc.texteCelluleExcel() : "";
							cell.setCellValue(texte.isEmpty() ? "" : neutraliserFormule(texte));
							cell.setCellStyle(styleNormal);
						}
						case REPOS -> {
							cell.setCellValue("RH");
							cell.setCellStyle(styleNormal);
						}
						case FUTUR -> {
							cell.setCellValue("0");
							cell.setCellStyle(styleNormal);
						}
						case ABSENCE -> {
							cell.setCellValue("A");
							cell.setCellStyle(styleNormal);
						}
					}
				}

				String plageJours = lettreDebutJours + excelRow + ":" + lettreFinJours + excelRow;
				long nbSeuilsDistincts = res.jours().stream()
						.map(TempsTravailExcelService::seuilEffectif)
						.distinct()
						.count();

				// 1. JOUR TRAVAILLE : =COUNTIF(G<r>:AK<r>, ">S")[+COUNTIF(...,"JF")][+COUNTIF(...,"C")]
				Cell cJourTrav = row.createCell(colJourTrav);
				boolean inclureJfHomogene = res.jours().stream()
						.map(JourCalcule::inclureJfDansJoursTravaillesEffectif).distinct().count() <= 1;
				boolean inclureCongeHomogene = res.jours().stream()
						.map(JourCalcule::inclureCongeDansJoursTravaillesEffectif).distinct().count() <= 1;
				boolean inclureJf = !res.jours().isEmpty()
						&& res.jours().get(0).inclureJfDansJoursTravaillesEffectif();
				boolean inclureConge = !res.jours().isEmpty()
						&& res.jours().get(0).inclureCongeDansJoursTravaillesEffectif();
				boolean congeNonOuvre = inclureConge && res.jours().stream().anyMatch(j ->
						j.statut() == StatutJourPresence.CONGE
								&& !j.regime().joursOuvresSet().contains(j.date().getDayOfWeek()));
				if (nbSeuilsDistincts <= 1 && inclureJfHomogene && inclureCongeHomogene && !congeNonOuvre) {
					BigDecimal seuilPrincipal = res.jours().isEmpty()
							? new BigDecimal("6.00")
							: seuilEffectif(res.jours().get(0));
					String seuilStr = seuilPrincipal.stripTrailingZeros().toPlainString();
					StringBuilder formule = new StringBuilder();
					formule.append("COUNTIF(").append(plageJours).append(", \">").append(seuilStr).append("\")");
					if (inclureJf) {
						formule.append("+COUNTIF(").append(plageJours).append(", \"JF\")");
						if (res.jfOuvresCreditesNonAffiches() > 0) {
							formule.append("+").append(res.jfOuvresCreditesNonAffiches());
						}
					}
					if (inclureConge) {
						formule.append("+COUNTIF(").append(plageJours).append(", \"C\")");
					}
					cJourTrav.setCellFormula(formule.toString());
				} else {
					cJourTrav.setCellValue(res.joursTravailles());
				}
				cJourTrav.setCellStyle(styles.celluleNombre);

				// 2. TOTAL HN : =SUM(G<r>:AK<r>) (+ crédits C/JF éventuels selon Q2=A)
				Cell cTotalHn = row.createCell(colTotalHn);
				String formuleTotalHn = "SUM(" + plageJours + ")";
				if (totalCredits.compareTo(BigDecimal.ZERO) > 0) {
					formuleTotalHn += "+" + totalCredits.stripTrailingZeros().toPlainString();
				}
				cTotalHn.setCellFormula(formuleTotalHn);
				cTotalHn.setCellStyle(styles.celluleNombre);

				// 3. HN/SEMAINE
				Cell cHnSemaine = row.createCell(colHnSemaine);
				if (res.purForfaitJours()) {
					cHnSemaine.setCellValue(res.heuresNormales().doubleValue());
				} else {
					cHnSemaine.setCellFormula(construireFormuleHnSemaine(
							res.tranches(), jourParDate, datesCycle, colDebutJours, excelRow));
				}
				cHnSemaine.setCellStyle(styles.celluleNombre);

				// 4. Absence
				Cell cAbsence = row.createCell(colAbsence);
				BigDecimal plafondRef = res.plafondMensuelRef();
				String refPlafondFormule = plafondRef.compareTo(PLAFOND_MENSUEL_HEURES) == 0
						? "$" + lettreAbsenceRef + "$2"
						: plafondRef.stripTrailingZeros().toPlainString();
				cAbsence.setCellFormula("MAX(0," + refPlafondFormule + "-" + lettreHnSemaine + excelRow + ")");
				cAbsence.setCellStyle(styles.celluleNombre);

				// 5. HS 175%
				Cell cHs = row.createCell(colHs175);
				BigDecimal ecartBrut = res.totalHnBrut().subtract(res.heuresNormales())
						.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
				boolean aucunJourGenereHs = res.jours().stream().noneMatch(TempsTravailExcelService::genereHsEffectif);
				boolean mixteSansHs = res.jours().stream().anyMatch(j -> !genereHsEffectif(j));
				if (res.purForfaitJours() || aucunJourGenereHs) {
					cHs.setCellValue(0);
				} else if (mixteSansHs || ecartBrut.compareTo(res.heuresSup()) != 0) {
					cHs.setCellValue(res.heuresSup().doubleValue());
				} else {
					cHs.setCellFormula("MAX(0," + lettreTotalHn + excelRow + "-" + lettreHnSemaine + excelRow + ")");
				}
				cHs.setCellStyle(styles.celluleNombre);

				// 6. JF : formule dynamique =COUNTIF(G<r>:AK<r>, "JF")
				Cell cJf = row.createCell(colJf);
				cJf.setCellFormula("COUNTIF(" + plageJours + ", \"JF\")");
				cJf.setCellStyle(styles.celluleNombre);

				// 7. Observation
				ecrireTexte(row, colObservation, res.observationRegimes(), styles.celluleTexte);

				// 8. Heure au dela de 208 & 9. Heure 100%
				Cell cAuDela208 = row.createCell(colAuDela208);
				cAuDela208.setCellStyle(styles.celluleNombre);
				Cell cHeure100 = row.createCell(colHeure100);
				cHeure100.setCellStyle(styles.celluleNombre);
				if (!res.purForfaitJours() && res.heuresNormales().compareTo(plafondRef) > 0) {
					cAuDela208.setCellValue(plafondRef.doubleValue());
					cHeure100.setCellFormula(lettreHnSemaine + excelRow + "-" + lettreAuDela208 + excelRow);
				}
			}

			// Largeurs de colonnes lisibles
			sheet.setColumnWidth(0, 14 * 256);
			sheet.setColumnWidth(1, 18 * 256);
			sheet.setColumnWidth(2, 18 * 256);
			sheet.setColumnWidth(3, 20 * 256);
			sheet.setColumnWidth(4, 18 * 256);
			sheet.setColumnWidth(5, 13 * 256);
			for (int col = colDebutJours; col < colSynthDebut; col++) {
				sheet.setColumnWidth(col, 5 * 256);
			}
			for (int col = colSynthDebut; col < nbColonnes; col++) {
				sheet.setColumnWidth(col, 16 * 256);
			}

			XSSFFormulaEvaluator.evaluateAllFormulaCells(wb);
			wb.write(out);
			return out.toByteArray();
		} catch (IOException ex) {
			throw new IllegalStateException("Erreur lors de la génération du classeur Excel de pointage", ex);
		}
	}

	private static BigDecimal seuilEffectif(JourCalcule j) {
		BigDecimal seuil = j.seuilJourTravailleEffectif() != null
				? j.seuilJourTravailleEffectif()
				: j.regime().getSeuilJourTravailleHeures();
		return (seuil != null ? seuil : new BigDecimal("6.00")).stripTrailingZeros();
	}

	private static boolean genereHsEffectif(JourCalcule j) {
		return j.genereHeuresSupEffectif() != null
				? j.genereHeuresSupEffectif()
				: j.regime().isGenereHeuresSup();
	}

	private static String construireFormuleHnSemaine(
			List<TrancheHebdo> tranches,
			Map<LocalDate, JourCalcule> jourParDate,
			List<LocalDate> datesCycle,
			int colDebutJours,
			int excelRow) {
		Map<LocalDate, Integer> colParDate = new HashMap<>();
		for (int i = 0; i < datesCycle.size(); i++) {
			colParDate.put(datesCycle.get(i), colDebutJours + i);
		}
		List<String> termes = new ArrayList<>();
		for (TrancheHebdo t : tranches) {
			if (!t.contientHebdomadaire()) {
				termes.add(t.hnForfait().stripTrailingZeros().toPlainString());
				continue;
			}
			List<LocalDate> joursHebdo = t.joursHebdomadaires();
			if (joursHebdo == null || joursHebdo.isEmpty()) {
				continue;
			}
			String sommePlage = construireSommePlages(joursHebdo, colParDate, excelRow);

			BigDecimal creditTranche = BigDecimal.ZERO;
			for (LocalDate d : joursHebdo) {
				JourCalcule jc = jourParDate.get(d);
				if (jc != null && jc.heuresCreditees().compareTo(BigDecimal.ZERO) > 0) {
					creditTranche = creditTranche.add(jc.heuresCreditees());
				}
			}
			if (creditTranche.compareTo(BigDecimal.ZERO) > 0) {
				sommePlage = "(" + sommePlage + "+" + creditTranche.stripTrailingZeros().toPlainString() + ")";
			}

			String plafondStr = t.plafondHebdo().stripTrailingZeros().toPlainString();
			String termeHebdo = "IF(" + sommePlage + "<=" + plafondStr + "," + sommePlage + "," + plafondStr + ")";
			if (t.hnForfait().compareTo(BigDecimal.ZERO) > 0) {
				termeHebdo += "+" + t.hnForfait().stripTrailingZeros().toPlainString();
			}
			termes.add(termeHebdo);
		}
		return termes.isEmpty() ? "0" : String.join("+", termes);
	}

	private static String construireSommePlages(
			List<LocalDate> joursHebdo,
			Map<LocalDate, Integer> colParDate,
			int excelRow) {
		List<Integer> cols = joursHebdo.stream()
				.map(colParDate::get)
				.filter(Objects::nonNull)
				.sorted()
				.toList();
		if (cols.isEmpty()) {
			return "0";
		}
		List<String> plages = new ArrayList<>();
		int debut = cols.get(0);
		int fin = debut;
		for (int i = 1; i < cols.size(); i++) {
			int c = cols.get(i);
			if (c == fin + 1) {
				fin = c;
			} else {
				plages.add(plageCol(debut, fin, excelRow));
				debut = c;
				fin = c;
			}
		}
		plages.add(plageCol(debut, fin, excelRow));
		return "SUM(" + String.join(",", plages) + ")";
	}

	private static String plageCol(int debut, int fin, int excelRow) {
		String lDebut = CellReference.convertNumToColString(debut);
		if (debut == fin) {
			return lDebut + excelRow;
		}
		return lDebut + excelRow + ":" + CellReference.convertNumToColString(fin) + excelRow;
	}

	private static void ecrireEntete(Row row, int col, String libelle, CellStyle style) {
		Cell c = row.createCell(col);
		c.setCellValue(libelle);
		c.setCellStyle(style);
	}

	private static boolean estDimancheColonne(int col, int colDebutJours, List<LocalDate> datesCycle) {
		int idx = col - colDebutJours;
		if (idx < 0 || idx >= datesCycle.size()) {
			return false;
		}
		return datesCycle.get(idx).getDayOfWeek() == DayOfWeek.SUNDAY;
	}

	private static void ecrireTexte(Row row, int col, String brut, CellStyle style) {
		Cell cell = row.createCell(col);
		cell.setCellValue(neutraliserFormule(brut));
		cell.setCellStyle(style);
	}

	/** Neutralise l'injection de formules Excel (D-I41) en préfixant par une apostrophe. */
	public static String neutraliserFormule(String valeur) {
		if (valeur == null || valeur.isEmpty()) {
			return "";
		}
		char c = valeur.charAt(0);
		if (c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r') {
			return "'" + valeur;
		}
		return valeur;
	}

	private static final class StylesClasseur {
		final XSSFCellStyle titre;
		final XSSFCellStyle referenceNombre;
		final XSSFCellStyle entete;
		final XSSFCellStyle dimancheEntete;
		final XSSFCellStyle dimancheCellule;
		final XSSFCellStyle congeBleu;
		final XSSFCellStyle celluleTexte;
		final XSSFCellStyle celluleCentre;
		final XSSFCellStyle celluleNombre;

		StylesClasseur(XSSFWorkbook wb) {
			DefaultIndexedColorMap colorMap = new DefaultIndexedColorMap();
			XSSFColor jauneDimanche = new XSSFColor(new byte[] {(byte) 255, (byte) 255, (byte) 0}, colorMap);
			XSSFColor bleuConge = new XSSFColor(new byte[] {(byte) 0, (byte) 176, (byte) 240}, colorMap);
			XSSFColor grisEntete = new XSSFColor(new byte[] {(byte) 217, (byte) 225, (byte) 242}, colorMap);

			XSSFFont policeGras = wb.createFont();
			policeGras.setBold(true);

			XSSFFont policeTitre = wb.createFont();
			policeTitre.setBold(true);
			policeTitre.setFontHeightInPoints((short) 12);

			titre = wb.createCellStyle();
			titre.setFont(policeTitre);
			titre.setAlignment(HorizontalAlignment.CENTER);
			titre.setVerticalAlignment(VerticalAlignment.CENTER);

			referenceNombre = wb.createCellStyle();
			referenceNombre.setFont(policeGras);
			referenceNombre.setAlignment(HorizontalAlignment.CENTER);
			appliquerBordures(referenceNombre);

			entete = wb.createCellStyle();
			entete.setFont(policeGras);
			entete.setAlignment(HorizontalAlignment.CENTER);
			entete.setVerticalAlignment(VerticalAlignment.CENTER);
			entete.setFillForegroundColor(grisEntete);
			entete.setFillPattern(FillPatternType.SOLID_FOREGROUND);
			appliquerBordures(entete);

			dimancheEntete = wb.createCellStyle();
			dimancheEntete.setFont(policeGras);
			dimancheEntete.setAlignment(HorizontalAlignment.CENTER);
			dimancheEntete.setVerticalAlignment(VerticalAlignment.CENTER);
			dimancheEntete.setFillForegroundColor(jauneDimanche);
			dimancheEntete.setFillPattern(FillPatternType.SOLID_FOREGROUND);
			appliquerBordures(dimancheEntete);

			dimancheCellule = wb.createCellStyle();
			dimancheCellule.setAlignment(HorizontalAlignment.CENTER);
			dimancheCellule.setVerticalAlignment(VerticalAlignment.CENTER);
			dimancheCellule.setFillForegroundColor(jauneDimanche);
			dimancheCellule.setFillPattern(FillPatternType.SOLID_FOREGROUND);
			appliquerBordures(dimancheCellule);

			congeBleu = wb.createCellStyle();
			congeBleu.setFont(policeGras);
			congeBleu.setAlignment(HorizontalAlignment.CENTER);
			congeBleu.setVerticalAlignment(VerticalAlignment.CENTER);
			congeBleu.setFillForegroundColor(bleuConge);
			congeBleu.setFillPattern(FillPatternType.SOLID_FOREGROUND);
			appliquerBordures(congeBleu);

			celluleTexte = wb.createCellStyle();
			celluleTexte.setAlignment(HorizontalAlignment.LEFT);
			celluleTexte.setVerticalAlignment(VerticalAlignment.CENTER);
			appliquerBordures(celluleTexte);

			celluleCentre = wb.createCellStyle();
			celluleCentre.setAlignment(HorizontalAlignment.CENTER);
			celluleCentre.setVerticalAlignment(VerticalAlignment.CENTER);
			appliquerBordures(celluleCentre);

			celluleNombre = wb.createCellStyle();
			celluleNombre.setAlignment(HorizontalAlignment.CENTER);
			celluleNombre.setVerticalAlignment(VerticalAlignment.CENTER);
			appliquerBordures(celluleNombre);
		}

		private static void appliquerBordures(XSSFCellStyle style) {
			style.setBorderTop(BorderStyle.THIN);
			style.setBorderBottom(BorderStyle.THIN);
			style.setBorderLeft(BorderStyle.THIN);
			style.setBorderRight(BorderStyle.THIN);
		}
	}
}
