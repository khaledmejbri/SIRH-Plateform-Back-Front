package com.hr.engagement.config;

import com.hr.commun.societe.SocieteRestClientIntercepteur;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Clients HTTP internes ({@link RestClient} sur {@link JdkClientHttpRequestFactory}, jamais {@code @LoadBalanced}).
 * Propage {@code X-Internal-Token} et {@code X-Societe-Id} via {@link SocieteRestClientIntercepteur}.
 */
@Configuration
public class EngagementRestClientsConfig {

	public static final String ENTETE_JETON_INTERNE = "X-Internal-Token";

	@Bean
	@Qualifier("referentielRestClient")
	public RestClient referentielRestClient(
			EngagementProperties properties,
			@Value("${app.internal-api.token:}") String jetonInterne) {
		return construireRestClient(properties.getReferentiel(), jetonInterne);
	}

	@Bean
	@Qualifier("identiteRestClient")
	public RestClient identiteRestClient(
			EngagementProperties properties,
			@Value("${app.internal-api.token:}") String jetonInterne) {
		return construireRestClient(properties.getIdentite(), jetonInterne);
	}

	private static RestClient construireRestClient(
			EngagementProperties.ServiceClient cfg,
			String jetonInterne) {
		HttpClient http = HttpClient.newBuilder()
				.connectTimeout(Duration.ofMillis(cfg.getTimeoutConnexionMs()))
				.build();
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
		factory.setReadTimeout(Duration.ofMillis(cfg.getTimeoutLectureMs()));
		return RestClient.builder()
				.baseUrl(cfg.getBaseUrl())
				.requestFactory(factory)
				.defaultHeader(ENTETE_JETON_INTERNE, jetonInterne)
				.requestInterceptor(new SocieteRestClientIntercepteur())
				.build();
	}
}
