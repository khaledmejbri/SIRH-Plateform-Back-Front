package com.hr.presence.config;

import com.hr.presence.domain.ModeCalculRegime;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * Amorçage des 6 régimes de travail par défaut si {@code presence_regime_travail} est vide (SPEC § 3.1).
 */
@Component
@Order(20)
public class RegimeTravailAmorceRunner implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(RegimeTravailAmorceRunner.class);

	private final PresenceRegimeTravailRepository repository;

	public RegimeTravailAmorceRunner(PresenceRegimeTravailRepository repository) {
		this.repository = repository;
	}

	@Override
	public void run(ApplicationArguments args) {
		try {
			if (repository.count() > 0) {
				return;
			}
			List<PresenceRegimeTravail> initiaux = List.of(
					hebdo("REGIME_48H", "Régime 48 h / semaine", "Régime légal de base 6×8 h",
							"48.00", "8.00", "208.00", "LUN,MAR,MER,JEU,VEN,SAM", true),
					hebdo("REGIME_40H", "Régime 40 h / semaine", "Régime administratif 5×8 h",
							"40.00", "8.00", "173.33", "LUN,MAR,MER,JEU,VEN", false),
					hebdo("REGIME_50H", "Régime 50 h / semaine", "Régime 5×10 h",
							"50.00", "10.00", "208.00", "LUN,MAR,MER,JEU,VEN", false),
					hebdo("REGIME_55H", "Régime 55 h / semaine", "Équipes gardiennage renforcé 6 j",
							"55.00", "9.17", "208.00", "LUN,MAR,MER,JEU,VEN,SAM", false),
					hebdo("REGIME_60H", "Régime 60 h / semaine", "Équipes gardiennage 6×10 h",
							"60.00", "10.00", "208.00", "LUN,MAR,MER,JEU,VEN,SAM", false),
					forfait("CADRE_26J", "Forfait 26 jours (Cadres)", "Forfait mensuel 26 jours ouvrés (208 h, 0 HS)",
							26, "8.00", "208.00", "LUN,MAR,MER,JEU,VEN,SAM")
			);
			repository.saveAllAndFlush(initiaux);
			log.info("Amorçage de {} régimes de travail par défaut terminé", initiaux.size());
		} catch (RuntimeException ex) {
			log.warn("Amorçage des régimes de travail ignoré ou déjà effectué : {}", ex.getMessage());
		}
	}

	private static PresenceRegimeTravail hebdo(
			String code, String libelle, String description,
			String heuresHebdo, String heuresJourRef, String plafondMensuel,
			String joursOuvres, boolean defaut) {
		PresenceRegimeTravail r = new PresenceRegimeTravail();
		r.setCode(code);
		r.setLibelle(libelle);
		r.setDescription(description);
		r.setModeCalcul(ModeCalculRegime.HEBDOMADAIRE);
		r.setHeuresHebdomadaires(new BigDecimal(heuresHebdo));
		r.setForfaitJoursMensuel(null);
		r.setHeuresJourReference(new BigDecimal(heuresJourRef));
		r.setPlafondMensuelHeures(new BigDecimal(plafondMensuel));
		r.setSeuilJourTravailleHeures(new BigDecimal("6.00"));
		r.setJoursOuvres(joursOuvres);
		r.setGenereHeuresSup(true);
		r.setEstDefaut(defaut);
		r.setActif(true);
		r.setCreePar("Système (automatique)");
		r.setModifiePar("Système (automatique)");
		return r;
	}

	private static PresenceRegimeTravail forfait(
			String code, String libelle, String description,
			int forfaitJours, String heuresJourRef, String plafondMensuel,
			String joursOuvres) {
		PresenceRegimeTravail r = new PresenceRegimeTravail();
		r.setCode(code);
		r.setLibelle(libelle);
		r.setDescription(description);
		r.setModeCalcul(ModeCalculRegime.FORFAIT_JOURS);
		r.setHeuresHebdomadaires(null);
		r.setForfaitJoursMensuel(forfaitJours);
		r.setHeuresJourReference(new BigDecimal(heuresJourRef));
		r.setPlafondMensuelHeures(new BigDecimal(plafondMensuel));
		r.setSeuilJourTravailleHeures(new BigDecimal("6.00"));
		r.setJoursOuvres(joursOuvres);
		r.setGenereHeuresSup(false);
		r.setEstDefaut(false);
		r.setActif(true);
		r.setCreePar("Système (automatique)");
		r.setModifiePar("Système (automatique)");
		return r;
	}
}
