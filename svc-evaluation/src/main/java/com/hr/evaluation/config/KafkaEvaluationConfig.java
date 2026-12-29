package com.hr.evaluation.config;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Producteur et consommateur Kafka déclarés explicitement : Spring Boot 4 n'auto-configure plus de
 * {@link KafkaTemplate} ni de fabrique de conteneur avec la seule dépendance spring-kafka (SCRUM-31).
 * Les messages sont sérialisés en JSON par {@code EvaluationEventPublisher}, comme dans svc-referentiel-rh.
 */
@Configuration
@EnableKafka
@ConditionalOnProperty(name = "spring.kafka.bootstrap-servers")
public class KafkaEvaluationConfig {

	@Value("${spring.kafka.bootstrap-servers}")
	private String bootstrapServers;

	@Bean
	public ProducerFactory<String, String> evaluationProducerFactory() {
		Map<String, Object> config = new HashMap<>();
		config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
		config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
		config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
		// Ne pas bloquer une activation de campagne si le broker est indisponible
		config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5_000);
		return new DefaultKafkaProducerFactory<>(config);
	}

	@Bean
	public KafkaTemplate<String, String> evaluationKafkaTemplate(ProducerFactory<String, String> evaluationProducerFactory) {
		return new KafkaTemplate<>(evaluationProducerFactory);
	}

	@Bean
	public ConsumerFactory<String, String> reglesCacheConsumerFactory() {
		Map<String, Object> config = new HashMap<>();
		config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
		// groupId unique par instance afin que chaque instance évince son propre cache Caffeine local.
		config.put(ConsumerConfig.GROUP_ID_CONFIG, "svc-evaluation-regles-cache-" + UUID.randomUUID());
		config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");
		return new DefaultKafkaConsumerFactory<>(config, new StringDeserializer(), new StringDeserializer());
	}

	/**
	 * Fabrique légère dédiée à l'invalidation du cache Caffeine des règles métier
	 * ({@code rh.workflow.regles.modifiees}) — sans DLT lourde.
	 */
	@Bean
	public ConcurrentKafkaListenerContainerFactory<String, String> reglesCacheKafkaListenerContainerFactory() {
		ConcurrentKafkaListenerContainerFactory<String, String> factory =
				new ConcurrentKafkaListenerContainerFactory<>();
		factory.setConsumerFactory(reglesCacheConsumerFactory());
		return factory;
	}
}
