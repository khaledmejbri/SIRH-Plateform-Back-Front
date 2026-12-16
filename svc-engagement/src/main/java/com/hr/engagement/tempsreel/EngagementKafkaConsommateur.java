package com.hr.engagement.tempsreel;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.commun.societe.SocieteKafka;
import com.hr.engagement.config.KafkaEngagementConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Consommateur Kafka du topic {@code rh.engagement.evenements} : diffuse les événements SSE
 * aux clients connectés de la société concernée.
 */
@Component
@ConditionalOnProperty(name = "spring.kafka.bootstrap-servers")
public class EngagementKafkaConsommateur {

	private static final Logger log = LoggerFactory.getLogger(EngagementKafkaConsommateur.class);

	private final SseHubService sseHubService;
	private final ObjectMapper objectMapper;

	public EngagementKafkaConsommateur(SseHubService sseHubService, ObjectMapper objectMapper) {
		this.sseHubService = sseHubService;
		this.objectMapper = objectMapper;
	}

	@KafkaListener(
			topics = KafkaEngagementConfig.SUJET_ENGAGEMENT_EVENEMENTS,
			containerFactory = "kafkaListenerContainerFactory")
	public void recevoirEvenement(ConsumerRecord<String, String> record) {
		Optional<UUID> societeOpt = SocieteKafka.lireEntete(record);
		if (societeOpt.isEmpty() || record.value() == null) {
			return;
		}
		UUID societeId = societeOpt.get();
		try {
			JsonNode node = objectMapper.readTree(record.value());
			String type = node.hasNonNull("type") ? node.get("type").asText() : "EVENEMENT";
			sseHubService.diffuser(societeId, type, record.value());
		} catch (Exception ex) {
			log.debug("Message engagement ignoré : {}", ex.getMessage());
		}
	}
}
