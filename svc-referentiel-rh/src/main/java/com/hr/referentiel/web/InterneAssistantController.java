package com.hr.referentiel.web;

import com.hr.referentiel.dto.SyntheseAssistantDto;
import com.hr.referentiel.service.SyntheseAssistantService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

/**
 * Endpoint interne de synthèse collaborateur pour le chatbot guidé M11 ({@code svc-engagement}).
 * Protégé par {@code SocieteFiltreInterne} ({@code X-Internal-Token} + {@code X-Societe-Id}) et vérification
 * à temps constant du jeton partagé. Non routé par la gateway.
 */
@RestController
@RequestMapping("/internal/referentiel/v1/collaborateurs")
@PreAuthorize("permitAll()")
public class InterneAssistantController {

	private final SyntheseAssistantService syntheseAssistantService;
	private final String jetonInterne;

	public InterneAssistantController(
			SyntheseAssistantService syntheseAssistantService,
			@Value("${app.internal-api.token:change-me-internal-token}") String jetonInterne) {
		this.syntheseAssistantService = syntheseAssistantService;
		this.jetonInterne = jetonInterne;
	}

	@GetMapping("/par-compte/{compteId}/synthese-assistant")
	public ResponseEntity<SyntheseAssistantDto> syntheseAssistant(
			@RequestHeader(value = "X-Internal-Token", required = false) String jeton,
			@PathVariable UUID compteId) {
		if (!jetonValide(jeton)) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		return syntheseAssistantService.obtenirParCompte(compteId)
				.map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.notFound().build());
	}

	private boolean jetonValide(String jeton) {
		return jeton != null && jetonInterne != null && MessageDigest.isEqual(
				jeton.getBytes(StandardCharsets.UTF_8), jetonInterne.getBytes(StandardCharsets.UTF_8));
	}
}
