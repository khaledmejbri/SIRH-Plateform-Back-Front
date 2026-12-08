package com.hr.presence.entity;

import com.hr.presence.domain.ModeCalculRegime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Catalogue paramétrable des régimes de travail (D-P29).
 * Les contraintes CHECK complexes et index partiels sont posés par {@code RegimeTravailConstraintRunner}.
 */
@Entity
@Table(
		name = "presence_regime_travail",
		uniqueConstraints = @UniqueConstraint(name = "uk_presence_regime_code", columnNames = "code")
)
public class PresenceRegimeTravail {

	@Id
	@Column(nullable = false, updatable = false)
	private UUID id;

	@Column(nullable = false, length = 40, updatable = false)
	private String code;

	@Column(nullable = false, length = 120)
	private String libelle;

	@Column(length = 500)
	private String description;

	@Enumerated(EnumType.STRING)
	@Column(name = "mode_calcul", nullable = false, length = 20)
	private ModeCalculRegime modeCalcul;

	@Column(name = "heures_hebdomadaires", precision = 5, scale = 2)
	private BigDecimal heuresHebdomadaires;

	@Column(name = "forfait_jours_mensuel")
	private Integer forfaitJoursMensuel;

	@Column(name = "heures_jour_reference", nullable = false, precision = 4, scale = 2)
	private BigDecimal heuresJourReference;

	@Column(name = "plafond_mensuel_heures", nullable = false, precision = 6, scale = 2)
	private BigDecimal plafondMensuelHeures;

	@Column(name = "seuil_jour_travaille_heures", nullable = false, precision = 4, scale = 2)
	private BigDecimal seuilJourTravailleHeures = new BigDecimal("6.00");

	@Column(name = "jours_ouvres", nullable = false, length = 40)
	private String joursOuvres;

	@Column(name = "genere_heures_sup", nullable = false)
	private boolean genereHeuresSup = true;

	@Column(name = "est_defaut", nullable = false)
	private boolean estDefaut = false;

	@Column(nullable = false)
	private boolean actif = true;

	@Version
	@Column(nullable = false)
	private long version;

	@Column(name = "cree_le", nullable = false, updatable = false)
	private Instant creeLe;

	@Column(name = "cree_par", length = 160, updatable = false)
	private String creePar;

	@Column(name = "modifie_le", nullable = false)
	private Instant modifieLe;

	@Column(name = "modifie_par", length = 160)
	private String modifiePar;

	@PrePersist
	void onCreate() {
		if (id == null) {
			id = UUID.randomUUID();
		}
		Instant now = Instant.now();
		if (creeLe == null) {
			creeLe = now;
		}
		if (modifieLe == null) {
			modifieLe = now;
		}
		if (seuilJourTravailleHeures == null) {
			seuilJourTravailleHeures = new BigDecimal("6.00");
		}
	}

	@PreUpdate
	void onUpdate() {
		modifieLe = Instant.now();
	}

	/** Convertit la colonne {@code jours_ouvres} (ex. {@code LUN,MAR,MER,JEU,VEN,SAM}) en ensemble {@link DayOfWeek}. */
	public Set<DayOfWeek> joursOuvresSet() {
		Set<DayOfWeek> set = EnumSet.noneOf(DayOfWeek.class);
		if (joursOuvres == null || joursOuvres.isBlank()) {
			return set;
		}
		for (String token : joursOuvres.split(",")) {
			DayOfWeek dow = parseJour(token);
			if (dow != null) {
				set.add(dow);
			}
		}
		return set;
	}

	/** Liste ordonnée des codes de jours ouvrés (ex. {@code ["LUN", "MAR", ...]}). */
	public List<String> joursOuvresCodes() {
		List<String> out = new ArrayList<>();
		if (joursOuvres == null || joursOuvres.isBlank()) {
			return out;
		}
		for (String token : joursOuvres.split(",")) {
			String t = token.trim().toUpperCase(Locale.ROOT);
			if (!t.isEmpty()) {
				out.add(t);
			}
		}
		return out;
	}

	public static DayOfWeek parseJour(String code) {
		if (code == null) {
			return null;
		}
		return switch (code.trim().toUpperCase(Locale.ROOT)) {
			case "LUN", "MONDAY" -> DayOfWeek.MONDAY;
			case "MAR", "TUESDAY" -> DayOfWeek.TUESDAY;
			case "MER", "WEDNESDAY" -> DayOfWeek.WEDNESDAY;
			case "JEU", "THURSDAY" -> DayOfWeek.THURSDAY;
			case "VEN", "FRIDAY" -> DayOfWeek.FRIDAY;
			case "SAM", "SATURDAY" -> DayOfWeek.SATURDAY;
			case "DIM", "SUNDAY" -> DayOfWeek.SUNDAY;
			default -> null;
		};
	}

	public UUID getId() { return id; }
	public void setId(UUID id) { this.id = id; }

	public String getCode() { return code; }
	public void setCode(String code) { this.code = code; }

	public String getLibelle() { return libelle; }
	public void setLibelle(String libelle) { this.libelle = libelle; }

	public String getDescription() { return description; }
	public void setDescription(String description) { this.description = description; }

	public ModeCalculRegime getModeCalcul() { return modeCalcul; }
	public void setModeCalcul(ModeCalculRegime modeCalcul) { this.modeCalcul = modeCalcul; }

	public BigDecimal getHeuresHebdomadaires() { return heuresHebdomadaires; }
	public void setHeuresHebdomadaires(BigDecimal heuresHebdomadaires) { this.heuresHebdomadaires = heuresHebdomadaires; }

	public Integer getForfaitJoursMensuel() { return forfaitJoursMensuel; }
	public void setForfaitJoursMensuel(Integer forfaitJoursMensuel) { this.forfaitJoursMensuel = forfaitJoursMensuel; }

	public BigDecimal getHeuresJourReference() { return heuresJourReference; }
	public void setHeuresJourReference(BigDecimal heuresJourReference) { this.heuresJourReference = heuresJourReference; }

	public BigDecimal getPlafondMensuelHeures() { return plafondMensuelHeures; }
	public void setPlafondMensuelHeures(BigDecimal plafondMensuelHeures) { this.plafondMensuelHeures = plafondMensuelHeures; }

	public BigDecimal getSeuilJourTravailleHeures() { return seuilJourTravailleHeures; }
	public void setSeuilJourTravailleHeures(BigDecimal seuilJourTravailleHeures) { this.seuilJourTravailleHeures = seuilJourTravailleHeures; }

	public String getJoursOuvres() { return joursOuvres; }
	public void setJoursOuvres(String joursOuvres) { this.joursOuvres = joursOuvres; }

	public boolean isGenereHeuresSup() { return genereHeuresSup; }
	public void setGenereHeuresSup(boolean genereHeuresSup) { this.genereHeuresSup = genereHeuresSup; }

	public boolean isEstDefaut() { return estDefaut; }
	public void setEstDefaut(boolean estDefaut) { this.estDefaut = estDefaut; }

	public boolean isActif() { return actif; }
	public void setActif(boolean actif) { this.actif = actif; }

	public long getVersion() { return version; }
	public void setVersion(long version) { this.version = version; }

	public Instant getCreeLe() { return creeLe; }
	public void setCreeLe(Instant creeLe) { this.creeLe = creeLe; }

	public String getCreePar() { return creePar; }
	public void setCreePar(String creePar) { this.creePar = creePar; }

	public Instant getModifieLe() { return modifieLe; }
	public void setModifieLe(Instant modifieLe) { this.modifieLe = modifieLe; }

	public String getModifiePar() { return modifiePar; }
	public void setModifiePar(String modifiePar) { this.modifiePar = modifiePar; }
}
