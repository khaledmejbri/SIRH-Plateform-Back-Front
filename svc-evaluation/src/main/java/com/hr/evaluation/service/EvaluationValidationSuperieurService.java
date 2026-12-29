package com.hr.evaluation.service;

import com.hr.evaluation.client.FicheEvaluation;
import com.hr.evaluation.client.ReferentielFicheClient;
import com.hr.evaluation.domain.StatutEvaluationRh;
import com.hr.evaluation.entity.Evaluation;
import com.hr.evaluation.entity.EvaluationAnswer;
import com.hr.evaluation.entity.EvaluationQuestion;
import com.hr.evaluation.repository.EvaluationAnswerRepository;
import com.hr.evaluation.repository.EvaluationRepository;
import com.hr.evaluation.security.IdentiteAppelant;
import com.hr.evaluation.web.EvaluationMetierException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Validation de l'évaluation par le RO (D-E10, SCRUM-56). Ordre strict dans une transaction : 404, 403, (déjà validée
 * → 200 sans effet), 409, 422, puis pose de la validation et détection des alertes d'écart (D-E06). Le score /20 et la
 * couleur d'alerte existante (C-M07-04) ne sont pas recalculés. Aucune notification au collaborateur ni au RO.
 */
@Service
public class EvaluationValidationSuperieurService {

    private static final Logger log = LoggerFactory.getLogger(EvaluationValidationSuperieurService.class);

    public static final String EVALUATION_INTROUVABLE = "EVALUATION_INTROUVABLE";
    public static final String PAS_RO_EVALUATION = "PAS_RO_EVALUATION";
    public static final String COLLABORATEUR_NON_VALIDE = "COLLABORATEUR_NON_VALIDE";
    public static final String COMPETENCES_NON_NOTEES = "COMPETENCES_NON_NOTEES";

    private final EvaluationRepository evaluationRepository;
    private final EvaluationAnswerRepository answerRepository;
    private final TemplateTechniqueEvaluation templateTechnique;
    private final AlerteEcartService alerteEcartService;
    private ReferentielFicheClient ficheClient;
    private ReglesEvaluationsService reglesEvaluationsService;
    private TransactionTemplate txLecture;
    private TransactionTemplate txEcriture;

    public EvaluationValidationSuperieurService(EvaluationRepository evaluationRepository,
                                                EvaluationAnswerRepository answerRepository,
                                                TemplateTechniqueEvaluation templateTechnique,
                                                AlerteEcartService alerteEcartService) {
        this.evaluationRepository = evaluationRepository;
        this.answerRepository = answerRepository;
        this.templateTechnique = templateTechnique;
        this.alerteEcartService = alerteEcartService;
    }

    @Autowired(required = false)
    public void setFicheClient(ReferentielFicheClient ficheClient) {
        this.ficheClient = ficheClient;
    }

    @Autowired(required = false)
    public void setReglesEvaluationsService(ReglesEvaluationsService reglesEvaluationsService) {
        this.reglesEvaluationsService = reglesEvaluationsService;
    }

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        if (transactionManager != null) {
            TransactionTemplate lecture = new TransactionTemplate(transactionManager);
            lecture.setReadOnly(true);
            this.txLecture = lecture;
            this.txEcriture = new TransactionTemplate(transactionManager);
        } else {
            this.txLecture = null;
            this.txEcriture = null;
        }
    }

    private record MetaPrechargement(
            UUID collabFicheId,
            UUID superieurFicheId,
            boolean besoinFicheSuperieur,
            String typeCampagne) {
    }

    /** État de validation pour l'écran du RO (mêmes contrôles 404 puis 403 que la validation). */
    public record EtatValidation(
            UUID evaluationId,
            boolean dejaValidee,
            boolean collaborateurAValide,
            boolean avecCompetencesTechniques,
            List<CompetenceManquante> competencesManquantes,
            int nbCompetencesManquantes,
            boolean peutValider) {
    }

    public record CompetenceManquante(UUID questionId, String libelle) {
    }

    /**
     * Valide l'évaluation par le RO. Précharge hors transaction la fiche collaborateur/supérieur et la politique
     * {@code REGLES_EVALUATIONS} avant la transaction verrouillée {@code FOR UPDATE} (B7, D-P45).
     */
    public Evaluation validerParSuperieur(UUID evaluationId, IdentiteAppelant appelant) {
        boolean prechargementActive = ficheClient != null || reglesEvaluationsService != null;
        AlerteEcartService.ContextePrecharge contexte = null;
        if (prechargementActive) {
            MetaPrechargement meta = executerEnLecture(() -> {
                Evaluation ev = evaluationRepository.findByIdWithCampaign(evaluationId)
                        .orElseThrow(() -> introuvable(evaluationId));
                exigerSuperieur(ev, appelant);
                if (ev.getValidationSuperieurLe() != null || ev.getValidationCollaborateurLe() == null) {
                    return null;
                }
                String typeCampagne = (ev.getCampaign() != null && ev.getCampaign().getType() != null)
                        ? ev.getCampaign().getType().name()
                        : null;
                boolean besoinSuperieur = ev.getSuperieurCompteId() == null || ev.getSuperieurNom() == null;
                return new MetaPrechargement(
                        ev.getCollaborateurIdentifiant(),
                        ev.getSuperieurIdentifiant(),
                        besoinSuperieur,
                        typeCampagne);
            });
            if (meta != null) {
                contexte = prechargerContexte(meta);
            }
        }

        AlerteEcartService.ContextePrecharge contexteFinal = contexte;
        return executerEnEcriture(() -> {
            Evaluation evaluation = chargerVerrouillee(evaluationId);
            exigerSuperieur(evaluation, appelant);

            if (evaluation.getValidationSuperieurLe() != null) {
                return evaluation; // 2e appel : 200, rien ne change
            }
            if (evaluation.getValidationCollaborateurLe() == null) {
                throw EvaluationMetierException.conflict(COLLABORATEUR_NON_VALIDE,
                        "Le collaborateur n'a pas encore validé son évaluation.");
            }
            List<EvaluationQuestion> questions = templateTechnique.questions(evaluation);
            List<CompetenceManquante> manquantes = competencesManquantes(evaluation, questions);
            if (!manquantes.isEmpty()) {
                List<Map<String, Object>> liste = new ArrayList<>();
                for (CompetenceManquante m : manquantes) {
                    Map<String, Object> ligne = new LinkedHashMap<>();
                    ligne.put("questionId", m.questionId().toString());
                    ligne.put("libelle", m.libelle());
                    liste.add(ligne);
                }
                throw EvaluationMetierException.unprocessable(COMPETENCES_NON_NOTEES,
                        "Toutes les compétences techniques doivent être notées.",
                        Map.of("competencesManquantes", liste));
            }

            evaluation.setValidationSuperieurLe(Instant.now());
            evaluation.setValidationSuperieurPar(appelant.compteJwtObligatoire());
            evaluation.setStatut(StatutEvaluationRh.VALIDEE); // collaborateur et RO ont validé
            Evaluation sauvee = evaluationRepository.save(evaluation);
            if (prechargementActive) {
                alerteEcartService.detecter(sauvee,
                        contexteFinal != null ? contexteFinal : AlerteEcartService.ContextePrecharge.standard());
            } else {
                alerteEcartService.detecter(sauvee);
            }
            return sauvee;
        });
    }

    private AlerteEcartService.ContextePrecharge prechargerContexte(MetaPrechargement meta) {
        Optional<FicheEvaluation> ficheCollab = lireFiche(meta.collabFicheId());
        Optional<FicheEvaluation> ficheSuperieur = meta.besoinFicheSuperieur()
                ? lireFiche(meta.superieurFicheId())
                : Optional.empty();
        PolitiqueEvaluations politique = PolitiqueEvaluations.STANDARD;
        if (reglesEvaluationsService != null) {
            try {
                PolitiqueEvaluations resolue = reglesEvaluationsService.resoudrePourEvaluation(
                        meta.typeCampagne(), ficheCollab.orElse(null));
                if (resolue != null) {
                    politique = resolue;
                }
            } catch (RuntimeException ex) {
                log.warn("Préchargement REGLES_EVALUATIONS impossible pour fiche {} : {}",
                        meta.collabFicheId(), ex.getClass().getSimpleName());
            }
        }
        return new AlerteEcartService.ContextePrecharge(ficheCollab, ficheSuperieur, politique);
    }

    private Optional<FicheEvaluation> lireFiche(UUID ficheId) {
        if (ficheClient == null || ficheId == null) {
            return Optional.empty();
        }
        try {
            return ficheClient.ficheEvaluation(ficheId);
        } catch (RuntimeException ex) {
            log.warn("Fiche {} illisible au référentiel (préchargement hors transaction) : {}",
                    ficheId, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private <T> T executerEnLecture(Supplier<T> action) {
        return txLecture != null ? txLecture.execute(s -> action.get()) : action.get();
    }

    private <T> T executerEnEcriture(Supplier<T> action) {
        return txEcriture != null ? txEcriture.execute(s -> action.get()) : action.get();
    }

    @Transactional(readOnly = true)
    public EtatValidation etatValidationSuperieur(UUID evaluationId, IdentiteAppelant appelant) {
        Evaluation evaluation = evaluationRepository.findByIdWithCampaign(evaluationId)
                .orElseThrow(() -> introuvable(evaluationId));
        exigerSuperieur(evaluation, appelant);

        List<EvaluationQuestion> questions = templateTechnique.questions(evaluation);
        List<CompetenceManquante> manquantes = competencesManquantes(evaluation, questions);
        boolean deja = evaluation.getValidationSuperieurLe() != null;
        boolean collaborateur = evaluation.getValidationCollaborateurLe() != null;
        return new EtatValidation(evaluation.getId(), deja, collaborateur, !questions.isEmpty(),
                manquantes, manquantes.size(), !deja && collaborateur && manquantes.isEmpty());
    }

    private Evaluation chargerVerrouillee(UUID evaluationId) {
        evaluationRepository.findByIdForUpdate(evaluationId).orElseThrow(() -> introuvable(evaluationId));
        return evaluationRepository.findByIdWithCampaign(evaluationId).orElseThrow(() -> introuvable(evaluationId));
    }

    private static void exigerSuperieur(Evaluation evaluation, IdentiteAppelant appelant) {
        if (!appelant.estSuperieur(evaluation)) {
            throw EvaluationMetierException.forbidden(PAS_RO_EVALUATION,
                    "Vous n'êtes pas le responsable de cette évaluation.");
        }
    }

    private static EvaluationMetierException introuvable(UUID evaluationId) {
        return EvaluationMetierException.notFound(EVALUATION_INTROUVABLE, "Évaluation introuvable");
    }

    private List<CompetenceManquante> competencesManquantes(Evaluation evaluation, List<EvaluationQuestion> questions) {
        if (questions.isEmpty()) {
            return List.of();
        }
        Map<UUID, EvaluationAnswer> reponses = new HashMap<>();
        for (EvaluationAnswer reponse : answerRepository.findWithQuestionByEvaluationId(evaluation.getId())) {
            reponses.put(reponse.getQuestion().getId(), reponse);
        }
        List<CompetenceManquante> manquantes = new ArrayList<>();
        for (EvaluationQuestion question : questions) {
            EvaluationAnswer reponse = reponses.get(question.getId());
            if (reponse == null || reponse.getNoteManager() == null) {
                manquantes.add(new CompetenceManquante(question.getId(), question.getLibelle()));
            }
        }
        return manquantes;
    }
}
