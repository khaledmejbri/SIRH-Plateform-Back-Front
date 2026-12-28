package com.hr.presence.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Projection mobile (RH Connect) de la politique {@code POINTAGE} effective (D-P44).
 */
public record PolitiquePointageMobileDto(
		@JsonProperty("pauses_activees") boolean pausesActivees,
		@JsonProperty("mode_calcul_journee") String modeCalculJournee,
		@JsonProperty("sortie_requise") boolean sortieRequise,
		@JsonProperty("types_autorises") List<String> typesAutorises,
		@JsonProperty("pause_auto_deduite_minutes") int pauseAutoDeduiteMinutes
) {
}
