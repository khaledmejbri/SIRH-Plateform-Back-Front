package com.hr.engagement.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "engagement")
public class EngagementProperties {

	private ServiceClient referentiel = new ServiceClient();
	private ServiceClient identite = new ServiceClient();
	private Minio minio = new Minio();
	private Chatbot chatbot = new Chatbot();
	private Sse sse = new Sse();
	private Idempotence idempotence = new Idempotence();

	@Getter
	@Setter
	public static class ServiceClient {
		private String baseUrl = "http://localhost:8083";
		private int timeoutConnexionMs = 1000;
		private int timeoutLectureMs = 2000;
		private int maxAppelsSimultanes = 20;
	}

	@Getter
	@Setter
	public static class Minio {
		private boolean enabled = false;
		private String endpoint = "http://localhost:9000";
		private String accessKey = "";
		private String secretKey = "";
		private String bucket = "sirh-notes";
		private String region = "us-east-1";
		private String fallbackDir = System.getProperty("java.io.tmpdir") + "/sirh-notes";
	}

	@Getter
	@Setter
	public static class Chatbot {
		private boolean llmEnabled = false;
		private String llmBaseUrl = "https://api.groq.com/openai/v1";
		private String llmModel = "llama-3.1-8b-instant";
		private String llmApiKey = "";
		private int llmTimeoutMs = 4000;
		private int llmMaxTokens = 350;
		private int llmMaxAppelsSimultanes = 8;
	}

	@Getter
	@Setter
	public static class Sse {
		private int heartbeatSecondes = 25;
	}

	@Getter
	@Setter
	public static class Idempotence {
		private int ttlHeures = 24;
	}
}
