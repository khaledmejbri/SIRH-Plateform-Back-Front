package com.hr.evaluation.service;

import com.hr.evaluation.domain.EvaluationCampaignStatus;
import com.hr.evaluation.domain.SkillLevel;
import com.hr.evaluation.domain.StatutEvaluationRh;
import com.hr.evaluation.dto.EvaluationAnswerRequest;
import com.hr.evaluation.entity.Evaluation;
import com.hr.evaluation.entity.EvaluationCampaign;
import com.hr.evaluation.kafka.EvaluationEventPublisher;
import com.hr.evaluation.repository.EvaluationAnswerRepository;
import com.hr.evaluation.repository.EvaluationCampaignRepository;
import com.hr.evaluation.repository.EvaluationQuestionRepository;
import com.hr.evaluation.repository.EvaluationRepository;
import com.hr.evaluation.repository.EvaluationTemplateRepository;
import com.hr.evaluation.repository.SkillAnswerRepository;
import com.hr.evaluation.repository.TechnicalQuestionRepository;
import com.hr.evaluation.web.EvaluationMetierException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests de garde-fou sur la mutation des évaluations clôturées et les bornes de note (SIRH-BUG-004).
 */
@ExtendWith(MockitoExtension.class)
class EvaluationWorkflowMutationGuardTest {

    @Mock private EvaluationRepository evaluationRepository;
    @Mock private EvaluationCampaignRepository campaignRepository;
    @Mock private EvaluationAnswerRepository answerRepository;
    @Mock private SkillAnswerRepository skillAnswerRepository;
    @Mock private EvaluationQuestionRepository questionRepository;
    @Mock private TechnicalQuestionRepository technicalQuestionRepository;
    @Mock private EvaluationTemplateRepository templateRepository;
    @Mock private EvaluationScoringService scoringService;
    @Mock private EvaluationEventPublisher eventPublisher;
    @Mock private AlerteEcartService alerteEcartService;

    private EvaluationWorkflowService service;
    private Validator validator;

    @BeforeEach
    void setUp() {
        service = new EvaluationWorkflowService(
                evaluationRepository, campaignRepository, answerRepository,
                skillAnswerRepository, questionRepository, technicalQuestionRepository,
                templateRepository, scoringService, eventPublisher, alerteEcartService);
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @Test
    void noteHorsBornes_rejeteeParValidation() {
        EvaluationAnswerRequest noteZero = new EvaluationAnswerRequest();
        noteZero.setQuestionId(UUID.randomUUID().toString());
        noteZero.setReponse("Réponse");
        noteZero.setNote(0);

        Set<ConstraintViolation<EvaluationAnswerRequest>> violationsZero = validator.validate(noteZero);
        assertThat(violationsZero).hasSize(1);
        assertThat(violationsZero.iterator().next().getPropertyPath().toString()).isEqualTo("note");

        EvaluationAnswerRequest noteSix = new EvaluationAnswerRequest();
        noteSix.setQuestionId(UUID.randomUUID().toString());
        noteSix.setReponse("Réponse");
        noteSix.setNote(6);

        Set<ConstraintViolation<EvaluationAnswerRequest>> violationsSix = validator.validate(noteSix);
        assertThat(violationsSix).hasSize(1);
        assertThat(violationsSix.iterator().next().getPropertyPath().toString()).isEqualTo("note");

        EvaluationAnswerRequest noteValide = new EvaluationAnswerRequest();
        noteValide.setQuestionId(UUID.randomUUID().toString());
        noteValide.setReponse("Réponse");
        noteValide.setNote(5);
        assertThat(validator.validate(noteValide)).isEmpty();
    }

    @Test
    void repondreSurEvaluationValidee_leve409Conflict() {
        UUID evalId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        Evaluation eval = new Evaluation();
        eval.setId(evalId);
        eval.setStatut(StatutEvaluationRh.VALIDEE);

        when(evaluationRepository.findByIdWithCampaign(evalId)).thenReturn(Optional.of(eval));

        assertThatThrownBy(() -> service.repondreQuestionCollaborateur(evalId, questionId, "Texte", 4))
                .isInstanceOfSatisfying(EvaluationMetierException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(409);
                    assertThat(e.getCode()).isEqualTo("EVALUATION_CLOTUREE");
                });

        assertThatThrownBy(() -> service.repondreQuestionManager(evalId, questionId, "Texte", "Com", 4))
                .isInstanceOfSatisfying(EvaluationMetierException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(409);
                    assertThat(e.getCode()).isEqualTo("EVALUATION_CLOTUREE");
                });

        assertThatThrownBy(() -> service.evaluerCompetenceTechnique(evalId, questionId, SkillLevel.EXPERT, "Com"))
                .isInstanceOfSatisfying(EvaluationMetierException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(409);
                    assertThat(e.getCode()).isEqualTo("EVALUATION_CLOTUREE");
                });

        assertThatThrownBy(() -> service.evaluerCompetenceTechniqueManager(evalId, questionId, SkillLevel.EXPERT, "Com"))
                .isInstanceOfSatisfying(EvaluationMetierException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(409);
                    assertThat(e.getCode()).isEqualTo("EVALUATION_CLOTUREE");
                });

        verifyNoInteractions(answerRepository, skillAnswerRepository);
    }

    @Test
    void repondreSurCampagneTerminee_leve409Conflict() {
        UUID evalId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        EvaluationCampaign campaign = new EvaluationCampaign();
        campaign.setStatut(EvaluationCampaignStatus.TERMINEE);

        Evaluation eval = new Evaluation();
        eval.setId(evalId);
        eval.setStatut(StatutEvaluationRh.EN_ATTENTE_VALIDATION_CROISEE);
        eval.setCampaign(campaign);

        when(evaluationRepository.findByIdWithCampaign(evalId)).thenReturn(Optional.of(eval));

        assertThatThrownBy(() -> service.repondreQuestionCollaborateur(evalId, questionId, "Texte", 3))
                .isInstanceOfSatisfying(EvaluationMetierException.class, e -> {
                    assertThat(e.getHttpStatus()).isEqualTo(409);
                    assertThat(e.getCode()).isEqualTo("CAMPAGNE_CLOTUREE");
                });
    }
}
