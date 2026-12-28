package com.hr.workflow.service;

import com.hr.commun.societe.SocieteContexte;
import com.hr.workflow.config.CacheConfig;
import com.hr.workflow.config.KafkaWorkflowConfig;
import com.hr.workflow.domain.ModeActivation;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Invalidation du cache PDP {@value CacheConfig#CACHE_REGLES_PUBLIEES} et publication résiliente
 * des changements de règles métier sur le sujet Kafka {@value KafkaWorkflowConfig#SUJET_REGLES_MODIFIEES} (D-P44).
 * Ne fait jamais échouer une publication ou une bascule d'activation si Kafka est indisponible.
 */
@Component
public class RegleMetierPublicationNotifier {

	private static final Logger log = LoggerFactory.getLogger(RegleMetierPublicationNotifier.class);
	private static final String CLE_SOCIETE_DEFAUT = "DEFAULT";
	private static final String ENTETE_SOCIETE_ID = "societe_id";

	private final CacheManager cacheManager;
	private final ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider;
	private final JsonMapper jsonMapper;
	private final Clock clock;

	public RegleMetierPublicationNotifier(
			CacheManager cacheManager,
			ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider,
			JsonMapper jsonMapper,
			Clock clock) {
		this.cacheManager = cacheManager;
		this.kafkaTemplateProvider = kafkaTemplateProvider;
		this.jsonMapper = jsonMapper;
		this.clock = clock;
	}

	/**
	 * Résout l'identifiant de société courant depuis {@link SocieteContexte} (hors {@link SocieteContexte#AUCUNE}),
	 * avec repli sur le claim {@code societe_id} du {@link JwtAuthenticationToken} courant.
	 */
	public static String resoudreSocieteId() {
		String depuisContexte = SocieteContexte.couranteOuVide()
				.filter(id -> !SocieteContexte.AUCUNE.equals(id))
				.map(UUID::toString)
				.orElse(null);
		if (depuisContexte != null) {
			return depuisContexte;
		}
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth instanceof JwtAuthenticationToken jwtAuth) {
			String claim = jwtAuth.getToken().getClaimAsString(ENTETE_SOCIETE_ID);
			return normaliserSocieteId(claim);
		}
		return null;
	}

	private static String normaliserSocieteId(String raw) {
		if (raw == null) {
			return null;
		}
		String trimmed = raw.trim();
		if (trimmed.isEmpty()
				|| "AUCUNE".equalsIgnoreCase(trimmed)
				|| SocieteContexte.AUCUNE.toString().equals(trimmed)) {
			return null;
		}
		return trimmed;
	}

	/** Construit la clé de cache {@code societeKey:objetType}. */
	public static String cleCache(String societeId, String objetType) {
		String normalise = normaliserSocieteId(societeId);
		String societeKey = normalise != null ? normalise : CLE_SOCIETE_DEFAUT;
		return societeKey + ":" + objetType;
	}

	/**
	 * Planifie la notification après le commit si une transaction Spring est active,
	 * sinon l'exécute immédiatement.
	 */
	public void notifierApresCommit(String objetType, ModeActivation mode, Integer versionNumero) {
		String societeId = resoudreSocieteId();
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					notifierModification(societeId, objetType, mode, versionNumero);
				}
			});
		} else {
			notifierModification(societeId, objetType, mode, versionNumero);
		}
	}

	/** Évince le cache PDP et publie l'événement Kafka (contexte société courant ou claim JWT). */
	public void notifierModification(String objetType, ModeActivation mode, Integer versionNumero) {
		notifierModification(resoudreSocieteId(), objetType, mode, versionNumero);
	}

	/** Évince le cache PDP et publie l'événement Kafka de façon résiliente. */
	public void notifierModification(String societeId, String objetType, ModeActivation mode, Integer versionNumero) {
		String societeNormalisee = normaliserSocieteId(societeId);
		evincerCache(societeNormalisee, objetType);
		publierKafka(societeNormalisee, objetType, mode, versionNumero);
	}

	private void evincerCache(String societeId, String objetType) {
		if (cacheManager == null || objetType == null) {
			return;
		}
		Cache cache = cacheManager.getCache(CacheConfig.CACHE_REGLES_PUBLIEES);
		if (cache == null) {
			return;
		}
		if (societeId != null && !societeId.isBlank()) {
			cache.evict(cleCache(societeId, objetType));
			cache.evict(cleCache(null, objetType));
		} else {
			cache.clear();
		}
	}

	private void publierKafka(String societeId, String objetType, ModeActivation mode, Integer versionNumero) {
		KafkaTemplate<String, String> kafkaTemplate = kafkaTemplateProvider != null
				? kafkaTemplateProvider.getIfAvailable()
				: null;
		if (kafkaTemplate == null || objetType == null) {
			return;
		}
		try {
			Map<String, Object> charge = new LinkedHashMap<>();
			charge.put("evenement_id", UUID.randomUUID().toString());
			charge.put("societe_id", societeId);
			charge.put("objet_type", objetType);
			charge.put("mode", mode != null ? mode.name() : null);
			charge.put("version_numero", versionNumero);
			charge.put("horodatage", clock.instant().toString());

			String json = jsonMapper.writeValueAsString(charge);
			ProducerRecord<String, String> record = new ProducerRecord<>(
					KafkaWorkflowConfig.SUJET_REGLES_MODIFIEES, objetType, json);
			if (societeId != null && !societeId.isBlank()) {
				record.headers().add(ENTETE_SOCIETE_ID, societeId.getBytes(StandardCharsets.UTF_8));
			}
			kafkaTemplate.send(record).get(3, TimeUnit.SECONDS);
		} catch (Exception ex) {
			if (ex instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			log.warn("Échec non bloquant de publication sur {} pour {} : {}",
					KafkaWorkflowConfig.SUJET_REGLES_MODIFIEES, objetType, ex.getMessage());
		}
	}
}
