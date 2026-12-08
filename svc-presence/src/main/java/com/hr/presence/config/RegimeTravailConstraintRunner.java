package com.hr.presence.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Pose idempotemment les contraintes CHECK et index partiels des régimes de travail (SPEC § 4.2),
 * car {@code ddl-auto=update} ne gère ni les index partiels PostgreSQL ni les CHECK multi-colonnes.
 */
@Component
@Order(10)
public class RegimeTravailConstraintRunner implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(RegimeTravailConstraintRunner.class);

	private final JdbcTemplate jdbcTemplate;

	public RegimeTravailConstraintRunner(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Override
	public void run(ApplicationArguments args) {
		executer("ALTER TABLE presence_regime_travail DROP CONSTRAINT IF EXISTS presence_regime_mode_calcul_check");
		executer("ALTER TABLE presence_regime_travail ADD CONSTRAINT presence_regime_mode_calcul_check "
				+ "CHECK (mode_calcul IN ('HEBDOMADAIRE', 'FORFAIT_JOURS'))");

		executer("ALTER TABLE presence_regime_travail DROP CONSTRAINT IF EXISTS presence_regime_coherence_mode_check");
		executer("ALTER TABLE presence_regime_travail ADD CONSTRAINT presence_regime_coherence_mode_check "
				+ "CHECK ((mode_calcul = 'HEBDOMADAIRE' AND heures_hebdomadaires IS NOT NULL AND heures_hebdomadaires > 0 AND forfait_jours_mensuel IS NULL) "
				+ "OR (mode_calcul = 'FORFAIT_JOURS' AND forfait_jours_mensuel IS NOT NULL AND forfait_jours_mensuel BETWEEN 1 AND 31 AND heures_hebdomadaires IS NULL AND genere_heures_sup = FALSE))");

		executer("CREATE UNIQUE INDEX IF NOT EXISTS uk_presence_regime_defaut_unique "
				+ "ON presence_regime_travail (est_defaut) WHERE est_defaut = TRUE");
		executer("CREATE UNIQUE INDEX IF NOT EXISTS uk_presence_regime_libelle_actif "
				+ "ON presence_regime_travail (LOWER(libelle)) WHERE actif = TRUE");

		executer("ALTER TABLE presence_collaborateur_regime DROP CONSTRAINT IF EXISTS presence_collab_regime_dates_check");
		executer("ALTER TABLE presence_collaborateur_regime ADD CONSTRAINT presence_collab_regime_dates_check "
				+ "CHECK (date_fin IS NULL OR date_fin >= date_debut)");

		executer("CREATE INDEX IF NOT EXISTS idx_presence_collab_regime_periode "
				+ "ON presence_collaborateur_regime (collaborateur_id, date_debut, date_fin)");
		executer("CREATE INDEX IF NOT EXISTS idx_presence_collab_regime_regime "
				+ "ON presence_collaborateur_regime (regime_id)");

		executer("CREATE INDEX IF NOT EXISTS idx_presence_regime_audit_cible "
				+ "ON presence_regime_audit (type_cible, cible_id, horodatage DESC)");
		executer("CREATE INDEX IF NOT EXISTS idx_presence_regime_audit_collab "
				+ "ON presence_regime_audit (collaborateur_id, horodatage DESC)");
	}

	private void executer(String sql) {
		try {
			jdbcTemplate.execute(sql);
		} catch (Exception ex) {
			log.warn("Contrainte/index régime non appliqué ({}) : {}", sql, ex.getMessage());
		}
	}
}
