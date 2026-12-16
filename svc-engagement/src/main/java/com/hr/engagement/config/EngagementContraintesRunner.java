package com.hr.engagement.config;

import com.hr.engagement.chatbot.CanalChatbot;
import com.hr.engagement.chatbot.FeedbackChatbot;
import com.hr.engagement.chatbot.RoleMessageChatbot;
import com.hr.engagement.idempotence.StatutIdempotence;
import com.hr.engagement.notes.CategorieNote;
import com.hr.engagement.notes.StatutNote;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Recrée proprement les contraintes CHECK des enums et index de {@code engagement_db}
 * (compatibilité {@code ddl-auto=update} sur PostgreSQL).
 */
@Component
@Order(100)
public class EngagementContraintesRunner implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(EngagementContraintesRunner.class);

	private final JdbcTemplate jdbcTemplate;

	public EngagementContraintesRunner(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Override
	public void run(ApplicationArguments args) {
		if (!estPostgres()) {
			return;
		}
		recreerCheck("eng_idempotency_record", "eng_idempotency_record_statut_check", "statut", StatutIdempotence.values());
		recreerCheck("eng_note_service", "eng_note_service_categorie_check", "categorie", CategorieNote.values());
		recreerCheck("eng_note_service", "eng_note_service_statut_check", "statut", StatutNote.values());
		recreerCheck("eng_chatbot_conversation", "eng_chatbot_conversation_canal_check", "canal", CanalChatbot.values());
		recreerCheck("eng_chatbot_message", "eng_chatbot_message_role_check", "role", RoleMessageChatbot.values());
		recreerCheck("eng_chatbot_message", "eng_chatbot_message_feedback_check", "feedback", FeedbackChatbot.values());

		executerDdl("CREATE INDEX IF NOT EXISTS idx_eng_note_societe_statut_epinglee "
				+ "ON eng_note_service (societe_id, statut, epinglee DESC, publiee_le DESC)");
		executerDdl("CREATE INDEX IF NOT EXISTS idx_eng_commentaire_note_cree "
				+ "ON eng_note_commentaire (societe_id, note_id, cree_le ASC)");
		executerDdl("CREATE INDEX IF NOT EXISTS idx_eng_chatbot_conv_compte "
				+ "ON eng_chatbot_conversation (societe_id, compte_id, modifiee_le DESC)");
		executerDdl("CREATE INDEX IF NOT EXISTS idx_eng_chatbot_msg_conv "
				+ "ON eng_chatbot_message (societe_id, conversation_id, cree_le ASC)");

		log.info("Contraintes CHECK et index de engagement_db vérifiés avec succès.");
	}

	private boolean estPostgres() {
		try {
			String produit = jdbcTemplate.execute((Connection c) -> c.getMetaData().getDatabaseProductName());
			return produit != null && produit.toLowerCase(Locale.ROOT).contains("postgres");
		} catch (RuntimeException e) {
			return false;
		}
	}

	private void recreerCheck(String table, String contrainte, String colonne, Enum<?>[] valeursEnum) {
		String valeurs = Arrays.stream(valeursEnum)
				.map(e -> "'" + e.name() + "'")
				.collect(Collectors.joining(", "));
		executerDdl("ALTER TABLE " + table + " DROP CONSTRAINT IF EXISTS " + contrainte);
		executerDdl("ALTER TABLE " + table + " ADD CONSTRAINT " + contrainte
				+ " CHECK (" + colonne + " IN (" + valeurs + "))");
	}

	private void executerDdl(String sql) {
		try {
			jdbcTemplate.execute(sql);
		} catch (RuntimeException ex) {
			log.warn("DDL ignoré ({}) : {}", sql, ex.getMessage());
		}
	}
}
