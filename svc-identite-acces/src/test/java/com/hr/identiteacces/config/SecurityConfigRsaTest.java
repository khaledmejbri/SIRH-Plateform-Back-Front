package com.hr.identiteacces.config;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKMatcher;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityConfigRsaTest {

	@Test
	void chargerCleRsaDepuisPem_chargePairePersistante() throws Exception {
		KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
		gen.initialize(2048);
		KeyPair kp = gen.generateKeyPair();

		String pubPem = "-----BEGIN PUBLIC KEY-----\n"
				+ Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(kp.getPublic().getEncoded())
				+ "\n-----END PUBLIC KEY-----";
		String privPem = "-----BEGIN " + "PRIVATE KEY-----\n"
				+ Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(kp.getPrivate().getEncoded())
				+ "\n-----END " + "PRIVATE KEY-----";

		SecurityConfig config = new SecurityConfig();
		ReflectionTestUtils.setField(config, "rsaPublicKeyPem", pubPem);
		ReflectionTestUtils.setField(config, "rsaPrivateKeyPem", privPem);
		ReflectionTestUtils.setField(config, "rsaKeyId", "sirh-prod-1");

		JWKSource<SecurityContext> source = config.jwkSource(new MockEnvironment().withProperty("spring.profiles.active", "prod"));
		List<JWK> keys = source.get(new JWKSelector(new JWKMatcher.Builder().build()), null);
		assertThat(keys).hasSize(1);
		RSAKey loaded = (RSAKey) keys.get(0);
		assertThat(loaded.getKeyID()).isEqualTo("sirh-prod-1");
		assertThat(loaded.toRSAPublicKey().getModulus()).isEqualTo(((java.security.interfaces.RSAPublicKey) kp.getPublic()).getModulus());
	}

	@Test
	void profilProdSansCleRsa_echoueAuDemarrage() {
		SecurityConfig config = new SecurityConfig();
		ReflectionTestUtils.setField(config, "rsaPublicKeyPem", "");
		ReflectionTestUtils.setField(config, "rsaPrivateKeyPem", "");

		MockEnvironment prodEnv = new MockEnvironment();
		prodEnv.setActiveProfiles("prod");

		assertThatThrownBy(() -> config.jwkSource(prodEnv))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("prod");
	}
}
