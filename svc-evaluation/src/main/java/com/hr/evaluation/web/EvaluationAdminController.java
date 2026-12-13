package com.hr.evaluation.web;

import com.hr.evaluation.domain.EvaluationCampaignStatus;
import com.hr.evaluation.domain.EvaluationCampaignType;
import com.hr.evaluation.domain.QuestionType;
import com.hr.evaluation.domain.StatutEvaluationRh;
import com.hr.evaluation.dto.*;
import com.hr.evaluation.entity.*;
import com.hr.evaluation.repository.*;
import com.hr.evaluation.security.EvaluationAccessService;
import com.hr.evaluation.service.EvaluationCampaignService;
import com.hr.evaluation.service.EvaluationDetailService;
import com.hr.evaluation.service.EvaluationScoringService;
import com.hr.evaluation.service.EvaluationTemplateService;
import com.hr.evaluation.service.EvaluationWorkflowService;
import com.hr.evaluation.service.TechnicalTemplateService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Admin/RH Controller for evaluation management.
 * Lecture : RH | DIRECTION | ADMIN. Écriture campagnes/templates : RH | ADMIN.
 */
@RestController
@RequestMapping("/api/rh/v1/admin/evaluations")
@PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_LECTURE)
public class EvaluationAdminController {

    private final EvaluationCampaignService campaignService;
    private final EvaluationTemplateService templateService;
    private final TechnicalTemplateService technicalTemplateService;
    private final EvaluationWorkflowService workflowService;
    private final com.hr.evaluation.service.TemplateService enhancedTemplateService;
    private final EvaluationScoringService scoringService;
    private final EvaluationRepository evaluationRepository;
    private final EvaluationCampaignRepository campaignRepository;
    private final EvaluationAccessService evaluationAccess;
    private final Validator validator;
    private final com.hr.evaluation.service.EvaluationAnalyseAdminService analyseAdminService;
    private final EvaluationDetailService detailService;

    public EvaluationAdminController(
            EvaluationCampaignService campaignService,
            EvaluationTemplateService templateService,
            TechnicalTemplateService technicalTemplateService,
            EvaluationWorkflowService workflowService,
            com.hr.evaluation.service.TemplateService enhancedTemplateService,
            EvaluationScoringService scoringService,
            EvaluationRepository evaluationRepository,
            EvaluationCampaignRepository campaignRepository,
            EvaluationAccessService evaluationAccess,
            Validator validator,
            com.hr.evaluation.service.EvaluationAnalyseAdminService analyseAdminService,
            EvaluationDetailService detailService) {
        this.campaignService = campaignService;
        this.templateService = templateService;
        this.technicalTemplateService = technicalTemplateService;
        this.workflowService = workflowService;
        this.enhancedTemplateService = enhancedTemplateService;
        this.scoringService = scoringService;
        this.evaluationRepository = evaluationRepository;
        this.campaignRepository = campaignRepository;
        this.evaluationAccess = evaluationAccess;
        this.validator = validator;
        this.analyseAdminService = analyseAdminService;
        this.detailService = detailService;
    }

    private void valider(Object requete) {
        Set<ConstraintViolation<Object>> violations = validator.validate(requete);
        if (!violations.isEmpty()) {
            StringBuilder details = new StringBuilder("Champs invalides: ");
            violations.stream()
                    .sorted(java.util.Comparator.comparing(v -> v.getPropertyPath().toString()))
                    .forEach(v -> details.append(v.getPropertyPath()).append(" - ").append(v.getMessage()).append("; "));
            throw EvaluationMetierException.badRequest("VALIDATION_ERROR", details.toString());
        }
    }

    // ========== CAMPAIGN MANAGEMENT ==========

    @GetMapping("/campaigns")
    public ResponseEntity<List<Map<String, Object>>> listCampaigns(
            @RequestParam(required = false) EvaluationCampaignStatus statut) {
        
        List<EvaluationCampaign> campaigns = campaignService.listerCampagnes(statut);
        List<Map<String, Object>> response = new ArrayList<>();
        
        for (EvaluationCampaign campaign : campaigns) {
            Map<String, Object> campaignMap = new HashMap<>();
            campaignMap.put("identifiant", campaign.getId().toString());
            campaignMap.put("nom", campaign.getNom());
            campaignMap.put("description", campaign.getDescription());
            campaignMap.put("type", campaign.getType().name());
            campaignMap.put("statut", campaign.getStatut().name());
            campaignMap.put("annee", campaign.getAnnee());
            campaignMap.put("moisDebut", campaign.getMoisDebut());
            campaignMap.put("moisFin", campaign.getMoisFin());
            campaignMap.put("dateDebut", campaign.getDateDebut());
            campaignMap.put("dateFin", campaign.getDateFin());
            campaignMap.put("jourDebut", campaign.getJourDebut());
            campaignMap.put("dureeJours", campaign.getDureeJours());
            campaignMap.put("creeLe", campaign.getCreeLe());
            // D-E13.a : avertissement « N évaluations sans questionnaire technique » (0 → rien à afficher)
            campaignMap.put("evaluationsSansTemplateTechnique",
                    campaignService.compterEvaluationsSansTemplateTechnique(campaign));
            
            // Include template information if available
            if (campaign.getTemplateGeneral() != null) {
                Map<String, String> templateInfo = new HashMap<>();
                templateInfo.put("identifiant", campaign.getTemplateGeneral().getId().toString());
                templateInfo.put("nom", campaign.getTemplateGeneral().getNom());
                campaignMap.put("templateGeneral", templateInfo);
            }
            
            if (campaign.getTemplateTechnique() != null) {
                Map<String, String> templateInfo = new HashMap<>();
                templateInfo.put("identifiant", campaign.getTemplateTechnique().getId().toString());
                templateInfo.put("nom", campaign.getTemplateTechnique().getNom());
                campaignMap.put("templateTechnique", templateInfo);
            }

            if (campaign.getTemplateCompetence() != null) {
                Map<String, String> templateInfo = new HashMap<>();
                templateInfo.put("identifiant", campaign.getTemplateCompetence().getId().toString());
                templateInfo.put("nom", campaign.getTemplateCompetence().getNom());
                campaignMap.put("templateTechnique", templateInfo);
            }
            
            response.add(campaignMap);
        }
        
        return ResponseEntity.ok(response);
    }

    /** B1 : détail d'une campagne (informations, compteurs, alertes ouvertes). 404 {@code CAMPAGNE_INTROUVABLE}. */
    @GetMapping("/campaigns/{id}")
    public ResponseEntity<CampagneDetail> getCampaignDetail(@PathVariable UUID id) {
        return ResponseEntity.ok(detailService.campagne(id));
    }

    /** B2 : évaluations d'une campagne, paginées, avec noms résolus. */
    @GetMapping("/campaigns/{id}/evaluations")
    public ResponseEntity<PageEvaluations> getCampaignEvaluations(
            @PathVariable UUID id,
            @RequestParam(required = false) StatutEvaluationRh statut,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int taille) {
        return ResponseEntity.ok(detailService.evaluationsDeCampagne(id, statut, page, taille));
    }

    @PostMapping("/campaigns")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<Map<String, Object>> createCampaign(
            @RequestBody CampagneCreationRequest request) {
        // SCRUM-26 : corps validé (400 au lieu de 500) ; créateur lu dans le JWT, plus dans le corps.
        // Validation dans la méthode (pas @Valid) : le contrôle de rôle passe d'abord → 403 avant 400.
        valider(request);
        UUID creePar = evaluationAccess.requireJwtActorId();
        EvaluationCampaignType type = EvaluationCampaignService.parseTypeStrict(request.type());

        EvaluationCampaign campaign = campaignService.creerCampagne(
            request.nom(), request.description(), type, request.annee(),
            request.moisDebut(), request.jourDebut(), request.dureeJours(), creePar
        );
        
        Map<String, Object> response = new HashMap<>();
        response.put("identifiant", campaign.getId().toString());
        response.put("nom", campaign.getNom());
        response.put("statut", campaign.getStatut().name());
        response.put("dateDebut", campaign.getDateDebut());
        response.put("dateFin", campaign.getDateFin());
        response.put("jourDebut", campaign.getJourDebut());
        response.put("dureeJours", campaign.getDureeJours());
        
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/campaigns/{id}/activate")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<CampaignActivationResult> activateCampaign(@PathVariable UUID id) {
        return ResponseEntity.ok(campaignService.activerCampagne(id));
    }

    @PostMapping("/campaigns/{id}/terminate")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<Void> terminateCampaign(@PathVariable UUID id) {
        campaignService.terminerCampagne(id);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/campaigns/{id}/assign-templates")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<Void> assignTemplates(
            @PathVariable UUID id,
            @RequestBody Map<String, String> request) {
        
        String templateGeneralId = request.get("templateGeneralId");
        String templateTechniqueId = request.get("templateTechniqueId");
        
        campaignService.assignerTemplates(
            id,
            templateGeneralId != null ? UUID.fromString(templateGeneralId) : null,
            templateTechniqueId != null ? UUID.fromString(templateTechniqueId) : null
        );
        
        return ResponseEntity.ok().build();
    }

    // ========== GENERAL TEMPLATE MANAGEMENT ==========

    @GetMapping("/templates")
    public ResponseEntity<List<Map<String, Object>>> listTemplates() {
        List<EvaluationTemplate> templates = templateService.listerTemplates(false);
        List<Map<String, Object>> response = new ArrayList<>();
        for (EvaluationTemplate template : templates) {
            Map<String, Object> templateMap = new HashMap<>();
            templateMap.put("identifiant", template.getId().toString());
            templateMap.put("nom", template.getNom());
            templateMap.put("description", template.getDescription());
            templateMap.put("type", template.getType().name());
            templateMap.put("statut", template.getStatut().name());
            templateMap.put("version", template.getVersion());
            templateMap.put("actif", template.isActif());
            templateMap.put("creeLe", template.getCreeLe());
            response.add(templateMap);
        }
        return ResponseEntity.ok(response);
    }

    @PostMapping("/templates")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<Map<String, Object>> createTemplate(
            @Valid @RequestBody Map<String, Object> request) {
        
        String nom = (String) request.get("nom");
        String description = (String) request.get("description");
        UUID creePar = UUID.fromString((String) request.get("creePar"));
        
        EvaluationTemplate template = templateService.creerTemplate(nom, description, creePar);
        
        Map<String, Object> response = new HashMap<>();
        response.put("identifiant", template.getId().toString());
        response.put("nom", template.getNom());
        response.put("creeLe", template.getCreeLe());
        
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @DeleteMapping("/templates/{id}")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<Void> deleteTemplate(@PathVariable UUID id) {
        templateService.desactiverTemplate(id);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/templates/{id}/questions")
    public ResponseEntity<List<Map<String, Object>>> getTemplateQuestions(@PathVariable UUID id) {
        List<EvaluationQuestion> questions = templateService.obtenirQuestionsTemplate(id);
        List<Map<String, Object>> response = new ArrayList<>();
        
        for (EvaluationQuestion question : questions) {
            Map<String, Object> questionMap = new HashMap<>();
            questionMap.put("identifiant", question.getId().toString());
            questionMap.put("libelle", question.getLibelle());
            questionMap.put("typeQuestion", question.getTypeQuestion().name());
            questionMap.put("ordre", question.getOrdre());
            questionMap.put("obligatoire", question.isObligatoire());
            questionMap.put("optionsReponses", question.getOptionsReponses());
            questionMap.put("valeurMinimale", question.getValeurMinimale());
            questionMap.put("valeurMaximale", question.getValeurMaximale());
            questionMap.put("actif", question.isActif());
            response.add(questionMap);
        }
        
        return ResponseEntity.ok(response);
    }

    @PostMapping("/templates/{id}/questions")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<Map<String, Object>> addQuestion(
            @PathVariable UUID id,
            @Valid @RequestBody Map<String, Object> request) {
        
        String libelle = (String) request.get("libelle");
        String typeStr = (String) request.get("typeQuestion");
        Integer ordre = (Integer) request.get("ordre");
        Boolean obligatoire = (Boolean) request.get("obligatoire");
        String optionsReponses = (String) request.get("optionsReponses");
        Integer valeurMinimale = request.get("valeurMinimale") != null ? 
            (Integer) request.get("valeurMinimale") : null;
        Integer valeurMaximale = request.get("valeurMaximale") != null ? 
            (Integer) request.get("valeurMaximale") : null;
        UUID creePar = request.get("creePar") != null ? 
            UUID.fromString((String) request.get("creePar")) : UUID.randomUUID();
        
        QuestionType type = QuestionType.valueOf(typeStr);
        
        templateService.ajouterQuestion(
            id, libelle, type, ordre, obligatoire, optionsReponses, valeurMinimale, valeurMaximale, creePar
        );
        
        Map<String, Object> response = new HashMap<>();
        response.put("libelle", libelle);
        response.put("typeQuestion", type.name());
        
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @DeleteMapping("/templates/{templateId}/questions/{questionId}")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<Void> deleteQuestion(
            @PathVariable UUID templateId,
            @PathVariable UUID questionId) {
        enhancedTemplateService.supprimerQuestion(templateId, questionId);
        return ResponseEntity.ok().build();
    }

    // ========== ENHANCED TEMPLATE MANAGEMENT ==========

    /**
     * Create template with DTO (enhanced version)
     */
    @PostMapping("/v2")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<EvaluationTemplate> createTemplateV2(
            @Valid @RequestBody CreateTemplateRequest request,
            @RequestParam UUID userId) {
        
        EvaluationTemplate template = enhancedTemplateService.creerTemplate(request, userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(template);
    }

    /**
     * Get template with questions
     */
    @GetMapping("/v2/{templateId}")
    public ResponseEntity<EvaluationTemplate> getTemplateV2(@PathVariable UUID templateId) {
        EvaluationTemplate template = enhancedTemplateService.getTemplateWithQuestions(templateId);
        return ResponseEntity.ok(template);
    }

    /**
     * List templates with filters
     */
    @GetMapping("/v2")
    public ResponseEntity<List<EvaluationTemplate>> listTemplatesV2(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String statut,
            @RequestParam(name = "famille_metier_code", required = false) String familleMetierCode,
            @RequestParam(name = "niveau_seniorite", required = false) String niveauSeniorite) {

        List<EvaluationTemplate> templates = enhancedTemplateService.listerTemplates(
                type, statut, familleMetierCode, niveauSeniorite);
        return ResponseEntity.ok(templates);
    }

    /**
     * Publish template
     */
    @PostMapping("/v2/{templateId}/publish")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<EvaluationTemplate> publishTemplate(
            @PathVariable UUID templateId,
            @RequestParam UUID userId) {
        
        EvaluationTemplate template = enhancedTemplateService.publierTemplate(templateId, userId);
        return ResponseEntity.ok(template);
    }

    /**
     * Archive template
     */
    @PostMapping("/v2/{templateId}/archive")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<Void> archiveTemplate(@PathVariable UUID templateId) {
        enhancedTemplateService.archiverTemplate(templateId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Add question to template (enhanced)
     */
    @PostMapping("/v2/{templateId}/questions")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<EvaluationQuestion> addQuestionV2(
            @PathVariable UUID templateId,
            @Valid @RequestBody CreateQuestionRequest request) {
        
        EvaluationQuestion question = enhancedTemplateService.ajouterQuestion(templateId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(question);
    }

    /**
     * Reorder questions
     */
    @PostMapping("/v2/{templateId}/questions/reorder")
    @PreAuthorize(EvaluationSecurityExpressions.BACKOFFICE_ECRITURE)
    public ResponseEntity<Void> reorderQuestions(
            @PathVariable UUID templateId,
            @RequestBody List<UUID> questionIdsInOrder) {
        
        enhancedTemplateService.reorderQuestions(templateId, questionIdsInOrder);
        return ResponseEntity.ok().build();
    }

    // ========== TECHNICAL TEMPLATE MANAGEMENT ==========

    @GetMapping("/technical-templates")
    public ResponseEntity<List<Map<String, Object>>> listTechnicalTemplates(
            @RequestParam(required = false) String niveauSeniorite) {
        List<EvaluationTemplate> templates = enhancedTemplateService.listerTemplates("TECHNICAL", null);
        List<Map<String, Object>> response = new ArrayList<>();
        for (EvaluationTemplate template : templates) {
            if (niveauSeniorite != null && !niveauSeniorite.isBlank()
                    && (template.getNiveauSeniorite() == null
                    || !template.getNiveauSeniorite().equalsIgnoreCase(niveauSeniorite.trim()))) {
                continue;
            }
            Map<String, Object> map = new HashMap<>();
            map.put("identifiant", template.getId().toString());
            map.put("nom", template.getNom());
            map.put("description", template.getDescription());
            map.put("niveauSeniorite", template.getNiveauSeniorite());
            map.put("role", template.getRole());
            map.put("domaine", template.getDomaine());
            map.put("statut", template.getStatut() != null ? template.getStatut().name() : null);
            map.put("nombreQuestions", template.getQuestions() != null ? template.getQuestions().size() : 0);
            response.add(map);
        }
        return ResponseEntity.ok(response);
    }

    // Lot 3 : l'ancienne création POST /technical-templates (table technical_template) est retirée. Elle contournait
    // la validation du ciblage (famille / niveau contre les paramètres, marque « utilisée ») et aucun écran ne
    // l'appelle ; les templates techniques se créent par POST /templates (TemplateService.creerTemplate).

    // ========== EVALUATION MONITORING ==========

    /** B4 : liste enrichie (noms, matricules, libellés, alerte). Filtres cumulables, tous facultatifs. */
    @GetMapping
    public ResponseEntity<List<EvaluationLigne>> listAllEvaluations(
            @RequestParam(required = false) UUID campagneId,
            @RequestParam(required = false) UUID collaborateurId,
            @RequestParam(required = false) UUID superieurId,
            @RequestParam(required = false) Boolean profilIncomplet) {
        return ResponseEntity.ok(detailService.lister(campagneId, collaborateurId, superieurId, profilIncomplet));
    }

    /** B3 : détail complet d'une évaluation (notes des deux côtés, écarts, scores, historique). */
    @GetMapping("/{id}/detail")
    public ResponseEntity<EvaluationDetail> getEvaluationDetail(@PathVariable UUID id) {
        return ResponseEntity.ok(detailService.detail(id));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> getEvaluationById(@PathVariable UUID id) {
        Evaluation evaluation = workflowService.obtenirEvaluation(id);
        
        Map<String, Object> response = new HashMap<>();
        response.put("identifiant", evaluation.getId().toString());
        response.put("campaignNom", evaluation.getCampaign().getNom());
        response.put("collaborateurIdentifiant", evaluation.getCollaborateurIdentifiant().toString());
        response.put("superieurIdentifiant", evaluation.getSuperieurIdentifiant().toString());
        response.put("statut", evaluation.getStatut().name());
        response.put("etapeActuelle", evaluation.getEtapeActuelle().name());
        response.put("scoreSur20", evaluation.getScoreSur20());
        response.put("creeLe", evaluation.getCreeLe());
        
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{id}/analytics")
    public ResponseEntity<EvaluationAnalyticsResponse> getEvaluationAnalytics(@PathVariable UUID id) {
        // Niveau d'écart des compétences techniques calculé par le serveur (D-E09.c)
        return ResponseEntity.ok(analyseAdminService.analyser(id));
    }

    @GetMapping("/campaigns/{campaignId}/analytics")
    public ResponseEntity<Map<String, Object>> getCampaignAnalytics(@PathVariable UUID campaignId) {
        List<Evaluation> evaluations = evaluationRepository.findByCampaignId(campaignId);
        List<EvaluationAnalyticsResponse> analytics = analyseAdminService.analyserCampagne(evaluations);

        double averageFinal = analytics.stream()
                .map(EvaluationAnalyticsResponse::finalScore)
                .mapToDouble(java.math.BigDecimal::doubleValue)
                .average()
                .orElse(0);

        Map<String, Object> response = new HashMap<>();
        response.put("campaignId", campaignId.toString());
        response.put("evaluationCount", evaluations.size());
        response.put("completedCount", evaluations.stream().filter(e -> "VALIDEE".equals(e.getStatut().name())).count());
        response.put("averageFinalScore", Math.round(averageFinal * 100.0) / 100.0);
        response.put("completionPercentage", evaluations.isEmpty() ? 0 : Math.round(
                evaluations.stream().filter(e -> e.getValidationCollaborateurLe() != null).count() * 100.0 / evaluations.size()));
        return ResponseEntity.ok(response);
    }

    /** B5 : évaluations d'un collaborateur (fiche ou compte), enrichies comme la liste. */
    @GetMapping("/collaborateur/{collaborateurId}")
    public ResponseEntity<List<EvaluationLigne>> getEvaluationsByCollaborateur(
            @PathVariable UUID collaborateurId) {
        return ResponseEntity.ok(detailService.lister(null, collaborateurId, null, null));
    }

    @GetMapping("/superieur/{superieurId}")
    public ResponseEntity<List<Map<String, Object>>> getEvaluationsBySuperieur(
            @PathVariable UUID superieurId) {
        
        List<Evaluation> evaluations = workflowService.listerEvaluationsManager(superieurId);
        List<Map<String, Object>> response = new ArrayList<>();
        
        for (Evaluation evaluation : evaluations) {
            Map<String, Object> evalMap = new HashMap<>();
            evalMap.put("identifiant", evaluation.getId().toString());
            evalMap.put("campaignNom", evaluation.getCampaign().getNom());
            evalMap.put("collaborateurIdentifiant", evaluation.getCollaborateurIdentifiant().toString());
            evalMap.put("statut", evaluation.getStatut().name());
            evalMap.put("etapeActuelle", evaluation.getEtapeActuelle().name());
            evalMap.put("scoreSur20", evaluation.getScoreSur20());
            evalMap.put("creeLe", evaluation.getCreeLe());
            response.add(evalMap);
        }
        
        return ResponseEntity.ok(response);
    }
}
