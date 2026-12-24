package com.hr.presence.config;

import com.hr.presence.domain.PointageType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * {@code ddl-auto=update} ne régénère pas les CHECK existants : les types ajoutés à {@link PointageType}
 * (DEBUT_PAUSE, FIN_PAUSE — D-P39) violeraient l'ancienne contrainte.
 * Recrée la contrainte sur {@code presence_pointage.type} à partir de l'enum (idempotent) et aligne
 * {@code presence_demande_manuelle.type} uniquement si une contrainte CHECK existe déjà dessus.
 */
@Component
public class PointageTypeConstraintRunner implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(PointageTypeConstraintRunner.class);

	static final String TABLE_POINTAGE = "presence_pointage";
	static final String CONSTRAINT_POINTAGE = "presence_pointage_type_check";
	static final String TABLE_DEMANDE_MANUELLE = "presence_demande_manuelle";
	static final String CONSTRAINT_DEMANDE_MANUELLE = "presence_demande_manuelle_type_check";

	private final JdbcTemplate jdbcTemplate;

	public PointageTypeConstraintRunner(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Override
	public void run(ApplicationArguments args) {
		String valeurs = Arrays.stream(PointageType.values())
				.map(t -> "'" + t.name() + "'")
				.collect(Collectors.joining(", "));
		alignerContrainte(TABLE_POINTAGE, CONSTRAINT_POINTAGE, valeurs);
		alignerSiExistante(TABLE_DEMANDE_MANUELLE, CONSTRAINT_DEMANDE_MANUELLE, valeurs);
	}

	private void alignerContrainte(String table, String contrainte, String valeurs) {
		try {
			jdbcTemplate.execute("ALTER TABLE " + table + " DROP CONSTRAINT IF EXISTS " + contrainte);
			jdbcTemplate.execute("ALTER TABLE " + table + " ADD CONSTRAINT " + contrainte
					+ " CHECK (type IN (" + valeurs + "))");
			log.info("Contrainte {} alignée sur l'enum ({})", contrainte, valeurs);
		} catch (Exception e) {
			log.warn("Impossible d'aligner la contrainte {} : {}", contrainte, e.getMessage());
		}
	}

	private void alignerSiExistante(String table, String contrainte, String valeurs) {
		try {
			Integer count = jdbcTemplate.queryForObject(
					"SELECT COUNT(*) FROM information_schema.table_constraints "
							+ "WHERE LOWER(table_name) = ? AND LOWER(constraint_name) = ? AND constraint_type = 'CHECK'",
					Integer.class, table, contrainte);
			if (count != null && count > 0) {
				alignerContrainte(table, contrainte, valeurs);
			}
		} catch (Exception e) {
			log.warn("Vérification de la contrainte {} ignorée : {}", contrainte, e.getMessage());
		}
	}
}
