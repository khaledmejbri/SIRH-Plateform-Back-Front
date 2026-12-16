package com.hr.engagement.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Format d'erreur standard du dépôt.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(
		@JsonProperty("code") String code,
		@JsonProperty("message") String message,
		@JsonProperty("details") String details,
		@JsonProperty("timestamp") Instant timestamp,
		@JsonProperty("path") String path,
		@JsonProperty("http_status") int httpStatus
) {
	public static ErrorResponse of(String code, String message, String details, String path, int httpStatus) {
		return new ErrorResponse(code, message, details, Instant.now(), path, httpStatus);
	}
}
