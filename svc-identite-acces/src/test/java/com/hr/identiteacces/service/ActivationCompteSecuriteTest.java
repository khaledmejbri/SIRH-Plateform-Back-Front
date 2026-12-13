package com.hr.identiteacces.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.identiteacces.config.SocieteProprietes;
import com.hr.identiteacces.controller.AuthController;
import com.hr.identiteacces.controller.GlobalExceptionHandler;
import com.hr.identiteacces.dto.ActiverCompteRequest;
import com.hr.identiteacces.entity.ActivationToken;
import com.hr.identiteacces.entity.User;
import com.hr.identiteacces.kafka.NotificationMessage;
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
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ActivationCompteSecuriteTest {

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
	@Mock
	private KafkaTemplate<String, String> kafkaTemplate;

	private AuthService authService;
	private ActivationTokenService activationTokenService;
	private CollaborateurWelcomeMailService welcomeMailService;
	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {
		lenient().when(passwordEncoder.encode("timing-guard-startup")).thenReturn("hash-factice");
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
		activationTokenService = new ActivationTokenService(activationTokenRepository, "http://localhost:8090/");
		Executor directExecutor = Runnable::run;
		welcomeMailService = new CollaborateurWelcomeMailService(kafkaTemplate, objectMapper, directExecutor);
		ReflectionTestUtils.setField(welcomeMailService, "welcomeEnabled", true);
	}

	@Test
	@DisplayName("SIRH-SEC-003 : création de jeton d'activation (haché SHA-256 64 hex, valable 48h, jamais en clair en base)")
	void creerLienActivation_stockeHashSha256EtExpireDans48h() {
		UUID userId = UUID.randomUUID();
		when(activationTokenRepository.save(any(ActivationToken.class))).thenAnswer(inv -> inv.getArgument(0));

		Instant avant = Instant.now();
		String url = activationTokenService.creerLienActivation(userId);
		Instant apres = Instant.now();

		assertThat(url).startsWith("http://localhost:8090/activer-compte?token=");
		String rawToken = url.substring("http://localhost:8090/activer-compte?token=".length());
		assertThat(rawToken).hasSize(43); // 256 bits Base64URL sans padding

		ArgumentCaptor<ActivationToken> captor = ArgumentCaptor.forClass(ActivationToken.class);
		verify(activationTokenRepository).save(captor.capture());
		ActivationToken saved = captor.getValue();

		assertThat(saved.getUserId()).isEqualTo(userId);
		assertThat(saved.getTokenHash()).hasSize(64).isEqualTo(TokenSecuriteUtil.sha256Hex(rawToken));
		assertThat(saved.getTokenHash()).isNotEqualTo(rawToken);
		assertThat(saved.getUsedAt()).isNull();
		assertThat(saved.getExpiresAt())
				.isAfterOrEqualTo(avant.plus(48, ChronoUnit.HOURS).minusSeconds(1))
				.isBeforeOrEqualTo(apres.plus(48, ChronoUnit.HOURS).plusSeconds(1));
	}

	@Test
	@DisplayName("SIRH-SEC-003 : le courriel Kafka rh.notifications contient le lien d'activation et aucun mot de passe en clair")
	void welcomeMail_envoieLienActivationSansMotDePasseSurKafka() throws Exception {
		String lien = "http://localhost:8090/activer-compte?token=abc123opaque";
		welcomeMailService.scheduleWelcomeEmail("ada@rh.test", "Ada", "Lovelace", "M-001", lien);

		ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
		verify(kafkaTemplate).send(eq("rh.notifications"), payloadCaptor.capture());

		NotificationMessage msg = objectMapper.readValue(payloadCaptor.getValue(), NotificationMessage.class);
		assertThat(msg.type()).isEqualTo("EMAIL");
		assertThat(msg.recipient()).isEqualTo("ada@rh.test");
		assertThat(msg.content()).contains(lien);
		assertThat(msg.content()).contains("valable 48 h");
		assertThat(msg.content()).doesNotContain("Mot de passe provisoire");
	}

	@Test
	@DisplayName("SIRH-SEC-003 : /activer-compte valide met à jour le mot de passe et marque le jeton utilisé")
	void activerCompte_jetonValide_encodeMdpEtMarqueUtilise() {
		UUID userId = UUID.randomUUID();
		String rawToken = TokenSecuriteUtil.genererJetonOpaque();
		String hash = TokenSecuriteUtil.sha256Hex(rawToken);

		ActivationToken activationToken = ActivationToken.builder()
				.id(UUID.randomUUID())
				.userId(userId)
				.tokenHash(hash)
				.expiresAt(Instant.now().plus(12, ChronoUnit.HOURS))
				.createdAt(Instant.now())
				.build();
		User user = User.builder()
				.id(userId)
				.username("M-001")
				.email("ada@rh.test")
				.password("ancien-hash")
				.roles(Set.of("USER"))
				.build();

		when(activationTokenRepository.findByTokenHash(hash)).thenReturn(Optional.of(activationToken));
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));
		when(passwordEncoder.encode("NouveauMdp1!")).thenReturn("nouveau-hash-bcrypt");

		authService.activerCompte(new ActiverCompteRequest(rawToken, "NouveauMdp1!"));

		assertThat(user.getPassword()).isEqualTo("nouveau-hash-bcrypt");
		assertThat(activationToken.getUsedAt()).isNotNull();
		verify(userRepository).save(user);
		verify(activationTokenRepository).save(activationToken);
	}

	@Test
	@DisplayName("SIRH-SEC-003 : jeton déjà utilisé ou expiré -> 410 ; jeton inconnu -> 404")
	void activerCompte_jetonExpireOuReutiliseOuInconnu_rejete() {
		String rawUsed = "jeton-deja-utilise";
		String hashUsed = TokenSecuriteUtil.sha256Hex(rawUsed);
		ActivationToken usedToken = ActivationToken.builder()
				.id(UUID.randomUUID())
				.userId(UUID.randomUUID())
				.tokenHash(hashUsed)
				.expiresAt(Instant.now().plus(24, ChronoUnit.HOURS))
				.usedAt(Instant.now().minusSeconds(60))
				.build();
		when(activationTokenRepository.findByTokenHash(hashUsed)).thenReturn(Optional.of(usedToken));

		assertThatThrownBy(() -> authService.activerCompte(new ActiverCompteRequest(rawUsed, "NouveauMdp1!")))
				.isInstanceOf(IdentiteMetierException.class)
				.satisfies(e -> assertThat(((IdentiteMetierException) e).getHttpStatus()).isEqualTo(410));

		String rawExpired = "jeton-expire";
		String hashExpired = TokenSecuriteUtil.sha256Hex(rawExpired);
		ActivationToken expiredToken = ActivationToken.builder()
				.id(UUID.randomUUID())
				.userId(UUID.randomUUID())
				.tokenHash(hashExpired)
				.expiresAt(Instant.now().minusSeconds(10))
				.build();
		when(activationTokenRepository.findByTokenHash(hashExpired)).thenReturn(Optional.of(expiredToken));

		assertThatThrownBy(() -> authService.activerCompte(new ActiverCompteRequest(rawExpired, "NouveauMdp1!")))
				.isInstanceOf(IdentiteMetierException.class)
				.satisfies(e -> assertThat(((IdentiteMetierException) e).getHttpStatus()).isEqualTo(410));

		when(activationTokenRepository.findByTokenHash(any())).thenReturn(Optional.empty());
		assertThatThrownBy(() -> authService.activerCompte(new ActiverCompteRequest("inconnu", "NouveauMdp1!")))
				.isInstanceOf(IdentiteMetierException.class)
				.satisfies(e -> assertThat(((IdentiteMetierException) e).getHttpStatus()).isEqualTo(404));

		verify(userRepository, never()).save(any());
	}

	@Test
	@DisplayName("SIRH-SEC-003 : POST /api/auth/activer-compte retourne 200 JSON et valide les champs")
	void endpointActiverCompte_retourne200EtValideCorps() throws Exception {
		UUID userId = UUID.randomUUID();
		String rawToken = "jeton-endpoint-valide";
		String hash = TokenSecuriteUtil.sha256Hex(rawToken);
		ActivationToken token = ActivationToken.builder()
				.id(UUID.randomUUID())
				.userId(userId)
				.tokenHash(hash)
				.expiresAt(Instant.now().plus(24, ChronoUnit.HOURS))
				.build();
		User user = User.builder().id(userId).username("M-1").email("a@b.c").password("old").build();
		when(activationTokenRepository.findByTokenHash(hash)).thenReturn(Optional.of(token));
		when(userRepository.findById(userId)).thenReturn(Optional.of(user));
		when(passwordEncoder.encode("MonSuperMdp1!")).thenReturn("encoded");

		MockMvc mockMvc = MockMvcBuilders
				.standaloneSetup(new AuthController(authService))
				.setControllerAdvice(new GlobalExceptionHandler())
				.build();

		mockMvc.perform(post("/api/auth/activer-compte")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"token\":\"jeton-endpoint-valide\",\"nouveau_mot_de_passe\":\"MonSuperMdp1!\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.message").value("Compte activé avec succès"));

		// Mot de passe trop court -> 400
		mockMvc.perform(post("/api/auth/activer-compte")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"token\":\"jeton-endpoint-valide\",\"nouveau_mot_de_passe\":\"court\"}"))
				.andExpect(status().isBadRequest());
	}
}
