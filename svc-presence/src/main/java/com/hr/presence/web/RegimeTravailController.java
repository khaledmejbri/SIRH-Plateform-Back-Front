package com.hr.presence.web;

import com.hr.presence.dto.RegimeTravailDtos.AffectationRegimeResponse;
import com.hr.presence.dto.RegimeTravailDtos.AffecterRegimeRequest;
import com.hr.presence.dto.RegimeTravailDtos.HistoriqueRegimeCollaborateurResponse;
import com.hr.presence.dto.RegimeTravailDtos.RegimeTravailResponse;
import com.hr.presence.service.AffectationRegimeService;
import com.hr.presence.service.RegimeTravailService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Endpoints partagés (RO / RESPONSABLE / RH / DIRECTION / ADMIN) pour consulter les régimes actifs
 * et gérer les affectations historisées par collaborateur (D-P29, D-P30).
 */
@RestController
@RequestMapping("/api/rh/v1/presence")
public class RegimeTravailController {

	private final RegimeTravailService regimeService;
	private final AffectationRegimeService affectationService;

	public RegimeTravailController(
			RegimeTravailService regimeService,
			AffectationRegimeService affectationService) {
		this.regimeService = regimeService;
		this.affectationService = affectationService;
	}

	@GetMapping("/regimes-travail")
	@PreAuthorize(PresenceSecurityExpressions.REGIMES_LECTURE)
	public List<RegimeTravailResponse> listerActifs() {
		return regimeService.listerActifs();
	}

	@GetMapping("/collaborateurs/{collaborateurId}/regimes")
	@PreAuthorize(PresenceSecurityExpressions.REGIMES_LECTURE)
	public HistoriqueRegimeCollaborateurResponse historiqueCollaborateur(@PathVariable UUID collaborateurId) {
		return affectationService.consulterHistorique(collaborateurId);
	}

	@PostMapping("/collaborateurs/{collaborateurId}/regimes")
	@PreAuthorize(PresenceSecurityExpressions.REGIMES_AFFECTATION)
	public ResponseEntity<AffectationRegimeResponse> affecter(
			@PathVariable UUID collaborateurId,
			@Valid @RequestBody AffecterRegimeRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(affectationService.affecter(collaborateurId, request));
	}

	@DeleteMapping("/affectations-regimes/{affectationId}")
	@PreAuthorize(PresenceSecurityExpressions.REGIMES_AFFECTATION)
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void supprimerAffectation(@PathVariable UUID affectationId) {
		affectationService.supprimer(affectationId);
	}
}
