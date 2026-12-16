package com.hr.engagement.idempotence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.engagement.config.EngagementProperties;
import com.hr.engagement.web.EngagementMetierException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

	@Mock
	private IdempotencyRecordRepository repository;

	private IdempotencyService service;
	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {
		EngagementProperties props = new EngagementProperties();
		props.getIdempotence().setTtlHeures(24);
		service = new IdempotencyService(repository, objectMapper, props, null, null);
	}

	@Test
	void premierAppelExecuteActionEtEnregistreResultat() {
		UUID compteId = UUID.randomUUID();
		String cle = UUID.randomUUID().toString();
		Map<String, String> payload = Map.of("titre", "Note 1");

		when(repository.findByCompteIdAndMethodeCheminAndCleIdempotence(compteId, "POST:/api/rh/v1/admin/notes", cle))
				.thenReturn(Optional.empty());
		when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

		AtomicInteger appels = new AtomicInteger(0);
		ResponseEntity<Map> rep = service.executer(
				compteId, "POST:/api/rh/v1/admin/notes", cle, payload, 201, Map.class, () -> {
					appels.incrementAndGet();
					return Map.of("id", "123");
				});

		assertThat(rep.getStatusCode().value()).isEqualTo(201);
		assertThat(rep.getHeaders().getFirst(IdempotencyService.ENTETE_REPLAYED)).isNull();
		assertThat(rep.getBody()).containsEntry("id", "123");
		assertThat(appels.get()).isEqualTo(1);
	}

	@Test
	void rejeuMemeCleMemePayloadRetourneReponseCacheeAvecEntete() throws Exception {
		UUID compteId = UUID.randomUUID();
		String cle = UUID.randomUUID().toString();
		Map<String, String> payload = Map.of("titre", "Note 1");

		EngIdempotencyRecord existant = new EngIdempotencyRecord();
		existant.setCompteId(compteId);
		existant.setCleIdempotence(cle);
		existant.setRequestHash(service.calculerHash(payload));
		existant.setStatut(StatutIdempotence.TERMINE);
		existant.setHttpStatus(201);
		existant.setReponseJson(objectMapper.writeValueAsString(Map.of("id", "cached-123")));
		existant.setExpireLe(Instant.now().plus(1, ChronoUnit.HOURS));

		when(repository.findByCompteIdAndMethodeCheminAndCleIdempotence(compteId, "POST:/api/rh/v1/admin/notes", cle))
				.thenReturn(Optional.of(existant));

		AtomicInteger appels = new AtomicInteger(0);
		ResponseEntity<Map> rep = service.executer(
				compteId, "POST:/api/rh/v1/admin/notes", cle, payload, 201, Map.class, () -> {
					appels.incrementAndGet();
					return Map.of("id", "new");
				});

		assertThat(rep.getStatusCode().value()).isEqualTo(201);
		assertThat(rep.getHeaders().getFirst(IdempotencyService.ENTETE_REPLAYED)).isEqualTo("true");
		assertThat(rep.getBody()).containsEntry("id", "cached-123");
		assertThat(appels.get()).isZero();
	}

	@Test
	void rejeuMemeClePayloadDifferentLeve422() {
		UUID compteId = UUID.randomUUID();
		String cle = UUID.randomUUID().toString();

		EngIdempotencyRecord existant = new EngIdempotencyRecord();
		existant.setRequestHash(service.calculerHash(Map.of("titre", "Note A")));
		existant.setStatut(StatutIdempotence.TERMINE);
		existant.setExpireLe(Instant.now().plus(1, ChronoUnit.HOURS));

		when(repository.findByCompteIdAndMethodeCheminAndCleIdempotence(compteId, "POST:/api/rh/v1/admin/notes", cle))
				.thenReturn(Optional.of(existant));

		assertThatThrownBy(() -> service.executer(
				compteId, "POST:/api/rh/v1/admin/notes", cle, Map.of("titre", "Note B"), 201, Map.class, Map::of))
				.isInstanceOf(EngagementMetierException.class)
				.satisfies(ex -> {
					EngagementMetierException eme = (EngagementMetierException) ex;
					assertThat(eme.getHttpStatus()).isEqualTo(422);
					assertThat(eme.getCode()).isEqualTo("IDEMPOTENCY_KEY_REUSED_DIFFERENT_PAYLOAD");
				});
	}

	@Test
	void requeteEnCoursConcurrenteLeve409() {
		UUID compteId = UUID.randomUUID();
		String cle = UUID.randomUUID().toString();
		Map<String, String> payload = Map.of("titre", "Note A");

		EngIdempotencyRecord existant = new EngIdempotencyRecord();
		existant.setRequestHash(service.calculerHash(payload));
		existant.setStatut(StatutIdempotence.EN_COURS);
		existant.setExpireLe(Instant.now().plus(1, ChronoUnit.HOURS));

		when(repository.findByCompteIdAndMethodeCheminAndCleIdempotence(compteId, "POST:/api/rh/v1/admin/notes", cle))
				.thenReturn(Optional.of(existant));

		assertThatThrownBy(() -> service.executer(
				compteId, "POST:/api/rh/v1/admin/notes", cle, payload, 201, Map.class, Map::of))
				.isInstanceOf(EngagementMetierException.class)
				.satisfies(ex -> {
					EngagementMetierException eme = (EngagementMetierException) ex;
					assertThat(eme.getHttpStatus()).isEqualTo(409);
					assertThat(eme.getCode()).isEqualTo("IDEMPOTENCY_IN_PROGRESS");
				});
	}
}
