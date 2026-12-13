package com.hr.identiteacces.service;

import com.hr.identiteacces.config.SocieteProprietes;
import com.hr.identiteacces.controller.AuthController;
import com.hr.identiteacces.controller.GlobalExceptionHandler;
import com.hr.identiteacces.domain.StatutSociete;
import com.hr.identiteacces.dto.AuthResponse;
import com.hr.identiteacces.dto.RefreshTokenRequest;
import com.hr.identiteacces.dto.SigninRequest;
import com.hr.identiteacces.entity.RefreshToken;
import com.hr.identiteacces.entity.Societe;
import com.hr.identiteacces.entity.User;
import com.hr.identiteacces.repository.ActivationTokenRepository;
import com.hr.identiteacces.repository.RefreshTokenRepository;
import com.hr.identiteacces.repository.SocieteRepository;
import com.hr.identiteacces.repository.UserRepository;
import com.hr.identiteacces.security.TokenSecuriteUtil;
import com.hr.identiteacces.web.IdentiteMetierException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class RefreshTokenSecuriteTest {

	@Mock
	private UserRepository userRepository;
	@Mock
	private SocieteRepository societeRepository;
	@Mock
	private RefreshTokenRepository refreshTokenRepository;
	@Mock
	private ActivationTokenRepository activationTokenRepository;
	@Mock
	private PasswordEncoder passwordEncoder;
	@Mock
	private JwtEncoder jwtEncoder;

	private AuthService authService;
	private Societe societe;
	private User user;

	@BeforeEach
	void setUp() {
		when(passwordEncoder.encode("timing-guard-startup")).thenReturn("hash-factice");
		authService = new AuthService(
				userRepository,
				societeRepository,
				refreshTokenRepository,
				activationTokenRepository,
				passwordEncoder,
				jwtEncoder,
				new SocieteProprietes(),
				900L,
				604800L,
				"http://localhost:8080"
		);

		societe = Societe.builder()
				.id(UUID.randomUUID())
				.code("PRINCIPALE")
				.raisonSociale("Société principale")
				.statut(StatutSociete.ACTIVE)
				.build();

		user = User.builder()
				.id(UUID.randomUUID())
				.societeId(societe.getId())
				.username("COL-1")
				.email("col1@rh.test")
				.password("hash-mdp")
				.roles(Set.of("USER"))
				.createdAt(Instant.now())
				.build();

		lenient().when(jwtEncoder.encode(any(JwtEncoderParameters.class))).thenAnswer(inv -> {
			JwtClaimsSet claims = ((JwtEncoderParameters) inv.getArgument(0)).getClaims();
			return new Jwt("jwt-" + UUID.randomUUID(), claims.getIssuedAt(), claims.getExpiresAt(),
					Map.of("alg", "RS256"), claims.getClaims());
		});
	}

	@Test
	@DisplayName("SIRH-SEC-008 : signin émet un JWT de 900s (15 min) et un refresh_token stocké haché SHA-256 (7 jours)")
	void signin_emetJwt900sEtRefreshTokenHashe() {
		when(societeRepository.findByCodeIgnoreCase("PRINCIPALE")).thenReturn(Optional.of(societe));
		when(userRepository.findBySocieteIdAndIdentifiantIgnoreCase(societe.getId(), "COL-1"))
				.thenReturn(Optional.of(user));
		when(passwordEncoder.matches("Secret123!", "hash-mdp")).thenReturn(true);
		when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> inv.getArgument(0));

		AuthResponse response = authService.signin(new SigninRequest("COL-1", "Secret123!", null));

		assertThat(response.getExpiresIn()).isEqualTo(900L);
		assertThat(response.getRefreshToken()).isNotBlank();

		ArgumentCaptor<JwtEncoderParameters> jwtCaptor = ArgumentCaptor.forClass(JwtEncoderParameters.class);
		verify(jwtEncoder).encode(jwtCaptor.capture());
		JwtClaimsSet claims = jwtCaptor.getValue().getClaims();
		assertThat(Duration.between(claims.getIssuedAt(), claims.getExpiresAt()).getSeconds()).isEqualTo(900L);

		ArgumentCaptor<RefreshToken> rtCaptor = ArgumentCaptor.forClass(RefreshToken.class);
		verify(refreshTokenRepository).save(rtCaptor.capture());
		RefreshToken saved = rtCaptor.getValue();
		assertThat(saved.getUserId()).isEqualTo(user.getId());
		assertThat(saved.getTokenHash()).hasSize(64).isEqualTo(TokenSecuriteUtil.sha256Hex(response.getRefreshToken()));
		assertThat(Duration.between(saved.getCreatedAt(), saved.getExpiresAt()).getSeconds()).isEqualTo(604800L);
	}

	@Test
	@DisplayName("SIRH-SEC-008 : rotation refresh token — révoque l'ancien et émet un nouveau jeton d'accès + nouveau refresh_token")
	void refresh_valide_effectueRotation() {
		String oldRaw = TokenSecuriteUtil.genererJetonOpaque();
		String oldHash = TokenSecuriteUtil.sha256Hex(oldRaw);
		UUID rtId = UUID.randomUUID();
		RefreshToken existing = RefreshToken.builder()
				.id(rtId)
				.userId(user.getId())
				.tokenHash(oldHash)
				.expiresAt(Instant.now().plusSeconds(3600))
				.createdAt(Instant.now().minusSeconds(60))
				.build();

		when(refreshTokenRepository.findByTokenHash(oldHash)).thenReturn(Optional.of(existing));
		when(refreshTokenRepository.revoquerSiActif(eq(rtId), any(Instant.class))).thenReturn(1);
		when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
		when(societeRepository.findById(societe.getId())).thenReturn(Optional.of(societe));
		when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> inv.getArgument(0));

		AuthResponse rotated = authService.refresh(new RefreshTokenRequest(oldRaw));

		assertThat(rotated.getAccessToken()).isNotBlank();
		assertThat(rotated.getExpiresIn()).isEqualTo(900L);
		assertThat(rotated.getRefreshToken()).isNotBlank().isNotEqualTo(oldRaw);
		verify(refreshTokenRepository).revoquerSiActif(eq(rtId), any(Instant.class));
		verify(refreshTokenRepository).save(any(RefreshToken.class));
	}

	@Test
	@DisplayName("SIRH-SEC-008 : réutilisation d'un refresh_token révoqué ou expiré -> 401")
	void refresh_revoqueOuExpire_retourne401() {
		String rawRevoked = "jeton-revoque";
		String hashRevoked = TokenSecuriteUtil.sha256Hex(rawRevoked);
		RefreshToken revoked = RefreshToken.builder()
				.id(UUID.randomUUID())
				.userId(user.getId())
				.tokenHash(hashRevoked)
				.expiresAt(Instant.now().plusSeconds(3600))
				.revokedAt(Instant.now().minusSeconds(10))
				.build();
		when(refreshTokenRepository.findByTokenHash(hashRevoked)).thenReturn(Optional.of(revoked));

		assertThatThrownBy(() -> authService.refresh(new RefreshTokenRequest(rawRevoked)))
				.isInstanceOf(IdentiteMetierException.class)
				.satisfies(e -> assertThat(((IdentiteMetierException) e).getHttpStatus()).isEqualTo(401));

		String rawExpired = "jeton-expire";
		String hashExpired = TokenSecuriteUtil.sha256Hex(rawExpired);
		RefreshToken expired = RefreshToken.builder()
				.id(UUID.randomUUID())
				.userId(user.getId())
				.tokenHash(hashExpired)
				.expiresAt(Instant.now().minusSeconds(10))
				.build();
		when(refreshTokenRepository.findByTokenHash(hashExpired)).thenReturn(Optional.of(expired));

		assertThatThrownBy(() -> authService.refresh(new RefreshTokenRequest(rawExpired)))
				.isInstanceOf(IdentiteMetierException.class)
				.satisfies(e -> assertThat(((IdentiteMetierException) e).getHttpStatus()).isEqualTo(401));
	}

	@Test
	@DisplayName("SIRH-SEC-008 : POST /api/auth/logout révoque le refresh_token et retourne 200")
	void logout_revoqueRefreshTokenEtRetourne200() throws Exception {
		String raw = "jeton-a-revoquer";
		String hash = TokenSecuriteUtil.sha256Hex(raw);

		MockMvc mockMvc = MockMvcBuilders
				.standaloneSetup(new AuthController(authService))
				.setControllerAdvice(new GlobalExceptionHandler())
				.build();

		mockMvc.perform(post("/api/auth/logout")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"refresh_token\":\"" + raw + "\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.message").value("Déconnexion réussie"));

		verify(refreshTokenRepository).revoquerParHash(eq(hash), any(Instant.class));
	}
}
