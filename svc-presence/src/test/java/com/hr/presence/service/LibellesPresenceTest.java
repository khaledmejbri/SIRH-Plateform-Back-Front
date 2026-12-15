package com.hr.presence.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LibellesPresenceTest {

	@Test
	void distanceLisible_enMetresSousUnKilometre() {
		assertThat(LibellesPresence.distanceLisible(0.0)).isEqualTo("0,0 m");
		assertThat(LibellesPresence.distanceLisible(10.0)).isEqualTo("10,0 m");
		assertThat(LibellesPresence.distanceLisible(49.94)).isEqualTo("49,9 m");
		assertThat(LibellesPresence.distanceLisible(999.4)).isEqualTo("999,4 m");
	}

	@Test
	void distanceLisible_enKilometresAPartirDe1000m() {
		assertThat(LibellesPresence.distanceLisible(1000.0)).isEqualTo("1,0 km");
		assertThat(LibellesPresence.distanceLisible(2500.0)).isEqualTo("2,5 km");
		assertThat(LibellesPresence.distanceLisible(12345.0)).isEqualTo("12,3 km");
	}

	@Test
	void distanceLisible_valeurNegativeOuNonFinie() {
		assertThat(LibellesPresence.distanceLisible(-1.0)).isEmpty();
		assertThat(LibellesPresence.distanceLisible(Double.NaN)).isEmpty();
		assertThat(LibellesPresence.distanceLisible(Double.POSITIVE_INFINITY)).isEmpty();
	}
}
