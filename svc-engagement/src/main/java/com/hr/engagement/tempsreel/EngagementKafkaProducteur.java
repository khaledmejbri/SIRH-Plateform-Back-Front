package com.hr.engagement.tempsreel;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.commun.societe.SocieteContexte;
import com.hr.commun.societe.SocieteKafka;
import com.hr.engagement.config.EngagementProperties;
import com.hr.engagement.config.KafkaEngagementConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;

/**
 * Producteur Kafka pour {@code rh.engagement.evenements} (diffusion SSE multi-replica)
 * et {@code rh.notifications} (cloche de notification persistée).
 */
@Service
public class EngagementKafkaProducteur {

	private static final Logger log = LoggerFactory.getLogger(EngagementKafkaProducteur.class);

	private final ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider;
	private final RestClient identiteRestClient;
	private final ObjectMapper objectMapper;
	private final SseHubService sseHubService;
	private final Semaphore identiteSemaphore;

	public EngagementKafkaProducteur(
			ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider,
			@Qualifier("identiteRestClient") RestClient identiteRestClient,
			ObjectMapper objectMapper,
			SseHubService sseHubService,
			EngagementProperties properties) {
		this.kafkaTemplateProvider = kafkaTemplateProvider;
		this.identiteRestClient = identiteRestClient;
		this.objectMapper = objectMapper;
		this.sseHubService = sseHubService;
		this.identiteSemaphore = new Semaphore(Math.max(1, properties.getIdentite().getMaxAppelsSimultanes()));
	}

	public void publierEvenementLive(UUID societeId, String type, Object donnees) {
		Map<String, Object> enveloppe = new LinkedHashMap<>();
		enveloppe.put("type", type);
		enveloppe.put("societeId", societeId);
		enveloppe.put("donnees", donnees);
		enveloppe.put("emisLe", Instant.now().toString());

		String json;
		try {
			json = objectMapper.writeValueAsString(enveloppe);
		} catch (Exception ex) {
			log.warn("Erreur sérialisation événement live {} : {}", type, ex.getMessage());
			return;
		}

		KafkaTemplate<String, String> template = kafkaTemplateProvider.getIfAvailable();
		if (template == null) {
			sseHubService.diffuser(societeId, type, json);
			return;
		}
		try {
			ProducerRecord<String, String> record = new ProducerRecord<>(
					KafkaEngagementConfig.SUJET_ENGAGEMENT_EVENEMENTS,
					societeId.toString(),
					json);
			SocieteKafka.ajouterEntete(record, societeId);
			template.send(record);
		} catch (Exception ex) {
			log.warn("Kafka indisponible pour {} ({}), diffusion SSE locale directe", type, ex.getMessage());
			sseHubService.diffuser(societeId, type, json);
		}
	}

	public void notifierPublicationNote(
			UUID societeId, UUID noteId, String numero, String titre, UUID auteurCompteId, String auteurNom) {
		List<UUID> comptes = chargerComptesActifs(societeId);
		for (UUID destinataire : comptes) {
			if (destinataire == null || destinataire.equals(auteurCompteId)) {
				continue;
			}
			UUID notifId = UUID.nameUUIDFromBytes(
					("NOTE_PUBLIEE:" + noteId + ":" + destinataire).getBytes(StandardCharsets.UTF_8));
			envoyerNotification(
					societeId,
					destinataire,
					notifId,
					"NOTE_SERVICE_PUBLIEE",
					"Nouvelle note de service : " + titre,
					auteurNom + " a publié la note " + numero + " — " + titre,
					noteId,
					numero);
		}
	}

	public void notifierCommentaireNote(
			UUID societeId,
			UUID noteId,
			String numero,
			String titreNote,
			UUID noteAuteurCompteId,
			UUID commentaireId,
			UUID commentaireAuteurCompteId,
			String commentaireAuteurNom) {
		if (noteAuteurCompteId == null || noteAuteurCompteId.equals(commentaireAuteurCompteId)) {
			return;
		}
		UUID notifId = UUID.nameUUIDFromBytes(
				("NOTE_COMMENTAIRE:" + commentaireId + ":" + noteAuteurCompteId).getBytes(StandardCharsets.UTF_8));
		envoyerNotification(
				societeId,
				noteAuteurCompteId,
				notifId,
				"NOTE_SERVICE_COMMENTAIRE",
				"Nouveau commentaire sur " + numero,
				commentaireAuteurNom + " a commenté la note « " + titreNote + " ».",
				noteId,
				numero);
	}

	private void envoyerNotification(
			UUID societeId,
			UUID destinataire,
			UUID notificationId,
			String evenement,
			String sujet,
			String contenu,
			UUID noteId,
			String numero) {
		KafkaTemplate<String, String> template = kafkaTemplateProvider.getIfAvailable();
		if (template == null) {
			return;
		}
		Map<String, Object> msg = new LinkedHashMap<>();
		msg.put("type", "WEBSOCKET");
		msg.put("recipient", destinataire.toString());
		msg.put("subject", sujet);
		msg.put("content", contenu);
		msg.put("notification_id", notificationId.toString());
		msg.put("evenement", evenement);
		msg.put("objet_type", "NOTE_SERVICE");
		msg.put("objet_id", noteId.toString());
		msg.put("objet_numero", numero);
		msg.put("emis_le", Instant.now().toString());

		try {
			String json = objectMapper.writeValueAsString(msg);
			ProducerRecord<String, String> record = new ProducerRecord<>(
					KafkaEngagementConfig.SUJET_NOTIFICATIONS,
					destinataire.toString(),
					json);
			SocieteKafka.ajouterEntete(record, societeId);
			template.send(record);
		} catch (Exception ex) {
			log.debug("Envoi notification {} ignoré : {}", evenement, ex.getMessage());
		}
	}

	private List<UUID> chargerComptesActifs(UUID societeId) {
		if (!identiteSemaphore.tryAcquire()) {
			log.debug("Sémaphore identité saturé lors de la récupération des comptes actifs");
			return List.of();
		}
		try {
			return SocieteContexte.executer(societeId, () -> {
				try {
					List<UUID> ids = identiteRestClient.get()
							.uri("/internal/identite/v1/comptes/actifs-ids")
							.retrieve()
							.body(new ParameterizedTypeReference<>() {
							});
					return ids != null ? ids : List.of();
				} catch (Exception ex) {
					log.debug("Impossible de lister les comptes actifs pour notification ({})", ex.getMessage());
					return List.of();
				}
			});
		} finally {
			identiteSemaphore.release();
		}
	}
}
