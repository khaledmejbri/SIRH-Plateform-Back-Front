package com.hr.evaluation.service;

import com.hr.evaluation.client.FicheEvaluation;
import com.hr.evaluation.client.ReferentielFicheClient;
import com.hr.evaluation.domain.EvenementAlerteEcart;
import com.hr.evaluation.domain.NiveauAlerte;
import com.hr.evaluation.domain.ReferentielEvaluation;
import com.hr.evaluation.domain.SensEcart;
import com.hr.evaluation.domain.StatutAlerteEcart;
import com.hr.evaluation.entity.AlerteEcart;
import com.hr.evaluation.entity.AlerteEcartHistorique;
import com.hr.evaluation.entity.AlerteEcartLigne;
import com.hr.evaluation.entity.Evaluation;
import com.hr.evaluation.entity.EvaluationAnswer;
import com.hr.evaluation.entity.EvaluationQuestion;
import com.hr.evaluation.repository.AlerteEcartRepository;
import com.hr.evaluation.repository.EvaluationAnswerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Détection et recalcul des alertes d'écart d'étoiles (D-E04 à D-E07, ADR M07 alertes d'écart § 5).
 * <ul>
 *   <li>Source : questions du template TECHNICAL de l'évaluation ; collaborateur = {@code COALESCE(note_collaborateur,
 *       note_attribuee)}, RO = {@code note_manager}.</li>
 *   <li>Détection à la validation du RO (même transaction) ; recalcul à chaque note technique enregistrée ensuite.</li>
 *   <li>La notification n'est jamais envoyée ici : un {@link AlerteEcartANotifierEvent} est publié, traité après
 *       commit.</li>
 * </ul>
 * Les appelants doivent avoir verrouillé l'évaluation ({@code findByIdForUpdate}) : l'ordre des verrous est toujours
 * évaluation puis alerte.
 */
@Service
public class AlerteEcartService {

    private static final Logger log = LoggerFactory.getLogger(AlerteEcartService.class);

    private final AlerteEcartRepository alerteRepository;
    private final EvaluationAnswerRepository answerRepository;
    private final TemplateTechniqueEvaluation templateTechnique;
    private final ReferentielFicheClient ficheClient;
    private final ApplicationEventPublisher eventPublisher;
    private final ParametresEvaluation parametres;
    private ReglesEvaluationsService reglesEvaluationsService;

    public AlerteEcartService(AlerteEcartRepository alerteRepository,
                              EvaluationAnswerRepository answerRepository,
                              TemplateTechniqueEvaluation templateTechnique,
                              ReferentielFicheClient ficheClient,
                              ApplicationEventPublisher eventPublisher,
                              ParametresEvaluation parametres) {
        this.alerteRepository = alerteRepository;
        this.answerRepository = answerRepository;
        this.templateTechnique = templateTechnique;
        this.ficheClient = ficheClient;
        this.eventPublisher = eventPublisher;
        this.parametres = parametres;
    }

    @Autowired(required = false)
    public void setReglesEvaluationsService(ReglesEvaluationsService reglesEvaluationsService) {
        this.reglesEvaluationsService = reglesEvaluationsService;
    }

    /**
     * Calcule le niveau d'alerte d'un écart en appliquant les surcharges dynamiques {@code REGLES_EVALUATIONS}
     * (D-P45) tout en conservant le repli vers {@link ParametresEvaluation#niveau(int)}.
     */
    public String niveauSelonPolitique(int ecart, int noteCollab, int noteRo, PolitiqueEvaluations pol) {
        PolitiqueEvaluations effective = pol != null ? pol : PolitiqueEvaluations.STANDARD;
        boolean urgenceDesactivee = !effective.alerteUrgenteActivee();
        boolean estCasUrgence5vs1 = (noteCollab == 5 && noteRo == 1) || (noteCollab == 1 && noteRo == 5);

        String niveau;
        if (effective.seuilAlerteRouge() != null || effective.seuilAlerteOrange() != null) {
            int seuilRouge = effective.seuilAlerteRouge() != null
                    ? effective.seuilAlerteRouge()
                    : seuilDefaut("ROUGE", 3);
            int seuilOrange = effective.seuilAlerteOrange() != null
                    ? effective.seuilAlerteOrange()
                    : seuilDefaut("ORANGE", 2);
            if (seuilOrange > seuilRouge) {
                seuilOrange = seuilRouge;
            }
            int seuilUrgente = seuilDefaut("URGENTE", 4);
            if (!urgenceDesactivee && urgenteActiveDansParametres() && ecart >= seuilUrgente) {
                niveau = "URGENTE";
            } else if (ecart >= seuilRouge) {
                niveau = "ROUGE";
            } else if (ecart >= seuilOrange) {
                niveau = "ORANGE";
            } else {
                niveau = NiveauAlerte.ALIGNE;
            }
        } else {
            niveau = parametres.niveau(ecart);
        }
        if (urgenceDesactivee && (estCasUrgence5vs1 || "URGENTE".equals(niveau)) && "URGENTE".equals(niveau)) {
            niveau = "ROUGE";
        }
        return niveau;
    }

    /** Notes valides d'une compétence : collaborateur et RO en étoiles 1 à 5. */
    private record Notes(int collaborateur, int ro) {
    }

    /**
     * Données HTTP préchargées hors transaction ({@code FicheEvaluation} collaborateur/supérieur et
     * {@link PolitiqueEvaluations}) afin d'éviter tout appel réseau sous verrou {@code FOR UPDATE} (B7, D-P45).
     */
    public record ContextePrecharge(
            Optional<FicheEvaluation> ficheCollaborateur,
            Optional<FicheEvaluation> ficheSuperieur,
            PolitiqueEvaluations politique) {

        public ContextePrecharge {
            ficheCollaborateur = ficheCollaborateur != null ? ficheCollaborateur : Optional.empty();
            ficheSuperieur = ficheSuperieur != null ? ficheSuperieur : Optional.empty();
            politique = politique != null ? politique : PolitiqueEvaluations.STANDARD;
        }

        public static ContextePrecharge standard() {
            return new ContextePrecharge(Optional.empty(), Optional.empty(), PolitiqueEvaluations.STANDARD);
        }
    }

    // ----------------------------------------------------------------------------------------------------------
    // Détection (D-E06.a)
    // ----------------------------------------------------------------------------------------------------------

    /**
     * Crée l'alerte si au moins une compétence technique a un écart qui atteint le seuil du plus bas niveau actif
     * (2 étoiles par défaut, paramétrable D-R04) ; sinon ne fait rien.
     * Ne recrée jamais une alerte existante (unicité par évaluation).
     */
    @Transactional
    public Optional<AlerteEcart> detecter(Evaluation evaluation) {
        return detecterInterne(evaluation, null);
    }

    /**
     * Variante sans appel HTTP interne : utilise le contexte préchargé hors transaction (B7, D-P45).
     */
    @Transactional
    public Optional<AlerteEcart> detecter(Evaluation evaluation, ContextePrecharge contexte) {
        return detecterInterne(evaluation, contexte != null ? contexte : ContextePrecharge.standard());
    }

    private Optional<AlerteEcart> detecterInterne(Evaluation evaluation, ContextePrecharge contexte) {
        if (alerteRepository.findByEvaluationId(evaluation.getId()).isPresent()) {
            return Optional.empty();
        }
        List<EvaluationQuestion> questions = templateTechnique.questions(evaluation);
        Map<EvaluationQuestion, Notes> notes = notesParQuestion(evaluation, questions);
        if (notes.isEmpty()) {
            return Optional.empty();
        }

        Optional<FicheEvaluation> ficheCollab;
        PolitiqueEvaluations politique;
        if (contexte != null) {
            ficheCollab = contexte.ficheCollaborateur();
            politique = contexte.politique();
        } else {
            ficheCollab = reglesEvaluationsService != null
                    ? fiche(evaluation.getCollaborateurIdentifiant())
                    : null;
            politique = resoudrePolitique(evaluation,
                    ficheCollab != null ? ficheCollab.orElse(null) : null);
        }

        List<Map.Entry<EvaluationQuestion, Notes>> enEcart = notes.entrySet().stream()
                .filter(e -> NiveauAlerte.estAlerte(niveauSelonPolitique(
                        EcartEtoiles.ecart(e.getValue().collaborateur(), e.getValue().ro()),
                        e.getValue().collaborateur(),
                        e.getValue().ro(),
                        politique)))
                .toList();
        if (enEcart.isEmpty()) {
            return Optional.empty();
        }

        Instant maintenant = Instant.now();
        AlerteEcart alerte = new AlerteEcart();
        alerte.setEvaluation(evaluation);
        alerte.setCampagneIdentifiant(evaluation.getCampaign().getId());
        alerte.setCampagneNom(evaluation.getCampaign().getNom());
        alerte.setCollaborateurFicheId(evaluation.getCollaborateurIdentifiant());
        alerte.setCollaborateurCompteId(evaluation.getCollaborateurCompteId());
        alerte.setCollaborateurNom(evaluation.getCollaborateurNom());
        alerte.setSuperieurFicheId(evaluation.getSuperieurIdentifiant());
        alerte.setSuperieurCompteId(evaluation.getSuperieurCompteId());
        alerte.setSuperieurNom(evaluation.getSuperieurNom());
        completerSnapshot(alerte, ficheCollab, contexte != null ? contexte.ficheSuperieur() : null, contexte == null);

        String niveauMax = NiveauAlerte.ALIGNE;
        for (Map.Entry<EvaluationQuestion, Notes> entree : enEcart) {
            AlerteEcartLigne ligne = nouvelleLigne(entree.getKey(), entree.getValue(), maintenant, politique);
            alerte.ajouterLigne(ligne);
            niveauMax = parametres.max(niveauMax, ligne.getNiveauActuel());
        }
        alerte.setNiveauDetection(niveauMax);
        alerte.setNiveauCourant(niveauMax);
        alerte.setNiveauMaxNotifie(niveauMax);
        alerte.setStatut(StatutAlerteEcart.OUVERTE);
        alerte.setDetecteeLe(maintenant);
        alerte.ajouterHistorique(AlerteEcartHistorique.systeme(EvenementAlerteEcart.CREATION,
                null, StatutAlerteEcart.OUVERTE, null, niveauMax));

        // La contrainte d'unicité reste le garde-fou ; le verrou de l'évaluation neutralise la course.
        marquerNiveauxUtilises(alerte);
        AlerteEcart sauvee = alerteRepository.save(alerte);
        publierNotification(sauvee);
        return Optional.of(sauvee);
    }

    // ----------------------------------------------------------------------------------------------------------
    // Recalcul (D-E06.c)
    // ----------------------------------------------------------------------------------------------------------

    /**
     * Appelé après l'enregistrement d'une note (collaborateur ou RO). Sans effet avant la validation du RO
     * ({@code validation_superieur_par} nul) et pour les questions hors template technique.
     */
    @Transactional
    public void recalculerSiNecessaire(Evaluation evaluation, EvaluationQuestion question) {
        recalculerSiNecessaireInterne(evaluation, question, null);
    }

    /**
     * Variante sans appel HTTP interne : utilise le contexte préchargé hors transaction (B7, D-P45).
     */
    @Transactional
    public void recalculerSiNecessaire(
            Evaluation evaluation, EvaluationQuestion question, ContextePrecharge contexte) {
        recalculerSiNecessaireInterne(evaluation, question,
                contexte != null ? contexte : ContextePrecharge.standard());
    }

    private void recalculerSiNecessaireInterne(
            Evaluation evaluation, EvaluationQuestion question, ContextePrecharge contexte) {
        if (evaluation.getValidationSuperieurPar() == null) {
            return;
        }
        List<EvaluationQuestion> questions = templateTechnique.questions(evaluation);
        boolean technique = questions.stream().anyMatch(q -> q.getId().equals(question.getId()));
        if (!technique) {
            return;
        }
        Optional<AlerteEcart> existante = alerteRepository.findByEvaluationIdForUpdate(evaluation.getId());
        if (existante.isEmpty()) {
            detecterInterne(evaluation, contexte); // Q-C : un écart apparu après la validation crée l'alerte
            return;
        }
        recalculer(existante.get(), evaluation, notesParQuestion(evaluation, questions), contexte);
    }

    private void recalculer(
            AlerteEcart alerte,
            Evaluation evaluation,
            Map<EvaluationQuestion, Notes> notes,
            ContextePrecharge contexte) {
        Instant maintenant = Instant.now();
        Optional<FicheEvaluation> ficheCollab;
        PolitiqueEvaluations politique;
        if (contexte != null) {
            ficheCollab = contexte.ficheCollaborateur();
            politique = contexte.politique();
        } else {
            ficheCollab = (reglesEvaluationsService != null)
                    ? fiche(alerte.getCollaborateurFicheId())
                    : null;
            politique = resoudrePolitique(evaluation,
                    ficheCollab != null ? ficheCollab.orElse(null) : null);
        }

        Map<UUID, AlerteEcartLigne> lignes = new HashMap<>();
        for (AlerteEcartLigne ligne : alerte.getLignes()) {
            lignes.put(ligne.getQuestionIdentifiant(), ligne);
        }

        boolean modifie = false;
        for (Map.Entry<EvaluationQuestion, Notes> entree : notes.entrySet()) {
            EvaluationQuestion question = entree.getKey();
            Notes n = entree.getValue();
            int ecart = EcartEtoiles.ecart(n.collaborateur(), n.ro());
            String niveau = niveauSelonPolitique(ecart, n.collaborateur(), n.ro(), politique);
            AlerteEcartLigne ligne = lignes.get(question.getId());
            if (ligne != null) {
                if (ligne.getEtoilesCollaborateurActuelles() != n.collaborateur()
                        || ligne.getEtoilesRoActuelles() != n.ro()) {
                    ligne.setEtoilesCollaborateurActuelles(n.collaborateur());
                    ligne.setEtoilesRoActuelles(n.ro());
                    ligne.setEcartActuel(ecart);
                    ligne.setNiveauActuel(niveau);
                    ligne.setSensActuel(EcartEtoiles.sens(n.collaborateur(), n.ro()));
                    ligne.setModifieeLe(maintenant);
                    modifie = true;
                }
                if (ligne.getEtoilesCollaborateurActuelles() != ligne.getEtoilesCollaborateurDetection()
                        || ligne.getEtoilesRoActuelles() != ligne.getEtoilesRoDetection()) {
                    alerte.setNotesModifieesApresDetection(true); // indicateur collant
                }
            } else if (NiveauAlerte.estAlerte(niveau)) {
                alerte.ajouterLigne(nouvelleLigne(question, n, maintenant, politique));
                alerte.setNotesModifieesApresDetection(true);
                modifie = true;
            }
        }

        String ancien = alerte.getNiveauCourant();
        String nouveau = alerte.getLignes().stream()
                .map(AlerteEcartLigne::getNiveauActuel)
                .reduce(NiveauAlerte.ALIGNE, parametres::max);
        boolean hausse = parametres.comparer(nouveau, ancien) > 0;
        boolean reouverture = false;

        if (hausse && alerte.getStatut() == StatutAlerteEcart.TRAITEE) {
            alerte.ajouterHistorique(AlerteEcartHistorique.systeme(EvenementAlerteEcart.REOUVERTURE_AUTOMATIQUE,
                    StatutAlerteEcart.TRAITEE, StatutAlerteEcart.OUVERTE, ancien, nouveau));
            alerte.setStatut(StatutAlerteEcart.OUVERTE);
            alerte.setConclusion(null); // l'ancienne reste dans l'historique
            reouverture = true;
        } else if (!nouveau.equals(ancien)) {
            alerte.ajouterHistorique(AlerteEcartHistorique.systeme(EvenementAlerteEcart.RECALCUL,
                    alerte.getStatut(), alerte.getStatut(), ancien, nouveau));
        }
        alerte.setNiveauCourant(nouveau);

        boolean notifier = parametres.comparer(nouveau, alerte.getNiveauMaxNotifie()) > 0 || reouverture;
        if (notifier) {
            alerte.setNiveauMaxNotifie(parametres.max(alerte.getNiveauMaxNotifie(), nouveau));
        }

        if (alerte.getCollaborateurMatricule() == null) {
            completerSnapshot(alerte, ficheCollab, contexte != null ? contexte.ficheSuperieur() : null, contexte == null);
        }
        if (modifie || !nouveau.equals(ancien) || reouverture) {
            alerte.setModifieeLe(maintenant);
        }
        marquerNiveauxUtilises(alerte);
        alerteRepository.save(alerte);
        if (notifier) {
            publierNotification(alerte);
        }
    }

    // ----------------------------------------------------------------------------------------------------------
    // Outils
    // ----------------------------------------------------------------------------------------------------------

    private Map<EvaluationQuestion, Notes> notesParQuestion(Evaluation evaluation, List<EvaluationQuestion> questions) {
        Map<EvaluationQuestion, Notes> resultat = new LinkedHashMap<>();
        if (questions.isEmpty()) {
            return resultat;
        }
        Map<UUID, EvaluationAnswer> reponses = new HashMap<>();
        for (EvaluationAnswer reponse : answerRepository.findWithQuestionByEvaluationId(evaluation.getId())) {
            reponses.put(reponse.getQuestion().getId(), reponse);
        }
        for (EvaluationQuestion question : questions) {
            EvaluationAnswer reponse = reponses.get(question.getId());
            if (reponse == null) {
                continue;
            }
            Integer collaborateur = reponse.getNoteCollaborateur() != null
                    ? reponse.getNoteCollaborateur() : reponse.getNoteAttribuee();
            Integer ro = reponse.getNoteManager();
            if (collaborateur == null || ro == null) {
                continue; // une des deux notes manque : compétence ignorée
            }
            if (!EcartEtoiles.estEtoilesValide(collaborateur) || !EcartEtoiles.estEtoilesValide(ro)) {
                log.warn("Évaluation {} : note hors 1-5 ignorée sur la question {} (collaborateur={}, ro={})",
                        evaluation.getId(), question.getId(), collaborateur, ro);
                continue;
            }
            resultat.put(question, new Notes(collaborateur, ro));
        }
        return resultat;
    }

    private AlerteEcartLigne nouvelleLigne(
            EvaluationQuestion question, Notes n, Instant maintenant, PolitiqueEvaluations politique) {
        int ecart = EcartEtoiles.ecart(n.collaborateur(), n.ro());
        String niveau = niveauSelonPolitique(ecart, n.collaborateur(), n.ro(), politique);
        SensEcart sens = EcartEtoiles.sens(n.collaborateur(), n.ro());
        AlerteEcartLigne ligne = new AlerteEcartLigne();
        ligne.setQuestionIdentifiant(question.getId());
        ligne.setCompetenceLibelle(question.getLibelle());
        ligne.setOrdre(question.getOrdre());
        ligne.setEtoilesCollaborateurDetection(n.collaborateur());
        ligne.setEtoilesRoDetection(n.ro());
        ligne.setEcartDetection(ecart);
        ligne.setNiveauDetection(niveau);
        ligne.setSensDetection(sens);
        ligne.setEtoilesCollaborateurActuelles(n.collaborateur());
        ligne.setEtoilesRoActuelles(n.ro());
        ligne.setEcartActuel(ecart);
        ligne.setNiveauActuel(niveau);
        ligne.setSensActuel(sens);
        ligne.setDetecteeLe(maintenant);
        return ligne;
    }

    /**
     * Matricule, unité et comptes manquants lus au référentiel. Référentiel indisponible : l'alerte est créée quand
     * même (champs nuls, avertissement).
     */
    private void completerSnapshot(
            AlerteEcart alerte,
            Optional<FicheEvaluation> fichePrechargee,
            Optional<FicheEvaluation> ficheSuperieurPrechargee,
            boolean autoriserHttp) {
        Optional<FicheEvaluation> ficheCollab = fichePrechargee != null
                ? fichePrechargee
                : (autoriserHttp ? fiche(alerte.getCollaborateurFicheId()) : Optional.empty());
        ficheCollab.ifPresent(f -> {
            alerte.setCollaborateurMatricule(f.matricule());
            alerte.setCollaborateurUniteId(f.uniteIdentifiant());
            alerte.setCollaborateurUniteLibelle(f.uniteLibelle());
            if (alerte.getCollaborateurCompteId() == null) {
                alerte.setCollaborateurCompteId(f.compteUtilisateurId());
            }
            if (alerte.getCollaborateurNom() == null) {
                alerte.setCollaborateurNom(f.nomComplet());
            }
        });
        if (alerte.getSuperieurCompteId() == null || alerte.getSuperieurNom() == null) {
            Optional<FicheEvaluation> ficheSuperieur = ficheSuperieurPrechargee != null
                    ? ficheSuperieurPrechargee
                    : (autoriserHttp ? fiche(alerte.getSuperieurFicheId()) : Optional.empty());
            ficheSuperieur.ifPresent(f -> {
                if (alerte.getSuperieurCompteId() == null) {
                    alerte.setSuperieurCompteId(f.compteUtilisateurId());
                }
                if (alerte.getSuperieurNom() == null) {
                    alerte.setSuperieurNom(f.nomComplet());
                }
            });
        }
    }

    private PolitiqueEvaluations resoudrePolitique(Evaluation evaluation, FicheEvaluation fiche) {
        if (reglesEvaluationsService == null) {
            return PolitiqueEvaluations.STANDARD;
        }
        String typeCampagne = (evaluation.getCampaign() != null && evaluation.getCampaign().getType() != null)
                ? evaluation.getCampaign().getType().name()
                : null;
        try {
            PolitiqueEvaluations pol = reglesEvaluationsService.resoudrePourEvaluation(typeCampagne, fiche);
            return pol != null ? pol : PolitiqueEvaluations.STANDARD;
        } catch (RuntimeException ex) {
            log.warn("Résolution REGLES_EVALUATIONS impossible pour l'évaluation {} : {}",
                    evaluation.getId(), ex.getClass().getSimpleName());
            return PolitiqueEvaluations.STANDARD;
        }
    }

    private int seuilDefaut(String code, int repli) {
        int s = parametres.seuil(code);
        return s > 0 ? s : repli;
    }

    private boolean urgenteActiveDansParametres() {
        List<NiveauAlerte> actifs = parametres.niveauxActifs();
        if (actifs.isEmpty()) {
            return true;
        }
        return actifs.stream().anyMatch(n -> "URGENTE".equals(n.code()));
    }

    private Optional<FicheEvaluation> fiche(UUID ficheId) {
        try {
            return ficheClient.ficheEvaluation(ficheId);
        } catch (RuntimeException ex) {
            log.warn("Fiche {} illisible au référentiel (snapshot d'alerte incomplet) : {}", ficheId, ex.getMessage());
            return Optional.empty();
        }
    }

    /** Marque collante D-R02.d : tout niveau porté par l'alerte ou ses lignes devient « déjà utilisé » (même transaction). */
    private void marquerNiveauxUtilises(AlerteEcart alerte) {
        Set<String> codes = new java.util.LinkedHashSet<>();
        codes.add(alerte.getNiveauDetection());
        codes.add(alerte.getNiveauCourant());
        codes.add(alerte.getNiveauMaxNotifie());
        alerte.getLignes().forEach(l -> {
            codes.add(l.getNiveauDetection());
            codes.add(l.getNiveauActuel());
        });
        codes.forEach(code -> parametres.marquerUtilise(ReferentielEvaluation.NIVEAU_ALERTE, code));
    }

    private void publierNotification(AlerteEcart alerte) {
        List<AlerteEcartLigne> enEcart = alerte.getLignes().stream()
                .filter(l -> NiveauAlerte.estAlerte(l.getNiveauActuel()))
                .toList();
        int ecartMax = enEcart.stream().mapToInt(AlerteEcartLigne::getEcartActuel).max().orElse(0);
        Set<UUID> exclus = new HashSet<>();
        if (alerte.getCollaborateurCompteId() != null) {
            exclus.add(alerte.getCollaborateurCompteId());
        }
        if (alerte.getSuperieurCompteId() != null) {
            exclus.add(alerte.getSuperieurCompteId());
        }
        eventPublisher.publishEvent(new AlerteEcartANotifierEvent(
                alerte.getId(),
                alerte.getNiveauCourant(),
                parametres.libelleNiveau(alerte.getNiveauCourant()),
                alerte.getCollaborateurNom(),
                alerte.getCampagneNom(),
                enEcart.size(),
                ecartMax,
                Set.copyOf(exclus)));
    }
}
