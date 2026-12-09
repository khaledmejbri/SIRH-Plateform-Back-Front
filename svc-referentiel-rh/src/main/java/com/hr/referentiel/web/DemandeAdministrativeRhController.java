package com.hr.referentiel.web;

import com.hr.referentiel.security.PreAuthorizeExpressions;
import com.hr.referentiel.domain.StatutDemandeAdministrativeRh;
import com.hr.referentiel.domain.TypeDemandeAdministrativeRh;
import com.hr.referentiel.dto.*;
import com.hr.referentiel.service.DemandeAdministrativeRhService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * CDC v2 §M01 — Demandes administratives (congé, autorisation sortie, ordre mission).
 *
 * Workflow : demandeur → manager ACTIF du nœud d'unité (si existe) → RRH.
 * Nouveaux endpoints :
 *   DELETE /{id}/annuler       — annulation par le demandeur (statut SOUMISE ou EN_VALIDATION_SUPERIEUR)
 *   GET    /en-attente-ro      — file des demandes dont le connecté est le valideur attendu (manager nœud)
 */
@RestController
@RequestMapping("/api/rh/v1/demandes-administratives")
public class DemandeAdministrativeRhController {

	private final DemandeAdministrativeRhService demandeAdministrativeRhService;

	public DemandeAdministrativeRhController(DemandeAdministrativeRhService demandeAdministrativeRhService) {
		this.demandeAdministrativeRhService = demandeAdministrativeRhService;
	}

	/** Créer une demande (congé, autorisation sortie, ordre mission). */
	@PostMapping
	@PreAuthorize("hasRole('USER')")
	public ResponseEntity<DemandeAdministrativeRhResponse> creer(
			@Valid @RequestBody DemandeAdministrativeRhCreationRequest requete,
			JwtAuthenticationToken principal) {
		return ResponseEntity.status(HttpStatus.CREATED)
				.body(demandeAdministrativeRhService.creer(requete, principal.getToken()));
	}

	/** Mes demandes (collaborateur connecté) avec filtres optionnels. */
	@GetMapping
	@PreAuthorize("hasRole('USER')")
	public ResponseEntity<List<DemandeAdministrativeRhResponse>> mesDemandes(
			@RequestParam(name = "type_demande", required = false) TypeDemandeAdministrativeRh typeDemande,
			@RequestParam(name = "couvre_jour", required = false) LocalDate couvreJour,
			@RequestParam(name = "statut", required = false) StatutDemandeAdministrativeRh statut,
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(demandeAdministrativeRhService.mesDemandes(
				principal.getToken(), typeDemande, couvreJour, statut));
	}

	/**
	 * Demandes EN_VALIDATION_SUPERIEUR en attente du manager de nœud connecté
	 * (snapshot {@code valideur_attendu} — pas le seul JWT RO).
	 */
	@GetMapping("/en-attente-ro")
	@PreAuthorize("hasRole('USER')")
	public ResponseEntity<List<DemandeAdministrativeRhResponse>> enAttenteRo(
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(
				demandeAdministrativeRhService.demandesEnAttenteRo(principal.getToken()));
	}

	/** Demandes M01 de l'équipe D-H03 du responsable connecté (Portail Web RO, D-P34/D-P35). */
	@GetMapping("/equipe")
	@PreAuthorize("hasRole('USER')")
	public ResponseEntity<PageReferentielResponse<DemandeAdministrativeRhResponse>> listerPourEquipe(
			@RequestParam(name = "collaborateurId", required = false) UUID collaborateurId,
			@RequestParam(name = "statut", required = false) StatutDemandeAdministrativeRh statut,
			@RequestParam(name = "typeDemande", required = false) TypeDemandeAdministrativeRh typeDemande,
			@RequestParam(name = "du", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
			@RequestParam(name = "au", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
			@RequestParam(name = "page", defaultValue = "0") int page,
			@RequestParam(name = "size", defaultValue = "20") int size,
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(demandeAdministrativeRhService.listerPourEquipe(
				principal.getToken(), collaborateurId, statut, typeDemande, du, au, page, size));
	}

	/** Liste RH complète avec filtres ; {@code q} = numéro lisible exact (D-L02), insensible à la casse. */
	@GetMapping("/liste")
	@PreAuthorize(PreAuthorizeExpressions.BACKOFFICE_LECTURE)
	public ResponseEntity<List<DemandeAdministrativeRhResponse>> listerPourRh(
			@RequestParam(name = "type_demande", required = false) TypeDemandeAdministrativeRh typeDemande,
			@RequestParam(name = "couvre_jour", required = false) LocalDate couvreJour,
			@RequestParam(name = "statut", required = false) StatutDemandeAdministrativeRh statut,
			@RequestParam(name = "q", required = false) String q,
			@RequestParam(name = "collaborateur_id", required = false) UUID collaborateurId,
			@RequestParam(name = "unite_id", required = false) UUID uniteId) {
		return ResponseEntity.ok(demandeAdministrativeRhService.listerToutPourRh(
				typeDemande, couvreJour, statut, q, collaborateurId, uniteId));
	}

	/** Validation par le manager ACTIF du nœud d'unité du demandeur (403 si autre nœud / inactif). */
	@PostMapping("/{identifiant}/valider-superieur")
	@PreAuthorize("hasRole('USER')")
	public ResponseEntity<DemandeAdministrativeRhResponse> validerSuperieur(
			@PathVariable UUID identifiant,
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(
				demandeAdministrativeRhService.validerSuperieur(identifiant, principal.getToken()));
	}

	/** Refus par le manager du nœud avec motif obligatoire. */
	@PostMapping("/{identifiant}/refuser-superieur")
	@PreAuthorize("hasRole('USER')")
	public ResponseEntity<DemandeAdministrativeRhResponse> refuserSuperieur(
			@PathVariable UUID identifiant,
			@Valid @RequestBody DemandeRefusRequest requete,
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(
				demandeAdministrativeRhService.refuserSuperieur(identifiant, principal.getToken(), requete));
	}

	/** Approbation finale RRH. */
	@PostMapping("/{identifiant}/valider-rrh")
	@PreAuthorize(PreAuthorizeExpressions.BACKOFFICE_ECRITURE)
	public ResponseEntity<DemandeAdministrativeRhResponse> validerRrh(
			@PathVariable UUID identifiant,
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(demandeAdministrativeRhService.validerRrh(identifiant, principal.getToken()));
	}

	/** Refus RRH avec motif obligatoire. */
	@PostMapping("/{identifiant}/refuser-rrh")
	@PreAuthorize(PreAuthorizeExpressions.BACKOFFICE_ECRITURE)
	public ResponseEntity<DemandeAdministrativeRhResponse> refuserRrh(
			@PathVariable UUID identifiant,
			@Valid @RequestBody DemandeRefusRequest requete,
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(demandeAdministrativeRhService.refuserRrh(identifiant, principal.getToken(), requete));
	}

	/**
	 * Annulation par le demandeur lui-même.
	 * CDC §M01 : possible uniquement si statut = SOUMISE ou EN_VALIDATION_SUPERIEUR.
	 */
	@PostMapping("/{identifiant}/annuler")
	@PreAuthorize("hasRole('USER')")
	public ResponseEntity<DemandeAdministrativeRhResponse> annuler(
			@PathVariable UUID identifiant,
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(
				demandeAdministrativeRhService.annuler(identifiant, principal.getToken()));
	}

	/** Complément fourni par le demandeur sur une demande MOTEUR en statut A_COMPLETER (D-W5-12). */
	@PostMapping("/{identifiant}/complement")
	@PreAuthorize("hasRole('USER')")
	public ResponseEntity<DemandeAdministrativeRhResponse> fournirComplement(
			@PathVariable UUID identifiant,
			@Valid @RequestBody DemandeComplementRequest requete,
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(
				demandeAdministrativeRhService.fournirComplement(identifiant, requete, principal.getToken()));
	}

	/**
	 * Annulation par la RH d'un congé déjà approuvé (D-S06.d) : RH / ADMIN autre que le demandeur, motif 5 à 500,
	 * congé non commencé. Recrédit du solde pour un congé annuel décompté.
	 */
	@PostMapping("/{identifiant}/annuler-apres-approbation")
	@PreAuthorize(PreAuthorizeExpressions.BACKOFFICE_ECRITURE)
	public ResponseEntity<DemandeAdministrativeRhResponse> annulerApresApprobation(
			@PathVariable UUID identifiant,
			@RequestBody AnnulationApresApprobationRequest requete,
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(demandeAdministrativeRhService.annulerApresApprobation(
				identifiant, requete == null ? null : requete.motif(), principal.getToken()));
	}

	public record AnnulationApresApprobationRequest(@com.fasterxml.jackson.annotation.JsonProperty("motif") String motif) {
	}

	/** Suivi du workflow avec étapes visuelles. */
	@GetMapping("/{identifiant}/suivi")
	@PreAuthorize("isAuthenticated()")
	public ResponseEntity<DemandeAdministrativeSuiviResponse> suivi(
			@PathVariable UUID identifiant,
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(demandeAdministrativeRhService.suivi(
				identifiant, principal.getToken(), ReferentielApiSecurity.aAutoriteRh()));
	}

	@GetMapping("/{identifiant}/historique")
	@PreAuthorize("isAuthenticated()")
	public ResponseEntity<List<DemandeAdminWorkflowHistoryResponse>> historique(
			@PathVariable UUID identifiant,
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(demandeAdministrativeRhService.obtenirHistorique(
				identifiant, principal.getToken(), ReferentielApiSecurity.aAutoriteRh()));
	}

	/** Détail d'une demande. */
	@GetMapping("/{identifiant}")
	@PreAuthorize("isAuthenticated()")
	public ResponseEntity<DemandeAdministrativeRhResponse> obtenir(
			@PathVariable UUID identifiant,
			JwtAuthenticationToken principal) {
		return ResponseEntity.ok(demandeAdministrativeRhService.obtenir(
				identifiant, principal.getToken(), ReferentielApiSecurity.aAutoriteRh()));
	}
}
