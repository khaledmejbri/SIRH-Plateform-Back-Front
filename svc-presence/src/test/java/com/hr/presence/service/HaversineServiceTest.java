package com.hr.presence.service;

import com.hr.presence.config.PresenceProperties;
import com.hr.presence.domain.TypeLieu;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class HaversineServiceTest {

	private final HaversineService haversine = new HaversineService();
	private final PresenceProperties.Geofence geofence = new PresenceProperties.Geofence();

	@Test
	void distanceZeroSamePoint() {
		assertThat(haversine.distanceMetres(36.8065, 10.1815, 36.8065, 10.1815)).isEqualTo(0.0);
	}

	@Test
	void within50m_accepted() {
		// ~49.9 m north of reference (approx 0.000449 degrees lat)
		double latRef = 36.8065;
		double lonRef = 10.1815;
		double latNear = latRef + (49.9 / 111_320.0);
		double d = haversine.distanceMetres(latRef, lonRef, latNear, lonRef);
		assertThat(d).isLessThanOrEqualTo(50.0);
		assertThat(haversine.withinRadius(d, 50)).isTrue();
	}

	@Test
	void beyond50m_rejected() {
		double latRef = 36.8065;
		double lonRef = 10.1815;
		double latFar = latRef + (50.1 / 111_320.0);
		double d = haversine.distanceMetres(latRef, lonRef, latFar, lonRef);
		assertThat(d).isGreaterThan(50.0);
		assertThat(haversine.withinRadius(d, 50)).isFalse();
	}

	// ---- D-P42 : marge d'incertitude combinée bornée ----

	@Test
	void dP42_exterieur_rayon5m_margePlafonneeA60PctDuRayon() {
		double marge = haversine.calculerMargeIncertitude(4.0, null, 5, TypeLieu.EXTERIEUR, false, geofence);
		assertThat(marge).isCloseTo(3.0, within(1e-9));
	}

	@Test
	void dP42_exterieur_rayon25m_ancrage8m_plafondExterieur15m() {
		// hypot(18, 8) = 19.698 > min(25 * 0.6 = 15, 15) = 15 m
		double marge = haversine.calculerMargeIncertitude(18.0, 8.0, 25, TypeLieu.EXTERIEUR, false, geofence);
		assertThat(marge).isCloseTo(15.0, within(1e-9));
	}

	@Test
	void dP42_exterieur_rayon40m_sansAncrage_sousPlafond() {
		// hypot(12, 0) = 12 < min(40 * 0.6 = 24, 15) = 15 m
		double marge = haversine.calculerMargeIncertitude(12.0, null, 40, TypeLieu.EXTERIEUR, false, geofence);
		assertThat(marge).isCloseTo(12.0, within(1e-9));
	}

	@Test
	void dP42_exterieur_rayon40m_avecAncrage_plafond15m() {
		// hypot(18, 10) = 20.59 > min(24, 15) = 15 m
		double marge = haversine.calculerMargeIncertitude(18.0, 10.0, 40, TypeLieu.EXTERIEUR, false, geofence);
		assertThat(marge).isCloseTo(15.0, within(1e-9));
	}

	@Test
	void dP42_interieurPapier_avecEtSansAncrage_plafond35m() {
		// Avec ancrage 12 m et précision 18 m : hypot(18, 12) = 21.633 m (< 35 m)
		double margeAvec = haversine.calculerMargeIncertitude(18.0, 12.0, 25, TypeLieu.INTERIEUR, false, geofence);
		assertThat(margeAvec).isCloseTo(Math.hypot(18.0, 12.0), within(1e-9));

		// Sans ancrage : ancrage par défaut intérieur 10 m → hypot(18, 10)
		double margeDefaut = haversine.calculerMargeIncertitude(18.0, null, 25, TypeLieu.INTERIEUR, false, geofence);
		assertThat(margeDefaut).isCloseTo(Math.hypot(18.0, 10.0), within(1e-9));

		// Précision élevée 80 m : plafonnée à 35 m
		double margePlafond = haversine.calculerMargeIncertitude(80.0, null, 25, TypeLieu.INTERIEUR, false, geofence);
		assertThat(margePlafond).isCloseTo(35.0, within(1e-9));
	}

	@Test
	void dP42_interieurEcran_plafond50m() {
		double margeModeree = haversine.calculerMargeIncertitude(20.0, null, 25, TypeLieu.INTERIEUR, true, geofence);
		assertThat(margeModeree).isCloseTo(Math.hypot(20.0, 10.0), within(1e-9));

		double margePlafond = haversine.calculerMargeIncertitude(80.0, 15.0, 25, TypeLieu.INTERIEUR, true, geofence);
		assertThat(margePlafond).isCloseTo(50.0, within(1e-9));
	}

	@Test
	void dP42_valeursInvalidesOuNull_margeZero() {
		assertThat(haversine.calculerMargeIncertitude(Double.NaN, 10.0, 25, TypeLieu.INTERIEUR, false, geofence)).isEqualTo(0.0);
		assertThat(haversine.calculerMargeIncertitude(Double.POSITIVE_INFINITY, 10.0, 25, TypeLieu.INTERIEUR, false, geofence)).isEqualTo(0.0);
		assertThat(haversine.calculerMargeIncertitude(-5.0, 10.0, 25, TypeLieu.INTERIEUR, false, geofence)).isEqualTo(0.0);
		assertThat(haversine.calculerMargeIncertitude(10.0, 5.0, 25, TypeLieu.EXTERIEUR, false, null)).isEqualTo(0.0);

		// Ancrage NaN ou négatif en intérieur retombe sur l'ancrage par défaut (10 m)
		double margeAncrageInvalide = haversine.calculerMargeIncertitude(15.0, Double.NaN, 25, TypeLieu.INTERIEUR, false, geofence);
		assertThat(margeAncrageInvalide).isCloseTo(Math.hypot(15.0, 10.0), within(1e-9));
		double margeAncrageNegatif = haversine.calculerMargeIncertitude(15.0, -3.0, 25, TypeLieu.INTERIEUR, false, geofence);
		assertThat(margeAncrageNegatif).isCloseTo(Math.hypot(15.0, 10.0), within(1e-9));
	}

	@Test
	void dP42_distanceEffectiveEtWithinEffectiveRadius() {
		assertThat(haversine.distanceEffective(34.1, 21.6)).isCloseTo(12.5, within(1e-9));
		assertThat(haversine.distanceEffective(10.0, 25.0)).isEqualTo(0.0);
		assertThat(haversine.distanceEffective(20.0, -5.0)).isEqualTo(20.0);
		assertThat(haversine.distanceEffective(20.0, Double.NaN)).isEqualTo(20.0);
		assertThat(haversine.distanceEffective(Double.NaN, 5.0)).isEqualTo(Double.POSITIVE_INFINITY);

		assertThat(haversine.withinEffectiveRadius(34.1, 15.0, 25.0)).isTrue();
		assertThat(haversine.withinEffectiveRadius(41.0, 15.0, 25.0)).isFalse();
		assertThat(haversine.withinEffectiveRadius(Double.POSITIVE_INFINITY, 15.0, 25.0)).isFalse();
	}

	@Test
	void dP42_geofenceSetters_clampEtIgnoreNonFini() {
		PresenceProperties.Geofence g = new PresenceProperties.Geofence();
		g.setMargeIncertitudeExterieurMaxMetres(99.0);
		assertThat(g.getMargeIncertitudeExterieurMaxMetres()).isEqualTo(30.0);
		g.setMargeIncertitudeExterieurMaxMetres(Double.NaN);
		assertThat(g.getMargeIncertitudeExterieurMaxMetres()).isEqualTo(30.0);
		g.setMargeIncertitudeExterieurMaxMetres(-2.0);
		assertThat(g.getMargeIncertitudeExterieurMaxMetres()).isEqualTo(0.0);

		g.setMargeIncertitudeInterieurMaxMetres(100.0);
		assertThat(g.getMargeIncertitudeInterieurMaxMetres()).isEqualTo(60.0);
		g.setRatioMargeExterieurRayon(2.0);
		assertThat(g.getRatioMargeExterieurRayon()).isEqualTo(1.0);
		g.setSeuilAntiFraudeBorneInterieurMetres(5.0);
		assertThat(g.getSeuilAntiFraudeBorneInterieurMetres()).isEqualTo(20.0);
		g.setSeuilAntiFraudeBorneInterieurMetres(999.0);
		assertThat(g.getSeuilAntiFraudeBorneInterieurMetres()).isEqualTo(500.0);
		g.setMargeIncertitudeBorneInterieurMaxMetres(200.0);
		assertThat(g.getMargeIncertitudeBorneInterieurMaxMetres()).isEqualTo(100.0);
		g.setFacteurIncertitude(5.0);
		assertThat(g.getFacteurIncertitude()).isEqualTo(1.5);
		g.setPrecisionAncrageDefautInterieurMetres(50.0);
		assertThat(g.getPrecisionAncrageDefautInterieurMetres()).isEqualTo(25.0);
	}
}
