package com.hr.identiteacces.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Utilitaires de génération de jetons opaques (256 bits) et de hachage SHA-256 (64 caractères hex).
 */
public final class TokenSecuriteUtil {

	private static final int TAILLE_JETON_OCTETS = 32;
	private static final SecureRandom SECURE_RANDOM = new SecureRandom();
	private static final HexFormat HEX_FORMAT = HexFormat.of();

	private TokenSecuriteUtil() {
	}

	public static String genererJetonOpaque() {
		byte[] bytes = new byte[TAILLE_JETON_OCTETS];
		SECURE_RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	public static String sha256Hex(String jetonBrut) {
		if (jetonBrut == null) {
			throw new IllegalArgumentException("Le jeton ne peut pas être null.");
		}
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hash = digest.digest(jetonBrut.getBytes(StandardCharsets.UTF_8));
			return HEX_FORMAT.formatHex(hash);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("Algorithme SHA-256 indisponible", e);
		}
	}
}
