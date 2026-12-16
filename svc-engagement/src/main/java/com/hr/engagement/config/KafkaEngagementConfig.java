package com.hr.engagement.config;

import org.apache.kafka.clients.admin.NewTopic;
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
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Producteur et consommateur Kafka explicites (Spring Boot 4) pour {@code svc-engagement}.
 */
@Configuration
@EnableKafka
@ConditionalOnProperty(name = "spring.kafka.bootstrap-servers")
public class KafkaEngagementConfig {

	public static final String SUJET_ENGAGEMENT_EVENEMENTS = "rh.engagement.evenements";
	public static final String SUJET_NOTIFICATIONS = "rh.notifications";

	@Value("${spring.kafka.bootstrap-servers}")
	private String bootstrapServers;

	@Value("${engagement.kafka.group-id:engagement-sse-${HOSTNAME:local}}")
	private String baseGroupId;

	@Bean
	public ProducerFactory<String, String> engagementProducerFactory() {
		Map<String, Object> config = new HashMap<>();
		config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
		config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
		config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
		config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5_000);
		return new DefaultKafkaProducerFactory<>(config);
	}

	@Bean
	public KafkaTemplate<String, String> engagementKafkaTemplate(
			ProducerFactory<String, String> engagementProducerFactory) {
		return new KafkaTemplate<>(engagementProducerFactory);
	}

	@Bean
	public ConsumerFactory<String, String> engagementConsumerFactory() {
		Map<String, Object> props = new HashMap<>();
		props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
		// Chaque replica SSE consomme tous les événements pour diffuser à ses clients connectés
		props.put(ConsumerConfig.GROUP_ID_CONFIG, baseGroupId + "-" + UUID.randomUUID().toString().substring(0, 8));
		props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
		props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
		props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");
		return new DefaultKafkaConsumerFactory<>(props);
	}

	@Bean
	public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
			ConsumerFactory<String, String> engagementConsumerFactory) {
		ConcurrentKafkaListenerContainerFactory<String, String> factory =
				new ConcurrentKafkaListenerContainerFactory<>();
		factory.setConsumerFactory(engagementConsumerFactory);
		return factory;
	}

	@Bean
	public NewTopic topicEngagementEvenements() {
		return TopicBuilder.name(SUJET_ENGAGEMENT_EVENEMENTS)
				.partitions(3)
				.replicas(1)
				.build();
	}

	@Bean
	public NewTopic topicNotifications() {
		return TopicBuilder.name(SUJET_NOTIFICATIONS)
				.partitions(1)
				.replicas(1)
				.build();
	}
}
