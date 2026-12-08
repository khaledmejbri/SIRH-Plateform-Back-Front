package com.hr.presence.web;

import com.hr.presence.dto.RegimeTravailDtos.RegimeTravailRequest;
import com.hr.presence.dto.RegimeTravailDtos.RegimeTravailResponse;
import com.hr.presence.service.RegimeTravailService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Administration du catalogue des régimes de travail (RH / ADMIN en écriture, DIRECTION en lecture).
 */
@RestController
@RequestMapping("/api/rh/v1/admin/presence/regimes-travail")
public class RegimeTravailAdminController {

	private final RegimeTravailService service;

	public RegimeTravailAdminController(RegimeTravailService service) {
		this.service = service;
	}

	@GetMapping
	@PreAuthorize(PresenceSecurityExpressions.BACKOFFICE_LECTURE)
	public List<RegimeTravailResponse> listerTous() {
		return service.listerTous();
	}

	@PostMapping
	@PreAuthorize(PresenceSecurityExpressions.BACKOFFICE_ECRITURE)
	public ResponseEntity<RegimeTravailResponse> creer(@Valid @RequestBody RegimeTravailRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(service.creer(request));
	}

	@PutMapping("/{id}")
	@PreAuthorize(PresenceSecurityExpressions.BACKOFFICE_ECRITURE)
	public RegimeTravailResponse modifier(
			@PathVariable UUID id,
			@Valid @RequestBody RegimeTravailRequest request) {
		return service.modifier(id, request);
	}

	@PostMapping("/{id}/definir-defaut")
	@PreAuthorize(PresenceSecurityExpressions.BACKOFFICE_ECRITURE)
	public RegimeTravailResponse definirDefaut(@PathVariable UUID id) {
		return service.definirDefaut(id);
	}

	@PostMapping("/{id}/archiver")
	@PreAuthorize(PresenceSecurityExpressions.BACKOFFICE_ECRITURE)
	public RegimeTravailResponse archiver(@PathVariable UUID id) {
		return service.archiver(id);
	}

	@PostMapping("/{id}/reactiver")
	@PreAuthorize(PresenceSecurityExpressions.BACKOFFICE_ECRITURE)
	public RegimeTravailResponse reactiver(@PathVariable UUID id) {
		return service.reactiver(id);
	}

	@DeleteMapping("/{id}")
	@PreAuthorize(PresenceSecurityExpressions.BACKOFFICE_ECRITURE)
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void supprimer(@PathVariable UUID id) {
		service.supprimer(id);
	}
}
