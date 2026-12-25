package com.hr.engagement.notes;

import com.hr.commun.societe.SocieteContexte;
import com.hr.engagement.chatbot.ChatbotReferentielClient;
import com.hr.engagement.idempotence.IdempotencyService;
import com.hr.engagement.notes.NoteDtos.*;
import com.hr.engagement.tempsreel.SseHubService;
import com.hr.engagement.web.IdentiteJwt;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/rh/v1/notes")
@PreAuthorize("isAuthenticated()")
public class NoteServiceController {

	private final NoteServiceMetier service;
	private final IdempotencyService idempotencyService;
	private final SseHubService sseHubService;
	private final ChatbotReferentielClient referentielClient;

	public NoteServiceController(
			NoteServiceMetier service,
			IdempotencyService idempotencyService,
			SseHubService sseHubService,
			ChatbotReferentielClient referentielClient) {
		this.service = service;
		this.idempotencyService = idempotencyService;
		this.sseHubService = sseHubService;
		this.referentielClient = referentielClient;
	}

	@GetMapping
	public PageResponse<NoteResponse> lister(
			Authentication auth,
			@RequestParam(required = false) CategorieNote categorie,
			@RequestParam(required = false) String q,
			@RequestParam(defaultValue = "false") boolean epingleeUniquement,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int taille) {
		UUID compteId = IdentiteJwt.compteId(auth);
		return service.listerPubliees(compteId, categorie, q, epingleeUniquement, page, taille);
	}

	@GetMapping(value = "/stream", produces = "text/event-stream;charset=UTF-8")
	public SseEmitter stream(HttpServletResponse response) {
		response.setCharacterEncoding("UTF-8");
		response.setHeader("X-Accel-Buffering", "no");
		response.setHeader("Cache-Control", "no-cache, no-transform");
		return sseHubService.abonner(SocieteContexte.courante());
	}

	@GetMapping("/{id}")
	public NoteResponse obtenir(@PathVariable UUID id, Authentication auth) {
		return service.obtenirPubliee(id, IdentiteJwt.compteId(auth));
	}

	@PutMapping("/{id}/like")
	public NoteResponse liker(@PathVariable UUID id, Authentication auth) {
		return service.liker(id, IdentiteJwt.compteId(auth));
	}

	@DeleteMapping("/{id}/like")
	public NoteResponse deliker(@PathVariable UUID id, Authentication auth) {
		return service.deliker(id, IdentiteJwt.compteId(auth));
	}

	@PutMapping("/{id}/lecture")
	public NoteResponse accuserLecture(@PathVariable UUID id, Authentication auth) {
		UUID compteId = IdentiteJwt.compteId(auth);
		String nom = referentielClient.resoudreNomComplet(
				SocieteContexte.courante(), compteId, IdentiteJwt.nomAffiche(auth), "Collaborateur");
		return service.accuserLecture(id, compteId, nom);
	}

	@GetMapping("/{id}/commentaires")
	public PageResponse<CommentaireResponse> listerCommentaires(
			@PathVariable UUID id,
			Authentication auth,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int taille) {
		return service.listerCommentaires(
				id, IdentiteJwt.compteId(auth), IdentiteJwt.estRhOuAdmin(auth), page, taille);
	}

	@PostMapping("/{id}/commentaires")
	public ResponseEntity<CommentaireResponse> ajouterCommentaire(
			@PathVariable UUID id,
			@RequestHeader(value = IdempotencyService.ENTETE_IDEMPOTENCY_KEY, required = false) String idempotencyKey,
			@Valid @RequestBody CreerCommentaireRequest request,
			Authentication auth) {
		UUID compteId = IdentiteJwt.compteId(auth);
		String nom = referentielClient.resoudreNomComplet(
				SocieteContexte.courante(), compteId, IdentiteJwt.nomAffiche(auth), "Collaborateur");
		String role = IdentiteJwt.rolePrincipal(auth);
		return idempotencyService.executer(
				compteId,
				"POST:/api/rh/v1/notes/" + id + "/commentaires",
				idempotencyKey,
				request,
				201,
				CommentaireResponse.class,
				() -> service.ajouterCommentaire(id, compteId, nom, role, request));
	}

	@DeleteMapping("/{id}/commentaires/{commentId}")
	public ResponseEntity<Void> supprimerCommentaire(
			@PathVariable UUID id,
			@PathVariable UUID commentId,
			Authentication auth) {
		service.supprimerCommentaire(
				id,
				commentId,
				IdentiteJwt.compteId(auth),
				IdentiteJwt.estRhOuAdmin(auth));
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/{id}/image")
	public ResponseEntity<byte[]> image(@PathVariable UUID id, Authentication auth) {
		NoteServiceMetier.ImageChargee img = service.telechargerImage(
				id, IdentiteJwt.compteId(auth), IdentiteJwt.estRhOuAdmin(auth));
		return ResponseEntity.ok()
				.contentType(MediaType.parseMediaType(img.contentType()))
				.cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePrivate())
				.header(HttpHeaders.CONTENT_DISPOSITION, "inline")
				.body(img.octets());
	}
}
