package com.hr.referentiel.service;

import com.hr.commun.societe.SocieteContexte;
import com.hr.referentiel.client.WorkflowMoteurClient;
import com.hr.referentiel.client.WorkflowMoteurClient.ContexteEvaluationRegle;
import com.hr.referentiel.kafka.ReglesModifieesReferentielKafkaListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.lang.reflect.Constructor;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ReglesMetierCacheReferentielTest {

	@AfterEach
	void nettoyerContexte() {
		SocieteContexte.effacer();
	}

	@Test
	@DisplayName("Cache Caffeine : normalisation AUCUNE / UUID sentinel vers _DEFAUT_")
	void normalisationSocieteVersDefaut() {
		ReglesMetierCacheReferentiel cache = new ReglesMetierCacheReferentiel();
		Map<String, Object> actions = Map.of("mode_file_traitement", "FIFO_STRICT");

		cache.stockerResultat("AUCUNE", "REGLES_DOCUMENTS", "k=1", actions);

		assertThat(cache.lireResultat(null, "regles_documents", "k=1")).isPresent();
		assertThat(cache.lireResultat("", "REGLES_DOCUMENTS", "k=1")).isPresent();
		assertThat(cache.lireResultat(SocieteContexte.AUCUNE.toString(), "REGLES_DOCUMENTS", "k=1"))
				.hasValueSatisfying(opt -> assertThat(opt).contains(actions));
	}

	@Test
	@DisplayName("Invalidation ciblée sur une société purge la société ET _DEFAUT_, sans toucher une autre société ni un autre type")
	void invalidationCibleePurgeSocieteEtDefaut() {
		ReglesMetierCacheReferentiel cache = new ReglesMetierCacheReferentiel();
		String socA = UUID.randomUUID().toString();
		String socB = UUID.randomUUID().toString();

		cache.stockerResultat(socA, "REGLES_DOCUMENTS", "e1", Map.of("sla_heures", 12));
		cache.stockerResultat("AUCUNE", "REGLES_DOCUMENTS", "e2", Map.of("sla_heures", 24));
		cache.stockerResultat(socB, "REGLES_DOCUMENTS", "e3", Map.of("sla_heures", 48));
		cache.stockerResultat(socA, "REGLES_CONGES", "e4", Map.of("delai_prevenance_jours", 5));
		cache.marquerModeInactif(socA, "REGLES_DOCUMENTS", true);
		cache.marquerModeInactif(socB, "REGLES_DOCUMENTS", true);

		cache.invalider(socA, "REGLES_DOCUMENTS");

		assertThat(cache.lireResultat(socA, "REGLES_DOCUMENTS", "e1")).isEmpty();
		assertThat(cache.lireResultat("AUCUNE", "REGLES_DOCUMENTS", "e2")).isEmpty();
		assertThat(cache.estModeInactifConnu(socA, "REGLES_DOCUMENTS")).isFalse();

		assertThat(cache.lireResultat(socB, "REGLES_DOCUMENTS", "e3")).isPresent();
		assertThat(cache.estModeInactifConnu(socB, "REGLES_DOCUMENTS")).isTrue();
		assertThat(cache.lireResultat(socA, "REGLES_CONGES", "e4")).isPresent();
	}

	@Test
	@DisplayName("Empreinte déterministe indépendante de l'ordre des clés et tolérante aux null")
	void empreinteDeterministe() {
		Map<String, Object> m1 = new LinkedHashMap<>();
		m1.put("b", "valB");
		m1.put("a", null);
		m1.put("c", 3);

		Map<String, Object> m2 = new LinkedHashMap<>();
		m2.put("c", 3);
		m2.put("b", "valB");
		m2.put("a", null);

		assertThat(ReglesMetierCacheReferentiel.empreinte(m1))
				.isEqualTo(ReglesMetierCacheReferentiel.empreinte(m2))
				.isEqualTo("a=<null>|b=valB|c=3");
	}

	@Test
	@DisplayName("Listener Kafka rh.workflow.regles.modifiees évince le cache et ignore un JSON malformé")
	void kafkaListenerEvinceEtResisteAuJsonInvalide() {
		ReglesMetierCacheReferentiel cache = new ReglesMetierCacheReferentiel();
		ReglesModifieesReferentielKafkaListener listener = new ReglesModifieesReferentielKafkaListener(cache);
		String socId = UUID.randomUUID().toString();

		cache.stockerResultat(socId, "REGLES_CONGES", "type_conge=ANNUEL", Map.of("delai_prevenance_jours", 10));
		cache.stockerResultat(socId, "REGLES_DOCUMENTS", "type_document=ATTESTATION", Map.of("sla_heures", 12));

		String jsonValide = "{\"evenement_id\":\"e1\",\"societe_id\":\"" + socId
				+ "\",\"objet_type\":\"REGLES_CONGES\",\"mode\":\"MOTEUR\",\"version_numero\":2}";
		listener.onReglesModifiees(new ConsumerRecord<>("rh.workflow.regles.modifiees", 0, 1L, socId, jsonValide));

		assertThat(cache.lireResultat(socId, "REGLES_CONGES", "type_conge=ANNUEL")).isEmpty();
		assertThat(cache.lireResultat(socId, "REGLES_DOCUMENTS", "type_document=ATTESTATION")).isPresent();

		assertDoesNotThrow(() -> listener.onReglesModifiees(
				new ConsumerRecord<>("rh.workflow.regles.modifiees", 0, 2L, socId, "{json-casse")));
		assertDoesNotThrow(() -> listener.onReglesModifiees(
				new ConsumerRecord<>("rh.workflow.regles.modifiees", 0, 3L, socId, "")));
		assertDoesNotThrow(() -> listener.onReglesModifiees(null));
	}

	@Test
	@DisplayName("WorkflowMoteurClient.evaluerLotRegles : succès avec X-Societe-Id et repli Optional.empty() sur 500")
	void workflowMoteurClientEvaluerLotRegles() throws Exception {
		UUID socId = UUID.randomUUID();
		SocieteContexte.definir(socId);

		RestClient.Builder builder = RestClient.builder().baseUrl("http://wf.test");
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		WorkflowMoteurClient client = instancierClient(builder.build(), "secret-tok");

		server.expect(requestTo("http://wf.test/internal/workflow/v1/regles-metier/REGLES_DOCUMENTS/evaluer-lot"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("X-Internal-Token", "secret-tok"))
				.andExpect(header("X-Societe-Id", socId.toString()))
				.andRespond(withSuccess("""
						{
						  "actif_effectif": true,
						  "mode": "MOTEUR",
						  "modele_code": "REG_DOC",
						  "version_numero": 1,
						  "mode_evaluation": "PREMIERE_CORRESPONDANCE",
						  "resultats": {
						    "k1": {
						      "regles_appliquees": ["R1"],
						      "regles_libelles": ["FIFO strict"],
						      "utilise_defaut": false,
						      "actions": { "mode_file_traitement": "FIFO_STRICT", "sla_heures": 12 }
						    }
						  }
						}
						""", MediaType.APPLICATION_JSON));

		var rep = client.evaluerLotRegles("regles_documents", List.of(new ContexteEvaluationRegle("k1", Map.of("type_document", "ATT"))));
		assertThat(rep).isPresent();
		assertThat(rep.get().actifEffectif()).isTrue();
		assertThat(rep.get().resultats().get("k1").actions()).containsEntry("mode_file_traitement", "FIFO_STRICT");

		server.verify();
		server.reset();

		server.expect(requestTo("http://wf.test/internal/workflow/v1/regles-metier/REGLES_DOCUMENTS/evaluer-lot"))
				.andRespond(withServerError());

		var enPanne = client.evaluerLotRegles("REGLES_DOCUMENTS", List.of(new ContexteEvaluationRegle("k2", Map.of())));
		assertThat(enPanne).isEmpty();
		server.verify();
	}

	private static WorkflowMoteurClient instancierClient(RestClient restClient, String token) throws Exception {
		Constructor<WorkflowMoteurClient> ctor =
				WorkflowMoteurClient.class.getDeclaredConstructor(RestClient.class, String.class);
		ctor.setAccessible(true);
		return ctor.newInstance(restClient, token);
	}
}
