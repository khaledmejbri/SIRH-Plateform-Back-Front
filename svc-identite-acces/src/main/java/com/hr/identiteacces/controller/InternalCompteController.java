package com.hr.identiteacces.controller;

import com.hr.identiteacces.service.UserService;
import com.hr.identiteacces.web.IdentiteMetierException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;

/**
 * Endpoints internes de lecture des comptes pour les services consommateurs (ex. {@code svc-engagement}).
 * Protégés par {@code SocieteFiltreInterne} ({@code X-Internal-Token} + {@code X-Societe-Id}) et vérification
 * à temps constant du jeton partagé. Non routé par la gateway.
 */
@RestController
@RequestMapping("/internal/identite/v1/comptes")
@PreAuthorize("permitAll()")
public class InternalCompteController {

	private final UserService userService;
	private final String internalApiToken;

	public InternalCompteController(
			UserService userService,
			@Value("${app.internal-api.token}") String internalApiToken) {
		this.userService = userService;
		this.internalApiToken = internalApiToken;
	}

	@GetMapping("/actifs-ids")
	public List<UUID> listerActifsIds(
			@RequestHeader(value = "X-Internal-Token", required = false) String token) {
		verifierJeton(token);
		return userService.listerIdsActifsPourSociete();
	}

	private void verifierJeton(String token) {
		if (token == null || internalApiToken == null || !MessageDigest.isEqual(
				token.getBytes(StandardCharsets.UTF_8),
				internalApiToken.getBytes(StandardCharsets.UTF_8))) {
			throw IdentiteMetierException.forbidden("JETON_INTERNE_INVALIDE", "Jeton interne absent ou invalide.");
		}
	}
}
