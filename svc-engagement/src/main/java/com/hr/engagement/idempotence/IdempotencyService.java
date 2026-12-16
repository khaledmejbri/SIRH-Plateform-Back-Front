package com.hr.engagement.idempotence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.commun.planif.VerrouPlanificateur;
import com.hr.engagement.config.EngagementProperties;
import com.hr.engagement.web.EngagementMetierException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Gestion stricte de l'idempotence des mutations POST via l'en-tête {@code Idempotency-Key} (ADR § 1.3).
 * Utilise {@link TransactionTemplate} ({@code PROPAGATION_REQUIRES_NEW}) pour éviter toute auto-invocation {@code @Transactional}.
 */
@Service
public class IdempotencyService {

	public static final String ENTETE_IDEMPOTENCY_KEY = "Idempotency-Key";
	public static final String ENTETE_REPLAYED = "X-Idempotency-Replayed";
	private static final int LONGUEUR_MAX_CLE = 64;

	private final IdempotencyRecordRepository repository;
	private final ObjectMapper objectMapper;
	private final int ttlHeures;
	private final TransactionTemplate txRequiresNew;
	private final TransactionTemplate txRequired;
	private final ObjectProvider<VerrouPlanificateur> verrouProvider;

	public IdempotencyService(
			IdempotencyRecordRepository repository,
			ObjectMapper objectMapper,
			EngagementProperties properties,
			ObjectProvider<PlatformTransactionManager> txManagerProvider,
			ObjectProvider<VerrouPlanificateur> verrouProvider) {
		this.repository = repository;
		this.objectMapper = objectMapper;
		this.ttlHeures = Math.max(1, properties.getIdempotence().getTtlHeures());
		this.verrouProvider = verrouProvider;
		PlatformTransactionManager txManager = txManagerProvider != null ? txManagerProvider.getIfAvailable() : null;
		if (txManager != null) {
			TransactionTemplate reqNew = new TransactionTemplate(txManager);
			reqNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
			this.txRequiresNew = reqNew;
			this.txRequired = new TransactionTemplate(txManager);
		} else {
			this.txRequiresNew = null;
			this.txRequired = null;
		}
	}

	/**
	 * Exécute une action POST avec support complet de {@code Idempotency-Key} (rejeu 200/201 + {@code X-Idempotency-Replayed: true},
	 * 422 si payload différent, 409 + {@code Retry-After: 1} si exécution concurrente en cours).
	 */
	public <T> ResponseEntity<T> executer(
			UUID compteId,
			String methodeChemin,
			String cleIdempotence,
			Object payload,
			int httpStatusNominal,
			Class<T> responseType,
			Supplier<T> action) {
		if (cleIdempotence == null || cleIdempotence.isBlank()) {
			return ResponseEntity.status(httpStatusNominal).body(action.get());
		}
		String cle = cleIdempotence.trim();
		if (cle.length() > LONGUEUR_MAX_CLE) {
			throw EngagementMetierException.badRequest("CLE_IDEMPOTENCE_INVALIDE",
					"L'en-tête Idempotency-Key ne doit pas dépasser 64 caractères.");
		}

		String hash = calculerHash(payload);
		Optional<RejeuResultat<T>> rejeu = executerRequiresNew(() ->
				verifierOuDemarrer(compteId, methodeChemin, cle, hash, responseType));
		if (rejeu.isPresent()) {
			HttpHeaders headers = new HttpHeaders();
			headers.set(ENTETE_REPLAYED, "true");
			return ResponseEntity.status(rejeu.get().httpStatus()).headers(headers).body(rejeu.get().corps());
		}

		try {
			T resultat = action.get();
			executerRequiresNew(() -> {
				enregistrerSucces(compteId, methodeChemin, cle, httpStatusNominal, resultat);
				return null;
			});
			return ResponseEntity.status(httpStatusNominal).body(resultat);
		} catch (RuntimeException ex) {
			executerRequiresNew(() -> {
				libererEnCours(compteId, methodeChemin, cle);
				return null;
			});
			throw ex;
		}
	}

	private <T> T executerRequiresNew(Supplier<T> action) {
		if (txRequiresNew == null) {
			return action.get();
		}
		return txRequiresNew.execute(status -> action.get());
	}

	private <T> Optional<RejeuResultat<T>> verifierOuDemarrer(
			UUID compteId,
			String methodeChemin,
			String cle,
			String hash,
			Class<T> responseType) {
		Instant maintenant = Instant.now();
		Optional<EngIdempotencyRecord> existantOpt =
				repository.findByCompteIdAndMethodeCheminAndCleIdempotence(compteId, methodeChemin, cle);

		if (existantOpt.isPresent()) {
			EngIdempotencyRecord existant = existantOpt.get();
			if (existant.getExpireLe().isAfter(maintenant)) {
				if (!existant.getRequestHash().equals(hash)) {
					throw EngagementMetierException.unprocessable("IDEMPOTENCY_KEY_REUSED_DIFFERENT_PAYLOAD",
							"La clé d'idempotence a déjà été utilisée avec un contenu différent.");
				}
				if (existant.getStatut() == StatutIdempotence.EN_COURS) {
					throw EngagementMetierException.conflict("IDEMPOTENCY_IN_PROGRESS",
							"Une requête identique avec cette clé d'idempotence est déjà en cours de traitement.");
				}
				T corps = deserialiser(existant.getReponseJson(), responseType);
				int status = existant.getHttpStatus() != null ? existant.getHttpStatus() : 200;
				return Optional.of(new RejeuResultat<>(status, corps));
			}
			repository.delete(existant);
			repository.flush();
		}

		EngIdempotencyRecord nouveau = new EngIdempotencyRecord();
		nouveau.setCompteId(compteId);
		nouveau.setMethodeChemin(methodeChemin);
		nouveau.setCleIdempotence(cle);
		nouveau.setRequestHash(hash);
		nouveau.setStatut(StatutIdempotence.EN_COURS);
		nouveau.setCreeLe(maintenant);
		nouveau.setExpireLe(maintenant.plus(ttlHeures, ChronoUnit.HOURS));

		try {
			repository.saveAndFlush(nouveau);
		} catch (DataIntegrityViolationException ex) {
			throw EngagementMetierException.conflict("IDEMPOTENCY_IN_PROGRESS",
					"Une requête identique avec cette clé d'idempotence est déjà en cours de traitement.");
		}
		return Optional.empty();
	}

	private void enregistrerSucces(
			UUID compteId,
			String methodeChemin,
			String cle,
			int httpStatus,
			Object body) {
		repository.findByCompteIdAndMethodeCheminAndCleIdempotence(compteId, methodeChemin, cle)
				.ifPresent(rec -> {
					rec.setStatut(StatutIdempotence.TERMINE);
					rec.setHttpStatus(httpStatus);
					rec.setReponseJson(serialiser(body));
					repository.save(rec);
				});
	}

	private void libererEnCours(UUID compteId, String methodeChemin, String cle) {
		repository.deleteByCompteIdAndMethodeCheminAndCleIdempotenceAndStatut(
				compteId, methodeChemin, cle, StatutIdempotence.EN_COURS);
	}

	@Scheduled(cron = "0 15 * * * *")
	public void purgerExpires() {
		Runnable purge = () -> {
			if (txRequired != null) {
				txRequired.executeWithoutResult(s -> repository.purgerExpires(Instant.now()));
			} else {
				repository.purgerExpires(Instant.now());
			}
		};
		VerrouPlanificateur verrou = verrouProvider != null ? verrouProvider.getIfAvailable() : null;
		if (verrou != null) {
			verrou.executerSiLibre("eng_idempotency_purge", purge);
		} else {
			purge.run();
		}
	}

	public String calculerHash(Object payload) {
		String json = serialiser(payload);
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hashBytes = digest.digest(json.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hashBytes);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 indisponible", e);
		}
	}

	private String serialiser(Object obj) {
		if (obj == null) {
			return "";
		}
		try {
			return objectMapper.writeValueAsString(obj);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("Impossible de sérialiser l'objet d'idempotence", e);
		}
	}

	private <T> T deserialiser(String json, Class<T> type) {
		if (json == null || json.isBlank()) {
			return null;
		}
		try {
			return objectMapper.readValue(json, type);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("Impossible de désérialiser la réponse idempotente", e);
		}
	}

	public record RejeuResultat<T>(int httpStatus, T corps) {
	}
}
