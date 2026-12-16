package com.hr.engagement.web;

/**
 * Exception métier de {@code svc-engagement} (codes HTTP 400 / 403 / 404 / 409 / 422 / 503).
 */
public class EngagementMetierException extends RuntimeException {

	private final String code;
	private final int httpStatus;

	public EngagementMetierException(String code, String message, int httpStatus) {
		super(message);
		this.code = code;
		this.httpStatus = httpStatus;
	}

	public String getCode() {
		return code;
	}

	public int getHttpStatus() {
		return httpStatus;
	}

	public static EngagementMetierException badRequest(String code, String message) {
		return new EngagementMetierException(code, message, 400);
	}

	public static EngagementMetierException forbidden(String code, String message) {
		return new EngagementMetierException(code, message, 403);
	}

	public static EngagementMetierException notFound(String code, String message) {
		return new EngagementMetierException(code, message, 404);
	}

	public static EngagementMetierException conflict(String code, String message) {
		return new EngagementMetierException(code, message, 409);
	}

	public static EngagementMetierException unprocessable(String code, String message) {
		return new EngagementMetierException(code, message, 422);
	}

	public static EngagementMetierException indisponible(String code, String message) {
		return new EngagementMetierException(code, message, 503);
	}
}
