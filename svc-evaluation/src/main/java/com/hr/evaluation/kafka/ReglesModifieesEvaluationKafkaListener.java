package com.hr.evaluation.kafka;

import com.hr.evaluation.client.EvaluationWorkflowMoteurClient;
import com.hr.evaluation.service.ReglesMetierCacheEvaluation;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Invalide le cache Caffeine local des règles métier {@code REGLES_EVALUATIONS} dès qu'une règle
 * ou un mode d'activation change dans {@code svc-workflow} (topic {@code rh.workflow.regles.modifiees}, D-P45).
 */
@Component
@ConditionalOnProperty(name = "spring.kafka.bootstrap-servers")
public class ReglesModifieesEvaluationKafkaListener {

	private static final Logger log = LoggerFactory.getLogger(ReglesModifieesEvaluationKafkaListener.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final ReglesMetierCacheEvaluation cache;

	public ReglesModifieesEvaluationKafkaListener(ReglesMetierCacheEvaluation cache) {
		this.cache = cache;
	}

	@KafkaListener(
			topics = "rh.workflow.regles.modifiees",
			groupId = "#{'svc-evaluation-regles-cache-' + T(java.util.UUID).randomUUID().toString()}",
			containerFactory = "reglesCacheKafkaListenerContainerFactory")
	public void onReglesModifiees(ConsumerRecord<String, String> record) {
		if (record == null || record.value() == null || record.value().isBlank()) {
			return;
		}
		try {
			JsonNode root = JSON.readTree(record.value());
			String objetType = texte(root, "objet_type");
			String societeId = texte(root, "societe_id");
			if (objetType == null
					|| EvaluationWorkflowMoteurClient.OBJET_TYPE_REGLES_EVALUATIONS.equalsIgnoreCase(objetType)) {
				cache.invalider(societeId, EvaluationWorkflowMoteurClient.OBJET_TYPE_REGLES_EVALUATIONS);
				log.debug("Cache règles évaluations invalidé societeId={} objetType={}", societeId, objetType);
			}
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
