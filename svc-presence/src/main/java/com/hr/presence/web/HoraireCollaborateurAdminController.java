package com.hr.presence.web;

import com.hr.presence.dto.HoraireCollaborateurDtos.GrilleHoraireCollaborateurRequest;
import com.hr.presence.dto.HoraireCollaborateurDtos.GrilleHoraireCollaborateurResponse;
import com.hr.presence.dto.HoraireCollaborateurDtos.HoraireCollaborateurResponse;
import com.hr.presence.service.HoraireCollaborateurService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Administration des horaires spécifiques par collaborateur / gardien de nuit (D-P41) :
 * lecture RH / DIRECTION / ADMIN, écriture RH / ADMIN.
 */
@RestController
@RequestMapping("/api/rh/v1/admin/presence/horaires-collaborateurs")
public class HoraireCollaborateurAdminController {

	private final HoraireCollaborateurService service;

	public HoraireCollaborateurAdminController(HoraireCollaborateurService service) {
		this.service = service;
	}

	@GetMapping
	@PreAuthorize(PresenceSecurityExpressions.BACKOFFICE_LECTURE)
	public List<HoraireCollaborateurResponse> lister(
			@RequestParam(name = "collaborateur_id", required = false) UUID collaborateurId) {
		return service.lister(collaborateurId);
	}

	@PostMapping
	@PreAuthorize(PresenceSecurityExpressions.BACKOFFICE_ECRITURE)
	public ResponseEntity<GrilleHoraireCollaborateurResponse> creer(
			@Valid @RequestBody GrilleHoraireCollaborateurRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(service.remplacerGrille(request.collaborateurId(), request));
	}

	@PutMapping("/{collaborateurId}")
	@PreAuthorize(PresenceSecurityExpressions.BACKOFFICE_ECRITURE)
	public GrilleHoraireCollaborateurResponse remplacer(
			@PathVariable UUID collaborateurId,
			@Valid @RequestBody GrilleHoraireCollaborateurRequest request) {
		return service.remplacerGrille(collaborateurId, request);
	}

	@PostMapping("/{id}/desactiver")
	@PreAuthorize(PresenceSecurityExpressions.BACKOFFICE_ECRITURE)
	public HoraireCollaborateurResponse desactiver(@PathVariable UUID id) {
		return service.desactiver(id);
	}

	@DeleteMapping("/{id}")
	@PreAuthorize(PresenceSecurityExpressions.BACKOFFICE_ECRITURE)
	public ResponseEntity<Void> supprimer(@PathVariable UUID id) {
		service.supprimer(id);
		return ResponseEntity.noContent().build();
	}
}
