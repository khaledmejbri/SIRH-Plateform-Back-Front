package com.hr.engagement.notes;

import com.hr.commun.societe.SocieteContexte;
import com.hr.engagement.chatbot.ChatbotReferentielClient;
import com.hr.engagement.idempotence.IdempotencyService;
import com.hr.engagement.notes.NoteDtos.*;
import com.hr.engagement.web.IdentiteJwt;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@RestController
@RequestMapping("/api/rh/v1/admin/notes")
@PreAuthorize("hasAnyRole('RH','ADMIN','DIRECTION')")
public class NoteServiceAdminController {

	private final NoteServiceMetier service;
	private final IdempotencyService idempotencyService;
	private final ChatbotReferentielClient referentielClient;

	public NoteServiceAdminController(
			NoteServiceMetier service,
			IdempotencyService idempotencyService,
			ChatbotReferentielClient referentielClient) {
		this.service = service;
		this.idempotencyService = idempotencyService;
		this.referentielClient = referentielClient;
	}

	@GetMapping
	public PageResponse<NoteResponse> lister(
			Authentication auth,
			@RequestParam(required = false) StatutNote statut,
			@RequestParam(required = false) CategorieNote categorie,
			@RequestParam(required = false) String q,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int taille) {
		return service.listerAdmin(
				IdentiteJwt.compteId(auth),
				IdentiteJwt.estRhOuAdmin(auth),
				statut,
				categorie,
				q,
				page,
				taille);
	}

	@PostMapping
	public ResponseEntity<NoteResponse> creer(
			@RequestHeader(value = IdempotencyService.ENTETE_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
			@Valid @RequestBody CreerNoteRequest request,
			Authentication auth) {
		UUID compteId = IdentiteJwt.compteId(auth);
		String nom = referentielClient.resoudreNomComplet(
				SocieteContexte.courante(), compteId, IdentiteJwt.nomAffiche(auth), "Direction RH");
		String role = IdentiteJwt.rolePrincipal(auth);
		return idempotencyService.executer(
				compteId,
				"POST:/api/rh/v1/admin/notes",
				idempotencyKey,
				request,
				201,
				NoteResponse.class,
				() -> service.creerAdmin(compteId, nom, role, request));
	}

	@PutMapping("/{id}")
	public NoteResponse modifier(
			@PathVariable UUID id,
			@Valid @RequestBody ModifierNoteRequest request,
			Authentication auth) {
		return service.modifierAdmin(
				id,
				IdentiteJwt.compteId(auth),
				IdentiteJwt.estRhOuAdmin(auth),
				request);
	}

	@PostMapping("/{id}/publier")
	public NoteResponse publier(@PathVariable UUID id, Authentication auth) {
		return service.publierAdmin(id, IdentiteJwt.compteId(auth), IdentiteJwt.estRhOuAdmin(auth));
	}

	@PostMapping("/{id}/archiver")
	public NoteResponse archiver(@PathVariable UUID id, Authentication auth) {
		return service.archiverAdmin(id, IdentiteJwt.compteId(auth), IdentiteJwt.estRhOuAdmin(auth));
	}

	@PostMapping(value = "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public NoteResponse televerserImage(
			@PathVariable UUID id,
			@RequestPart("fichier") MultipartFile fichier,
			Authentication auth) {
		return service.televerserImageAdmin(
				id,
				IdentiteJwt.compteId(auth),
				IdentiteJwt.estRhOuAdmin(auth),
				fichier);
	}

	@GetMapping("/{id}/lectures")
	public PageResponse<LectureResponse> listerLectures(
			@PathVariable UUID id,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int taille,
			Authentication auth) {
		return service.listerLecturesAdmin(
				id,
				IdentiteJwt.compteId(auth),
				IdentiteJwt.estRhOuAdmin(auth),
				page,
				taille);
	}
}
