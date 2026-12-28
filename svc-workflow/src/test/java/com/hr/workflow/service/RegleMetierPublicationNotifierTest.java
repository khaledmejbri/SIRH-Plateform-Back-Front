package com.hr.workflow.service;

import com.hr.commun.societe.SocieteContexte;
import com.hr.workflow.config.CacheConfig;
import com.hr.workflow.config.KafkaWorkflowConfig;
import com.hr.workflow.domain.ModeActivation;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.Cache;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RegleMetierPublicationNotifierTest {

	@Mock private ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider;
	@Mock private KafkaTemplate<String, String> kafkaTemplate;

	private SimpleCacheManager cacheManager;
	private Cache cache;
	private final JsonMapper jsonMapper = JsonMapper.builder().build();
	private RegleMetierPublicationNotifier notifier;

	@BeforeEach
	void setUp() {
		cacheManager = new SimpleCacheManager();
		cache = new CaffeineCache(CacheConfig.CACHE_REGLES_PUBLIEES, Caffeine.newBuilder().maximumSize(200).build());
		cacheManager.setCaches(List.of(cache));
		cacheManager.initializeCaches();

		notifier = new RegleMetierPublicationNotifier(
				cacheManager,
				kafkaTemplateProvider,
				jsonMapper,
				Clock.fixed(Instant.parse("2026-12-28T10:00:00Z"), ZoneOffset.UTC));
	}

	@AfterEach
	void tearDown() {
		SocieteContexte.effacer();
		SecurityContextHolder.clearContext();
	}

	@Test
	void notifierModification_evinceCacheEtPublieKafkaAvecEnteteSociete() {
		UUID societeId = UUID.randomUUID();
		String cle = RegleMetierPublicationNotifier.cleCache(societeId.toString(), "POINTAGE");
		String cleAutre = RegleMetierPublicationNotifier.cleCache(societeId.toString(), "TEMPS_TRAVAIL");
		cache.put(cle, "valeur-pointage");
		cache.put(cleAutre, "valeur-temps");

		when(kafkaTemplateProvider.getIfAvailable()).thenReturn(kafkaTemplate);
		CompletableFuture<SendResult<String, String>> ok = CompletableFuture.completedFuture(null);
		when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(ok);

		SocieteContexte.definir(societeId);
		notifier.notifierModification("POINTAGE", ModeActivation.MOTEUR, 4);

		// Éviction ciblée de societeId:POINTAGE ET DEFAULT:POINTAGE
		assertThat(cache.get(cle)).isNull();
		assertThat(cache.get(RegleMetierPublicationNotifier.cleCache(null, "POINTAGE"))).isNull();
		assertThat(cache.get(cleAutre)).isNotNull();

		// Vérification message Kafka
		ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
		verify(kafkaTemplate).send(captor.capture());
		ProducerRecord<String, String> record = captor.getValue();
		assertThat(record.topic()).isEqualTo(KafkaWorkflowConfig.SUJET_REGLES_MODIFIEES);
		assertThat(record.key()).isEqualTo("POINTAGE");
		assertThat(new String(record.headers().lastHeader("societe_id").value(), StandardCharsets.UTF_8))
				.isEqualTo(societeId.toString());

		JsonNode json = jsonMapper.readTree(record.value());
		assertThat(json.get("evenement_id").asString()).isNotBlank();
		assertThat(json.get("societe_id").asString()).isEqualTo(societeId.toString());
		assertThat(json.get("objet_type").asString()).isEqualTo("POINTAGE");
		assertThat(json.get("mode").asString()).isEqualTo("MOTEUR");
		assertThat(json.get("version_numero").asInt()).isEqualTo(4);
		assertThat(json.get("horodatage").asString()).isEqualTo("2026-12-28T10:00:00Z");
	}

	@Test
	void notifierModification_sansSociete_videCacheEtNeLancePasSiKafkaAbsent() {
		cache.put("DEFAULT:TEMPS_TRAVAIL", "v1");
		cache.put("soc1:TEMPS_TRAVAIL", "v2");
		when(kafkaTemplateProvider.getIfAvailable()).thenReturn(null);

		assertThatCode(() -> notifier.notifierModification("TEMPS_TRAVAIL", null, 2))
				.doesNotThrowAnyException();

		assertThat(cache.get("DEFAULT:TEMPS_TRAVAIL")).isNull();
		assertThat(cache.get("soc1:TEMPS_TRAVAIL")).isNull();
	}

	@Test
	void notifierModification_resilienteSiKafkaEnErreur() {
		cache.put("DEFAULT:POINTAGE", "v1");
		when(kafkaTemplateProvider.getIfAvailable()).thenReturn(kafkaTemplate);
		when(kafkaTemplate.send(any(ProducerRecord.class)))
				.thenReturn(CompletableFuture.failedFuture(new RuntimeException("Broker indisponible")));

		assertThatCode(() -> notifier.notifierModification("POINTAGE", ModeActivation.MOTEUR, 1))
				.doesNotThrowAnyException();

		assertThat(cache.get("DEFAULT:POINTAGE")).isNull();
	}

	@Test
	void notifierModification_repliClaimJwt_etFiltreSocieteAucune() {
		UUID societeJwt = UUID.randomUUID();
		Jwt jwt = Jwt.withTokenValue("token")
				.header("alg", "none")
				.claim("societe_id", societeJwt.toString())
				.build();
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));

		// SocieteContexte.AUCUNE doit être ignoré -> repli sur claim JWT
		SocieteContexte.definir(SocieteContexte.AUCUNE);
		cache.put(RegleMetierPublicationNotifier.cleCache(societeJwt.toString(), "POINTAGE"), "v-soc");
		cache.put(RegleMetierPublicationNotifier.cleCache(null, "POINTAGE"), "v-def");
		cache.put(RegleMetierPublicationNotifier.cleCache(societeJwt.toString(), "TEMPS_TRAVAIL"), "v-autre");

		when(kafkaTemplateProvider.getIfAvailable()).thenReturn(kafkaTemplate);
		when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));

		notifier.notifierModification("POINTAGE", ModeActivation.MOTEUR, 7);

		assertThat(cache.get(RegleMetierPublicationNotifier.cleCache(societeJwt.toString(), "POINTAGE"))).isNull();
		assertThat(cache.get(RegleMetierPublicationNotifier.cleCache(null, "POINTAGE"))).isNull();
		assertThat(cache.get(RegleMetierPublicationNotifier.cleCache(societeJwt.toString(), "TEMPS_TRAVAIL"))).isNotNull();

		ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
		verify(kafkaTemplate).send(captor.capture());
		ProducerRecord<String, String> record = captor.getValue();
		assertThat(new String(record.headers().lastHeader("societe_id").value(), StandardCharsets.UTF_8))
				.isEqualTo(societeJwt.toString());
		JsonNode json = jsonMapper.readTree(record.value());
		assertThat(json.get("societe_id").asString()).isEqualTo(societeJwt.toString());

		// Claim "AUCUNE" ignoré -> résolu à null
		Jwt jwtAucune = Jwt.withTokenValue("token")
				.header("alg", "none")
				.claim("societe_id", "AUCUNE")
				.build();
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwtAucune));
		assertThat(RegleMetierPublicationNotifier.resoudreSocieteId()).isNull();
	}
}
