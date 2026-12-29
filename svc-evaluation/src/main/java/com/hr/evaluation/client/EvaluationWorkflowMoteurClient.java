package com.hr.evaluation.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.hr.commun.societe.SocieteContexte;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Client HTTP synchrone de {@code svc-evaluation} vers {@code svc-workflow} pour l'évaluation en lot
 * des règles métier {@code REGLES_EVALUATIONS} (D-P45).
 * Aucun bean {@code @LoadBalanced} : {@link RestClient} privé construit sur {@code JdkClientHttpRequestFactory}
 * via {@link ReferentielRestClients#creer(String, int, int)}.
 */
@Component
public class EvaluationWorkflowMoteurClient {

	public static final String OBJET_TYPE_REGLES_EVALUATIONS = "REGLES_EVALUATIONS";

	private static final Logger log = LoggerFactory.getLogger(EvaluationWorkflowMoteurClient.class);
	private static final String EN_TETE_JETON = "X-Internal-Token";
	private static final String EN_TETE_SOCIETE = "X-Societe-Id";

	private final RestClient restClient;
	private final String jetonInterne;

	@Autowired
	public EvaluationWorkflowMoteurClient(
			@Value("${evaluation.workflow.base-url:http://localhost:8087}") String baseUrl,
			@Value("${app.internal-api.token:change-me-internal-token}") String jetonInterne,
			@Value("${evaluation.workflow.timeout-connexion-ms:1000}") int timeoutConnexionMs,
			@Value("${evaluation.workflow.timeout-lecture-ms:2000}") int timeoutLectureMs) {
		this.restClient = ReferentielRestClients.creer(baseUrl, timeoutConnexionMs, timeoutLectureMs);
		this.jetonInterne = jetonInterne;
	}

	/** Constructeur de test permettant d'injecter un {@link RestClient} personnalisé. */
	public EvaluationWorkflowMoteurClient(RestClient restClient, String jetonInterne) {
		this.restClient = restClient;
		this.jetonInterne = jetonInterne;
	}

	/**
	 * Évalue un lot de contextes métier {@code REGLES_EVALUATIONS} dans {@code svc-workflow}.
	 * Non-bloquant : toute {@link RestClientException} journalise un avertissement et retourne {@link Optional#empty()}.
	 */
	public Optional<EvaluerLotReglesResponse> evaluerLotReglesEvaluations(List<ContexteRegle> contextes) {
		if (contextes == null || contextes.isEmpty()) {
			return Optional.empty();
		}
		try {
			var req = restClient.post()
					.uri("/internal/workflow/v1/regles-metier/{objetType}/evaluer-lot", OBJET_TYPE_REGLES_EVALUATIONS)
					.contentType(MediaType.APPLICATION_JSON)
					.header(EN_TETE_JETON, jetonInterne);
			String societeId = societeCouranteOuJwt();
			if (societeId != null) {
				req = req.header(EN_TETE_SOCIETE, societeId);
			}
			EvaluerLotReglesResponse rep = req
					.body(new EvaluerLotReglesRequest(contextes))
					.retrieve()
					.body(EvaluerLotReglesResponse.class);
			return Optional.ofNullable(rep);
		} catch (RestClientException ex) {
			log.warn("Évaluation lot règles {} impossible : {}",
					OBJET_TYPE_REGLES_EVALUATIONS, ex.getClass().getSimpleName());
			return Optional.empty();
		}
	}

	static String societeCouranteOuJwt() {
		Optional<UUID> societeId = SocieteContexte.couranteOuVide();
		if (societeId.isPresent() && !SocieteContexte.AUCUNE.equals(societeId.get())) {
			return societeId.get().toString();
		}
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth instanceof JwtAuthenticationToken jwt) {
			Object claim = jwt.getToken().getClaims().get("societe_id");
			if (claim != null) {
				String s = String.valueOf(claim).trim();
				if (!s.isEmpty() && !SocieteContexte.AUCUNE.toString().equalsIgnoreCase(s)) {
					return s;
				}
			}
		}
		return null;
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record ContexteRegle(
			@JsonProperty("cle") String cle,
			@JsonProperty("variables") Map<String, Object> variables
	) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record EvaluerLotReglesRequest(
			@JsonProperty("contextes") List<ContexteRegle> contextes
	) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record ResultatContexteRegle(
			@JsonProperty("regles_appliquees") List<String> reglesAppliquees,
			@JsonProperty("regles_libelles") List<String> reglesLibelles,
			@JsonProperty("utilise_defaut") boolean utiliseDefaut,
			@JsonProperty("actions") Map<String, Object> actions
	) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record EvaluerLotReglesResponse(
			@JsonProperty("actif_effectif") boolean actifEffectif,
			@JsonProperty("mode") String mode,
			@JsonProperty("modele_code") String modeleCode,
			@JsonProperty("version_numero") Integer versionNumero,
			@JsonProperty("mode_evaluation") String modeEvaluation,
			@JsonProperty("resultats") Map<String, ResultatContexteRegle> resultats
	) {
	}
}
