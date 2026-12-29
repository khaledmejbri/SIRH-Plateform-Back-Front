package com.hr.referentiel.config;

import com.hr.referentiel.kafka.CollaborateurCompteCreeEvent;
import com.hr.referentiel.kafka.CollaborateurCompteDemandeEvent;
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
import org.springframework.kafka.core.*;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Configuration
@EnableKafka
@ConditionalOnProperty(name = "spring.kafka.bootstrap-servers")
public class KafkaReferentielConfig {

	@Value("${spring.kafka.bootstrap-servers}")
	private String bootstrapServers;

	@Bean
	public ProducerFactory<String, CollaborateurCompteDemandeEvent> collaborateurDemandeProducerFactory() {
		Map<String, Object> config = new HashMap<>();
		config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
		config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
		config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JacksonJsonSerializer.class);
		config.put(JacksonJsonSerializer.ADD_TYPE_INFO_HEADERS, false);
		// Evite de bloquer longtemps le pool async si le broker est indisponible
		config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5_000);
		return new DefaultKafkaProducerFactory<>(config);
	}

	@Bean
	public KafkaTemplate<String, CollaborateurCompteDemandeEvent> collaborateurCompteDemandeKafkaTemplate(
			ProducerFactory<String, CollaborateurCompteDemandeEvent> f) {
		return new KafkaTemplate<>(f);
	}

	@Bean
	public ProducerFactory<String, String> stringProducerFactory() {
		Map<String, Object> config = new HashMap<>();
		config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
		config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
		config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
		return new DefaultKafkaProducerFactory<>(config);
	}

	@Bean
	public KafkaTemplate<String, String> kafkaTemplate(ProducerFactory<String, String> f) {
		return new KafkaTemplate<>(f);
	}

	@Bean
	public ConsumerFactory<String, CollaborateurCompteCreeEvent> collaborateurCreeConsumerFactory(
			@Value("${spring.application.name:svc-referentiel-rh}") String appName) {
		Map<String, Object> config = new HashMap<>();
		config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
		config.put(ConsumerConfig.GROUP_ID_CONFIG, appName + "-compte-cree");
		JacksonJsonDeserializer<CollaborateurCompteCreeEvent> deser =
				new JacksonJsonDeserializer<>(CollaborateurCompteCreeEvent.class, false);
		deser.addTrustedPackages("*");
		return new DefaultKafkaConsumerFactory<>(config, new StringDeserializer(), deser);
	}

	@Bean
	public ConcurrentKafkaListenerContainerFactory<String, CollaborateurCompteCreeEvent> collaborateurCreeKafkaListenerContainerFactory(@Value("${spring.application.name:svc-referentiel-rh}") String appName) {
		ConcurrentKafkaListenerContainerFactory<String, CollaborateurCompteCreeEvent> factory =
				new ConcurrentKafkaListenerContainerFactory<>();
		factory.setConsumerFactory(collaborateurCreeConsumerFactory(appName));
		factory.setAutoStartup(false);
		return factory;
	}

	@Bean
	public ConsumerFactory<String, String> societesConsumerFactory(
			@Value("${spring.application.name:svc-referentiel-rh}") String appName) {
		Map<String, Object> config = new HashMap<>();
		config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
		config.put(ConsumerConfig.GROUP_ID_CONFIG, appName + "-societes");
		return new DefaultKafkaConsumerFactory<>(config, new StringDeserializer(), new StringDeserializer());
	}

	@Bean
	public ConcurrentKafkaListenerContainerFactory<String, String> societesKafkaListenerContainerFactory(
			@Value("${spring.application.name:svc-referentiel-rh}") String appName) {
		ConcurrentKafkaListenerContainerFactory<String, String> factory =
				new ConcurrentKafkaListenerContainerFactory<>();
		factory.setConsumerFactory(societesConsumerFactory(appName));
		factory.setAutoStartup(false);
		return factory;
	}

	@Bean
	public ConsumerFactory<String, String> workflowEvenementsConsumerFactory() {
		Map<String, Object> config = new HashMap<>();
		config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
		config.put(ConsumerConfig.GROUP_ID_CONFIG, "svc-referentiel-rh-workflow");
		return new DefaultKafkaConsumerFactory<>(config, new StringDeserializer(), new StringDeserializer());
	}

	/**
	 * D-W5-09 : consommateur {@code rh.workflow.evenements} (groupe {@code svc-referentiel-rh-workflow}),
	 * reprise 1 s, 5 s, 30 s puis {@code rh.workflow.evenements.DLT}.
	 */
	@Bean
	public ConcurrentKafkaListenerContainerFactory<String, String> workflowEvenementsKafkaListenerContainerFactory(
			KafkaTemplate<String, String> kafkaTemplate) {
		ConcurrentKafkaListenerContainerFactory<String, String> factory =
				new ConcurrentKafkaListenerContainerFactory<>();
		factory.setConsumerFactory(workflowEvenementsConsumerFactory());
		factory.setAutoStartup(false);
		var recoverer = new org.springframework.kafka.listener.DeadLetterPublishingRecoverer(
				kafkaTemplate,
				(record, ex) -> new org.apache.kafka.common.TopicPartition("rh.workflow.evenements.DLT", -1));
		long[] delaisMs = {1_000L, 5_000L, 30_000L};
		org.springframework.util.backoff.BackOff backOff = () -> new org.springframework.util.backoff.BackOffExecution() {
			private int essai = 0;

			@Override
			public long nextBackOff() {
				return essai < delaisMs.length ? delaisMs[essai++] : STOP;
			}
		};
		factory.setCommonErrorHandler(new org.springframework.kafka.listener.DefaultErrorHandler(recoverer, backOff));
		return factory;
	}

	@Bean
	public ConsumerFactory<String, String> reglesCacheConsumerFactory() {
		Map<String, Object> config = new HashMap<>();
		config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
		// groupId unique par instance afin que chaque pod évince son propre cache Caffeine local.
		config.put(ConsumerConfig.GROUP_ID_CONFIG, "svc-referentiel-rh-regles-cache-" + UUID.randomUUID());
		config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");
		return new DefaultKafkaConsumerFactory<>(config, new StringDeserializer(), new StringDeserializer());
	}

	/**
	 * Fabrique légère dédiée à l'invalidation du cache Caffeine des règles métier
	 * ({@code rh.workflow.regles.modifiees}, D-P44) — démarrée par {@code DemarrageOrchestrateur}.
	 */
	@Bean
	public ConcurrentKafkaListenerContainerFactory<String, String> reglesCacheKafkaListenerContainerFactory() {
		ConcurrentKafkaListenerContainerFactory<String, String> factory =
				new ConcurrentKafkaListenerContainerFactory<>();
		factory.setConsumerFactory(reglesCacheConsumerFactory());
		factory.setAutoStartup(false);
		return factory;
	}
}
