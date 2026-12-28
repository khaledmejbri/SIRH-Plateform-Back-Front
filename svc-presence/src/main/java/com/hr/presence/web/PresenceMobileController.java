package com.hr.presence.web;

import com.hr.presence.domain.PointageType;
import com.hr.presence.dto.CreatePointageRequest;
import com.hr.presence.dto.PageResponse;
import com.hr.presence.dto.PointageResponse;
import com.hr.presence.dto.PolitiquePointageMobileDto;
import com.hr.presence.service.FacialIdentiteService;
import com.hr.presence.service.PolitiquePointage;
import com.hr.presence.service.PresencePointageService;
import com.hr.presence.service.QrDynamiqueService;
import com.hr.presence.service.QrTokenService;
import com.hr.presence.service.ReglesPointageService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/rh/v1/mobile/presence")
@PreAuthorize(PresenceSecurityExpressions.MOBILE_USER)
public class PresenceMobileController {

	private final PresencePointageService pointageService;
	private final FacialIdentiteService identiteService;
	private ReglesPointageService reglesPointageService;
	private QrTokenService qrTokenService;
	private QrDynamiqueService qrDynamiqueService;
	private Clock clock = Clock.systemUTC();

	public PresenceMobileController(
			PresencePointageService pointageService,
			FacialIdentiteService identiteService) {
		this.pointageService = pointageService;
		this.identiteService = identiteService;
	}

	@Autowired(required = false)
	public void setReglesPointageService(ReglesPointageService reglesPointageService) {
		this.reglesPointageService = reglesPointageService;
	}

	@Autowired(required = false)
	public void setQrTokenService(QrTokenService qrTokenService) {
		this.qrTokenService = qrTokenService;
	}

	@Autowired(required = false)
	public void setQrDynamiqueService(QrDynamiqueService qrDynamiqueService) {
		this.qrDynamiqueService = qrDynamiqueService;
	}

	@Autowired(required = false)
	public void setClock(Clock clock) {
		if (clock != null) {
			this.clock = clock;
		}
	}

	@PostMapping("/pointages")
	public PointageResponse pointer(@Valid @RequestBody CreatePointageRequest request) {
		// Fiche lue au référentiel avec le JWT ; X-Collaborateur-Id présent et différent : 403 avant tout traitement.
		String collaborateurId = identiteService.resoudreFiche();
		// Garde D-P44 hors transaction : si DEBUT_PAUSE/FIN_PAUSE sur un site valide (hors rejeu idempotent)
		// et pauses désactivées -> 422 sans toucher D-P20. Tout QR invalide (siteId == null) est laissé à pointageService.
		if (reglesPointageService != null && estTypePause(request.type())) {
			UUID siteId = resoudreSiteIdSilencieux(request.qrToken());
			boolean estRejeu = request.idempotencyKey() != null && !request.idempotencyKey().isBlank()
					&& pointageService.existeRejeuIdempotent(collaborateurId, request.idempotencyKey());
			if (siteId != null && !estRejeu) {
				UUID collabUuid = parseUuid(collaborateurId);
				PolitiquePointage politique = reglesPointageService.resoudrePourMobile(collabUuid, siteId);
				if (!politique.pausesActivees()) {
					throw PresenceMetierException.unprocessable(
							"PAUSE_DESACTIVEE",
							"Le pointage des pauses n'est pas activé pour votre profil ou ce site.");
				}
			}
		}
		return pointageService.pointer(collaborateurId, request);
	}

	@GetMapping("/politique-effective")
	public PolitiquePointageMobileDto politiqueEffective(@RequestParam(required = false) UUID siteId) {
		String collaborateurId = identiteService.resoudreFiche();
		if (reglesPointageService == null) {
			return PolitiquePointage.STANDARD.toMobileDto();
		}
		return reglesPointageService.resoudrePourMobile(parseUuid(collaborateurId), siteId).toMobileDto();
	}

	@GetMapping("/pointages/me")
	public PageResponse<PointageResponse> historique(
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		String collaborateurId = identiteService.resoudreFiche();
		return pointageService.historiqueMoi(collaborateurId, page, size);
	}

	private static boolean estTypePause(String rawType) {
		if (rawType == null || rawType.isBlank()) {
			return false;
		}
		String upper = rawType.trim().toUpperCase(Locale.ROOT);
		return PointageType.DEBUT_PAUSE.name().equals(upper) || PointageType.FIN_PAUSE.name().equals(upper);
	}

	private UUID resoudreSiteIdSilencieux(String qrToken) {
		if (qrToken == null || qrToken.isBlank()) {
			return null;
		}
		try {
			if (QrDynamiqueService.estDynamique(qrToken) && qrDynamiqueService != null) {
				QrDynamiqueService.Resultat r = qrDynamiqueService.verifier(qrToken, Instant.now(clock));
				return r.verdict() != QrDynamiqueService.Verdict.INVALIDE ? r.siteId() : null;
			}
			if (qrTokenService != null) {
				return qrTokenService.parseAndVerify(qrToken)
						.map(QrTokenService.QrClaims::siteId)
						.orElse(null);
			}
		} catch (RuntimeException ignored) {
		}
		return null;
	}

	private static UUID parseUuid(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return UUID.fromString(raw.trim());
		} catch (IllegalArgumentException ex) {
			return null;
		}
	}
}
