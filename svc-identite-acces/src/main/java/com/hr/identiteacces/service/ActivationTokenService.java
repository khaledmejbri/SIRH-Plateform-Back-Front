package com.hr.identiteacces.service;

import com.hr.identiteacces.entity.ActivationToken;
import com.hr.identiteacces.repository.ActivationTokenRepository;
import com.hr.identiteacces.security.TokenSecuriteUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Génère et persiste les jetons d'activation de compte (hachés SHA-256, valables 48 heures).
 */
@Service
public class ActivationTokenService {

	public static final long DUREE_VALIDITE_HEURES = 48L;

	private final ActivationTokenRepository activationTokenRepository;
	private final String publicBaseUrl;

	public ActivationTokenService(
			ActivationTokenRepository activationTokenRepository,
			@Value("${app.mail.public-base-url:http://localhost:8090}") String publicBaseUrl) {
		this.activationTokenRepository = activationTokenRepository;
		this.publicBaseUrl = normaliserBaseUrl(publicBaseUrl);
	}

	public String creerLienActivation(UUID userId) {
		String rawToken = TokenSecuriteUtil.genererJetonOpaque();
		String tokenHash = TokenSecuriteUtil.sha256Hex(rawToken);
		Instant now = Instant.now();

		ActivationToken entity = ActivationToken.builder()
				.userId(userId)
				.tokenHash(tokenHash)
				.expiresAt(now.plus(DUREE_VALIDITE_HEURES, ChronoUnit.HOURS))
				.createdAt(now)
				.build();
		activationTokenRepository.save(entity);

		return publicBaseUrl + "/activer-compte?token=" + rawToken;
	}

	private static String normaliserBaseUrl(String raw) {
		String url = (raw == null || raw.isBlank()) ? "http://localhost:8090" : raw.trim();
		while (url.endsWith("/")) {
			url = url.substring(0, url.length() - 1);
		}
		return url;
	}
}
