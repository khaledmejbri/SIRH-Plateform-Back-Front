package com.hr.referentiel.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hr.commun.societe.SocieteContexte;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Cache Caffeine local (TTL 30 s, max 5 000 entrées) des décisions de règles métier
 * {@code REGLES_DOCUMENTS} et {@code REGLES_CONGES} dans {@code svc-referentiel-rh} (D-P44).
 * Invalidé en temps réel via Kafka {@code rh.workflow.regles.modifiees}.
 */
@Component
public class ReglesMetierCacheReferentiel {

	private static final Duration TTL = Duration.ofSeconds(30);
	private static final long MAX_ENTREES = 5_000L;
	static final String CLE_DEFAUT = "_DEFAUT_";

	public record CleResultat(String societeKey, String objetType, String empreinteVariables) {
	}

	public record CleMode(String societeKey, String objetType) {
	}

	private final Cache<CleResultat, Optional<Map<String, Object>>> cacheResultats;
	private final Cache<CleMode, Boolean> cacheModeInactif;

	public ReglesMetierCacheReferentiel() {
		this.cacheResultats = Caffeine.newBuilder()
				.expireAfterWrite(TTL)
				.maximumSize(MAX_ENTREES)
				.build();
		this.cacheModeInactif = Caffeine.newBuilder()
				.expireAfterWrite(TTL)
				.maximumSize(MAX_ENTREES)
				.build();
	}

	public Optional<Optional<Map<String, Object>>> lireResultat(
			String societeId, String objetType, String empreinteVariables) {
		CleResultat cle = new CleResultat(normaliserSociete(societeId), normaliserType(objetType), empreinteVariables);
		Optional<Map<String, Object>> val = cacheResultats.getIfPresent(cle);
		return Optional.ofNullable(val);
	}

	public void stockerResultat(
			String societeId, String objetType, String empreinteVariables, Map<String, Object> actions) {
		CleResultat cle = new CleResultat(normaliserSociete(societeId), normaliserType(objetType), empreinteVariables);
		cacheResultats.put(cle, Optional.ofNullable(actions));
	}

	public boolean estModeInactifConnu(String societeId, String objetType) {
		Boolean inactif = cacheModeInactif.getIfPresent(
				new CleMode(normaliserSociete(societeId), normaliserType(objetType)));
		return Boolean.TRUE.equals(inactif);
	}

	public void marquerModeInactif(String societeId, String objetType, boolean inactif) {
		CleMode cle = new CleMode(normaliserSociete(societeId), normaliserType(objetType));
		if (inactif) {
			cacheModeInactif.put(cle, Boolean.TRUE);
		} else {
			cacheModeInactif.invalidate(cle);
		}
	}

	/**
	 * Purge les entrées correspondant à {@code (societeId, objetType)}.
	 * Une invalidation ciblée sur une société purge aussi les éventuelles entrées {@code _DEFAUT_}.
	 * Si {@code societeId} est nul ou vide (ou {@code AUCUNE}), purge tout l'{@code objetType}.
	 * Si {@code objetType} est nul ou vide, purge tout le cache (ou la société ciblée + {@code _DEFAUT_}).
	 */
	public void invalider(String societeId, String objetType) {
		String typeNorm = (objetType == null || objetType.isBlank()) ? null : normaliserType(objetType);
		String socRaw = (societeId == null || societeId.isBlank()) ? null : normaliserSociete(societeId);
		String socNorm = CLE_DEFAUT.equals(socRaw) ? null : socRaw;

		if (socNorm == null && typeNorm == null) {
			cacheResultats.invalidateAll();
			cacheModeInactif.invalidateAll();
			return;
		}
		cacheResultats.asMap().keySet().removeIf(k ->
				(typeNorm == null || typeNorm.equals(k.objetType()))
						&& (socNorm == null || socNorm.equals(k.societeKey()) || CLE_DEFAUT.equals(k.societeKey())));
		cacheModeInactif.asMap().keySet().removeIf(k ->
				(typeNorm == null || typeNorm.equals(k.objetType()))
						&& (socNorm == null || socNorm.equals(k.societeKey()) || CLE_DEFAUT.equals(k.societeKey())));
	}

	/** Empreinte déterministe d'une map de variables (triée par clé). */
	public static String empreinte(Map<String, Object> variables) {
		if (variables == null || variables.isEmpty()) {
			return "";
		}
		TreeMap<String, String> triee = new TreeMap<>();
		for (Map.Entry<String, Object> e : variables.entrySet()) {
			if (e.getKey() != null) {
				triee.put(e.getKey(), e.getValue() == null ? "<null>" : String.valueOf(e.getValue()));
			}
		}
		StringBuilder sb = new StringBuilder(triee.size() * 24);
		for (Map.Entry<String, String> e : triee.entrySet()) {
			if (!sb.isEmpty()) {
				sb.append('|');
			}
			sb.append(e.getKey()).append('=').append(e.getValue());
		}
		return sb.toString();
	}

	static String normaliserSociete(String societeId) {
		if (societeId == null || societeId.isBlank()) {
			return CLE_DEFAUT;
		}
		String trimmed = societeId.trim();
		if ("AUCUNE".equalsIgnoreCase(trimmed)
				|| SocieteContexte.AUCUNE.toString().equalsIgnoreCase(trimmed)) {
			return CLE_DEFAUT;
		}
		return trimmed;
	}

	private static String normaliserType(String objetType) {
		return objetType == null ? "" : objetType.trim().toUpperCase(Locale.ROOT);
	}
}
