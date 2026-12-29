package com.hr.referentiel.kafka;

import com.hr.referentiel.service.ReglesMetierCacheReferentiel;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Invalide le cache Caffeine local des règles métier dès qu'une règle ou un mode d'activation
 * change dans {@code svc-workflow} (topic {@code rh.workflow.regles.modifiees}, D-P44).
 */
@Component
@ConditionalOnProperty(name = "spring.kafka.bootstrap-servers")
public class ReglesModifieesReferentielKafkaListener {

	private static final Logger log = LoggerFactory.getLogger(ReglesModifieesReferentielKafkaListener.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final ReglesMetierCacheReferentiel cache;

	public ReglesModifieesReferentielKafkaListener(ReglesMetierCacheReferentiel cache) {
		this.cache = cache;
	}

	@KafkaListener(
			topics = "rh.workflow.regles.modifiees",
			groupId = "#{'svc-referentiel-rh-regles-cache-' + T(java.util.UUID).randomUUID().toString()}",
			containerFactory = "reglesCacheKafkaListenerContainerFactory")
	public void onReglesModifiees(ConsumerRecord<String, String> record) {
		if (record == null || record.value() == null || record.value().isBlank()) {
			return;
		}
		try {
			JsonNode root = JSON.readTree(record.value());
			String objetType = texte(root, "objet_type");
			String societeId = texte(root, "societe_id");
			cache.invalider(societeId, objetType);
			log.debug("Cache règles invalidé societeId={} objetType={}", societeId, objetType);
		} catch (Exception ex) {
			log.warn("Événement rh.workflow.regles.modifiees illisible : {}", ex.getClass().getSimpleName());
		}
	}

	private static String texte(JsonNode root, String champ) {
		JsonNode n = root.get(champ);
		if (n == null || n.isNull()) {
			return null;
		}
		String s = n.asString("");
		return s.isBlank() ? null : s.trim();
	}
}
