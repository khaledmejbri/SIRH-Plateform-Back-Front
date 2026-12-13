package com.hr.identiteacces.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.identiteacces.kafka.NotificationMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.Executor;

/**
 * Envoie le lien d'activation de compte par courriel via le microservice de notification.
 */
@Service
public class CollaborateurWelcomeMailService {

	private static final Logger log = LoggerFactory.getLogger(CollaborateurWelcomeMailService.class);

	private final KafkaTemplate<String, String> kafkaTemplate;
	private final ObjectMapper objectMapper;
	private final Executor mailExecutor;

	@Value("${app.mail.collaborateur-welcome-enabled:false}")
	private boolean welcomeEnabled;

	public CollaborateurWelcomeMailService(
			KafkaTemplate<String, String> kafkaTemplate,
			ObjectMapper objectMapper,
			Executor mailExecutor) {
		this.kafkaTemplate = kafkaTemplate;
		this.objectMapper = objectMapper;
		this.mailExecutor = mailExecutor;
	}

	public void scheduleWelcomeEmail(String to, String prenom, String name, String username, String activationUrl) {
		if (!welcomeEnabled) {
			log.debug("Courriel bienvenue collaborateur désactivé (app.mail.collaborateur-welcome-enabled=false).");
			return;
		}
		if (to == null || to.isBlank()) {
			log.warn("Pas d'adresse courriel : impossible d'envoyer le message de bienvenue.");
			return;
		}
		
		String p = prenom != null ? prenom : "";
		String n = name != null ? name : "";
		mailExecutor.execute(() -> sendToKafka(to.trim(), p, n, username, activationUrl));
	}

	private void sendToKafka(String to, String prenom, String name, String username, String activationUrl) {
		try {
			String body = buildBody(prenom, name, username, activationUrl);
			NotificationMessage notification = new NotificationMessage("EMAIL", to, "Bienvenue — activation de votre compte RH", body);
			String payload = objectMapper.writeValueAsString(notification);

			kafkaTemplate.send("rh.notifications", payload);
			log.info("Message de bienvenue envoyé à Kafka pour notification à {}", to);
		} catch (Exception e) {
			log.error("Échec envoi Kafka pour message de bienvenue à {}", to, e);
		}
	}

	private static String buildBody(String prenom, String name, String username, String activationUrl) {
		return salutation(prenom, name)
				+ """
				Bienvenue sur la plateforme RH.

				Votre nom d'utilisateur : %s

				Veuillez activer votre compte et définir votre mot de passe via le lien suivant (valable 48 h) :
				%s

				Cordialement,
				L'équipe RH
				""".formatted(username, activationUrl);
	}

	private static String salutation(String prenom, String name) {
		if ((prenom == null || prenom.isBlank()) && (name == null || name.isBlank())) {
			return "Bonjour,\n\n";
		}
		StringBuilder b = new StringBuilder("Bonjour");
		if (prenom != null && !prenom.isBlank()) {
			b.append(' ').append(prenom.trim());
		}
		if (name != null && !name.isBlank()) {
			b.append(' ').append(name.trim());
		}
		b.append(",\n\n");
		return b.toString();
	}
}
