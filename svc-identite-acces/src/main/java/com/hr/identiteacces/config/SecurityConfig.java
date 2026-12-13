package com.hr.identiteacces.config;

import com.hr.commun.societe.SocieteFiltreInterne;
import com.hr.commun.societe.SocieteFiltreJwt;
import com.hr.identiteacces.service.SocieteDefautResolver;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.convert.converter.Converter;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
@EnableConfigurationProperties(SocieteProprietes.class)
public class SecurityConfig {

	@Value("${spring.security.oauth2.authorizationserver.issuer:http://localhost:8080}")
	private String issuer;

	@Value("${app.internal-api.token}")
	private String internalApiToken;

	@Value("${app.jwt.rsa-private-key:}")
	private String rsaPrivateKeyPem;

	@Value("${app.jwt.rsa-public-key:}")
	private String rsaPublicKeyPem;

	@Value("${app.jwt.rsa-key-id:sirh-rsa-1}")
	private String rsaKeyId;

	@Value("${app.oauth2.client-secret:{noop}hr-secret-dev}")
	private String oauth2ClientSecret;

	@Value("${app.oauth2.redirect-uri:http://localhost:8082/login/oauth2/code/hr-client}")
	private String oauth2RedirectUri;

	@Value("${app.oauth2.post-logout-redirect-uri:http://localhost:8082/}")
	private String oauth2PostLogoutRedirectUri;

	@Bean
	@Order(1)
	public SecurityFilterChain authorizationServerSecurityFilterChain(HttpSecurity http) throws Exception {
		OAuth2AuthorizationServerConfigurer authorizationServerConfigurer =
				new OAuth2AuthorizationServerConfigurer();

		http.securityMatcher(authorizationServerConfigurer.getEndpointsMatcher())
				.with(authorizationServerConfigurer, cfg -> cfg.oidc(Customizer.withDefaults()))
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/oauth2/jwks").permitAll()
						.requestMatchers("/.well-known/oauth-authorization-server", "/.well-known/oauth-authorization-server/**")
						.permitAll()
						.requestMatchers("/.well-known/openid-configuration", "/.well-known/openid-configuration/**")
						.permitAll()
						.anyRequest().authenticated())
				.exceptionHandling(ex -> ex.defaultAuthenticationEntryPointFor(
						new LoginUrlAuthenticationEntryPoint("/login"),
						new MediaTypeRequestMatcher(MediaType.TEXT_HTML)));

		return http.build();
	}

	@Bean
	@Order(2)
	public SecurityFilterChain defaultSecurityFilterChain(
			HttpSecurity http,
			ObjectProvider<SocieteDefautResolver> societeDefautResolverProvider) throws Exception {
		SocieteFiltreInterne filtreInterne = new SocieteFiltreInterne(
				internalApiToken,
				() -> {
					SocieteDefautResolver resolver = societeDefautResolverProvider.getIfAvailable();
					return resolver != null ? resolver.resoudreIdSiTransitionActive() : null;
				});

		http
				.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/api/auth/**").permitAll()
						.requestMatchers("/internal/**").permitAll()
						.requestMatchers("/oauth2/jwks").permitAll()
						.requestMatchers("/.well-known/**").permitAll()
						.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
						.requestMatchers("/error").permitAll()
						.anyRequest().authenticated())
				.csrf(csrf -> csrf.disable())
				.formLogin(form -> form.disable())
				.httpBasic(basic -> basic.disable())
				.oauth2ResourceServer(oauth2 -> oauth2
						.bearerTokenResolver(bearerTokenResolver())
						.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
				.addFilterBefore(filtreInterne, BearerTokenAuthenticationFilter.class)
				.addFilterAfter(new SocieteFiltreJwt(), BearerTokenAuthenticationFilter.class);

		return http.build();
	}

	/**
	 * Ignore l'en-tête {@code Authorization: Bearer} sur les routes publiques ou internes ({@code /api/auth/**},
	 * {@code /internal/**}, {@code /.well-known/**}, {@code /oauth2/jwks}) afin qu'un ancien jeton expiré ou sans
	 * {@code societe_id} n'empêche pas la reconnexion (amélioration 6).
	 */
	@Bean
	public BearerTokenResolver bearerTokenResolver() {
		DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();
		return request -> {
			String uri = request.getRequestURI();
			String path = (uri != null && !uri.isEmpty()) ? uri : request.getServletPath();
			if (path != null && (path.equals("/api/auth") || path.startsWith("/api/auth/")
					|| path.equals("/internal") || path.startsWith("/internal/")
					|| path.equals("/.well-known") || path.startsWith("/.well-known/")
					|| path.equals("/oauth2/jwks"))) {
				return null;
			}
			return delegate.resolve(request);
		};
	}

	@Bean
	public JwtAuthenticationConverter jwtAuthenticationConverter() {
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(new IdentiteJwtAuthoritiesConverter());
		return converter;
	}

	@Bean
	public PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder(12);
	}

	@Bean
	public RegisteredClientRepository registeredClientRepository() {
		RegisteredClient.Builder builder = RegisteredClient.withId(UUID.randomUUID().toString())
				.clientId("hr-client")
				.clientSecret(oauth2ClientSecret)
				.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
				.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
				.scope(OidcScopes.OPENID)
				.scope(OidcScopes.PROFILE)
				.scope("read")
				.scope("write")
				.clientSettings(ClientSettings.builder().requireAuthorizationConsent(true).build());

		Arrays.stream(oauth2RedirectUri.split(","))
				.map(String::trim)
				.filter(s -> !s.isEmpty())
				.forEach(builder::redirectUri);
		Arrays.stream(oauth2PostLogoutRedirectUri.split(","))
				.map(String::trim)
				.filter(s -> !s.isEmpty())
				.forEach(builder::postLogoutRedirectUri);

		return new InMemoryRegisteredClientRepository(builder.build());
	}

	@Bean
	public JWKSource<SecurityContext> jwkSource(Environment environment) {
		boolean aCleConfiguree = rsaPublicKeyPem != null && !rsaPublicKeyPem.isBlank()
				&& rsaPrivateKeyPem != null && !rsaPrivateKeyPem.isBlank();
		if (aCleConfiguree) {
			RSAKey rsaKey = chargerCleRsaDepuisPem(rsaPublicKeyPem, rsaPrivateKeyPem, rsaKeyId);
			return new ImmutableJWKSet<>(new JWKSet(rsaKey));
		}
		if (environment != null && environment.acceptsProfiles(Profiles.of("prod"))) {
			throw new IllegalStateException(
					"Clés RSA JWT persistantes obligatoires en profil prod (app.jwt.rsa-public-key / app.jwt.rsa-private-key)");
		}
		KeyPair keyPair = generateRsaKey();
		RSAPublicKey publicKey = (RSAPublicKey) keyPair.getPublic();
		RSAPrivateKey privateKey = (RSAPrivateKey) keyPair.getPrivate();
		RSAKey rsaKey = new RSAKey.Builder(publicKey)
				.privateKey(privateKey)
				.keyID(UUID.randomUUID().toString())
				.build();
		return new ImmutableJWKSet<>(new JWKSet(rsaKey));
	}

	static RSAKey chargerCleRsaDepuisPem(String publicKeyPem, String privateKeyPem, String keyId) {
		try {
			KeyFactory keyFactory = KeyFactory.getInstance("RSA");
			byte[] pubBytes = decoderPem(publicKeyPem, "PUBLIC KEY");
			byte[] privBytes = decoderPem(privateKeyPem, "PRIVATE KEY");
			RSAPublicKey publicKey = (RSAPublicKey) keyFactory.generatePublic(new X509EncodedKeySpec(pubBytes));
			RSAPrivateKey privateKey = (RSAPrivateKey) keyFactory.generatePrivate(new PKCS8EncodedKeySpec(privBytes));
			String effectiveKid = (keyId != null && !keyId.isBlank()) ? keyId.trim() : "sirh-rsa-1";
			return new RSAKey.Builder(publicKey)
					.privateKey(privateKey)
					.keyID(effectiveKid)
					.build();
		} catch (Exception ex) {
			throw new IllegalStateException("Impossible de charger la paire de clés RSA PEM", ex);
		}
	}

	private static byte[] decoderPem(String pem, String label) {
		String normalise = pem
				.replace("\\n", "\n")
				.replace("-----BEGIN " + label + "-----", "")
				.replace("-----END " + label + "-----", "")
				.replaceAll("\\s+", "");
		return Base64.getDecoder().decode(normalise);
	}

	private static KeyPair generateRsaKey() {
		try {
			KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("RSA");
			keyPairGenerator.initialize(2048);
			return keyPairGenerator.generateKeyPair();
		} catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	@Bean
	public JwtDecoder jwtDecoder(JWKSource<SecurityContext> jwkSource) {
		return NimbusJwtDecoder.withJwkSource(jwkSource).build();
	}

	@Bean
	public JwtEncoder jwtEncoder(JWKSource<SecurityContext> jwkSource) {
		return new NimbusJwtEncoder(jwkSource);
	}

	@Bean
	public AuthorizationServerSettings authorizationServerSettings() {
		return AuthorizationServerSettings.builder()
				.issuer(issuer)
				.build();
	}

	private static final class IdentiteJwtAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {
		@Override
		public Collection<GrantedAuthority> convert(Jwt jwt) {
			Set<GrantedAuthority> out = new LinkedHashSet<>();
			addFromDelimitedString(jwt.getClaimAsString("scope"), out);
			addFromStringList(jwt.getClaimAsStringList("scope"), out);
			addFromStringList(jwt.getClaimAsStringList("scp"), out);
			addFromStringList(jwt.getClaimAsStringList("roles"), out);
			return new ArrayList<>(out);
		}

		private static void addFromDelimitedString(String raw, Set<GrantedAuthority> out) {
			if (raw == null || raw.isBlank()) {
				return;
			}
			for (String part : raw.split("\\s+")) {
				if (!part.isBlank()) {
					addAuthority(out, part.trim());
				}
			}
		}

		private static void addFromStringList(List<String> list, Set<GrantedAuthority> out) {
			if (list == null) {
				return;
			}
			for (String s : list) {
				if (s != null && !s.isBlank()) {
					addAuthority(out, s.trim());
				}
			}
		}

		private static void addAuthority(Set<GrantedAuthority> out, String value) {
			String authority = value.startsWith("ROLE_") ? value : "ROLE_" + value;
			out.add(new SimpleGrantedAuthority(authority));
		}
	}
}
