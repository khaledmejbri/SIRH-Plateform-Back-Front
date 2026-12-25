package com.hr.engagement.chatbot;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.hr.commun.societe.SocieteContexte;
import com.hr.engagement.config.EngagementProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Couche 2 du chatbot : appel lecture seule en Virtual Thread vers {@code svc-referentiel-rh}
 * (timeout 2 s, propagation {@link SocieteContexte}, dégradation gracieuse si indisponible).
 */
@Component
public class ChatbotReferentielClient {

	private static final Logger log = LoggerFactory.getLogger(ChatbotReferentielClient.class);
	private static final Duration CACHE_NOM_TTL = Duration.ofMinutes(10);
	private static final Pattern CODE_OU_UUID = Pattern.compile("^[A-Za-z0-9._-]+$");

	private final RestClient restClient;
	private final Semaphore semaphore;
	private final ExecutorService virtualExecutor;
	private final ConcurrentHashMap<String, NomEnCache> cacheNoms = new ConcurrentHashMap<>();

	public ChatbotReferentielClient(
			@Qualifier("referentielRestClient") RestClient restClient,
			@Qualifier("engagementVirtualExecutor") ExecutorService virtualExecutor,
			EngagementProperties properties) {
		this.restClient = restClient;
		this.virtualExecutor = virtualExecutor;
		this.semaphore = new Semaphore(Math.max(1, properties.getReferentiel().getMaxAppelsSimultanes()));
	}

	public Optional<SyntheseAssistantResponse> chargerSyntheseAsync(UUID societeId, UUID compteId) {
		if (!semaphore.tryAcquire()) {
			log.debug("Sémaphore référentiel saturé pour la synthèse assistant");
			return Optional.empty();
		}
		try {
			CompletableFuture<Optional<SyntheseAssistantResponse>> future = CompletableFuture.supplyAsync(
					() -> SocieteContexte.executer(societeId, () -> appelerReferentiel(compteId)),
					virtualExecutor);
			return future.get(2, TimeUnit.SECONDS);
		} catch (Exception ex) {
			log.debug("Synthèse assistant indisponible (dégradation gracieuse) : {}", ex.getMessage());
			return Optional.empty();
		} finally {
			semaphore.release();
		}
	}

	private Optional<SyntheseAssistantResponse> appelerReferentiel(UUID compteId) {
		try {
			SyntheseAssistantResponse rep = restClient.get()
					.uri("/internal/referentiel/v1/collaborateurs/par-compte/{compteId}/synthese-assistant", compteId)
					.retrieve()
					.body(SyntheseAssistantResponse.class);
			return Optional.ofNullable(rep);
		} catch (Exception ex) {
			log.debug("Appel synthèse assistant en erreur : {}", ex.getMessage());
			return Optional.empty();
		}
	}

	/**
	 * Vrai si la valeur est vide ou ressemble à un code/matricule/UUID plutôt qu'à un nom complet (ex. DRH01, COL-WEB).
	 */
	public static boolean estCodeOuVide(String nom) {
		if (nom == null || nom.isBlank()) {
			return true;
		}
		String trimmed = nom.trim();
		return !trimmed.contains(" ") && CODE_OU_UUID.matcher(trimmed).matches();
	}

	/**
	 * Résout le nom complet du collaborateur via {@code svc-referentiel-rh} (cache mémoire 10 min)
	 * afin de ne jamais afficher son code/matricule dans les notes, commentaires, lectures ou le chatbot.
	 */
	public String resoudreNomComplet(UUID societeId, UUID compteId, String nomJwt, String repli) {
		if (!estCodeOuVide(nomJwt)) {
			return nomJwt.trim();
		}
		if (societeId == null || compteId == null) {
			return repli;
		}
		String cle = societeId + ":" + compteId;
		Instant maintenant = Instant.now();
		NomEnCache enCache = cacheNoms.get(cle);
		if (enCache != null && enCache.expireLe().isAfter(maintenant)) {
			return enCache.nom();
		}
		Optional<SyntheseAssistantResponse> synthese = chargerSyntheseAsync(societeId, compteId);
		if (synthese.isPresent()) {
			String nom = synthese.get().nomComplet();
			if (nom != null && !nom.isBlank()) {
				String propre = nom.trim();
				cacheNoms.put(cle, new NomEnCache(propre, maintenant.plus(CACHE_NOM_TTL)));
				return propre;
			}
		}
		return repli;
	}

	private record NomEnCache(String nom, Instant expireLe) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record SyntheseAssistantResponse(
			UUID collaborateurId,
			String nomComplet,
			String matricule,
			String poste,
			String uniteNom,
			List<SoldeAssistantResponse> soldes,
			List<DemandeResume> demandesRecentes,
			long nbDemandesEnAttente
	) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record SoldeAssistantResponse(
			String typeConge,
			String libelle,
			BigDecimal soldeActuel,
			int annee
	) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record DemandeResume(
			UUID id,
			String numero,
			String type,
			String statut,
			LocalDate dateDebut,
			LocalDate dateFin
	) {
	}
}
