package com.hr.evaluation.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.hr.commun.societe.SocieteContexte;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Optional;
import java.util.UUID;

/**
 * Appel {@code GET /internal/referentiel/collaborateurs/{id}/fiche-evaluation} (jeton interne, non routé par la
 * gateway). Délais d'attente configurables ; préchargé hors transaction avant les verrous d'évaluation (D-P45).
 */
@Component
public class RestReferentielFicheClient implements ReferentielFicheClient {

	private static final String EN_TETE_SOCIETE = "X-Societe-Id";

	private final RestClient restClient;
	private final String jetonInterne;

	@Autowired
	public RestReferentielFicheClient(
			@Value("${evaluation.referentiel.base-url:http://localhost:8083}") String baseUrl,
			@Value("${app.internal-api.token:change-me-internal-token}") String jetonInterne,
			@Value("${evaluation.referentiel.timeout-connexion-ms}") int delaiConnexionMs,
			@Value("${evaluation.referentiel.timeout-lecture-ms}") int delaiLectureMs) {
		this.restClient = ReferentielRestClients.creer(baseUrl, delaiConnexionMs, delaiLectureMs);
		this.jetonInterne = jetonInterne;
	}

	/** Constructeur de test permettant d'injecter un {@link RestClient} personnalisé. */
	public RestReferentielFicheClient(RestClient restClient, String jetonInterne) {
		this.restClient = restClient;
		this.jetonInterne = jetonInterne;
	}

	@Override
	public Optional<FicheEvaluation> ficheEvaluation(UUID ficheId) {
		var req = restClient.get()
				.uri("/internal/referentiel/collaborateurs/{id}/fiche-evaluation", ficheId)
				.header("X-Internal-Token", jetonInterne);
		Optional<UUID> societeId = SocieteContexte.couranteOuVide();
		if (societeId.isPresent() && !SocieteContexte.AUCUNE.equals(societeId.get())) {
			req = req.header(EN_TETE_SOCIETE, societeId.get().toString());
		}
		Dto dto = req.exchange((requete, reponse) -> {
			int statut = reponse.getStatusCode().value();
			if (statut == 404) {
				return null;
			}
			if (reponse.getStatusCode().isError()) {
				throw new IllegalStateException("Référentiel : statut " + statut);
			}
			return reponse.bodyTo(Dto.class);
		});
		if (dto == null) {
			return Optional.empty();
		}
		return Optional.of(new FicheEvaluation(
				dto.identifiant,
				dto.compteUtilisateurId,
				dto.matricule,
				dto.nomComplet,
				dto.uniteIdentifiant,
				dto.uniteLibelle,
				dto.statut,
				dto.familleMetier,
				dto.niveauSeniorite,
				dto.direction,
				dto.departement,
				dto.service,
				dto.profilAcces,
				dto.typeNoeud,
				dto.ancienneteMois,
				dto.estManager));
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	private static class Dto {
		@JsonProperty("identifiant")
		UUID identifiant;
		@JsonProperty("compte_utilisateur_id")
		UUID compteUtilisateurId;
		@JsonProperty("matricule")
		String matricule;
		@JsonProperty("nom_complet")
		String nomComplet;
		@JsonProperty("unite_identifiant")
		UUID uniteIdentifiant;
		@JsonProperty("unite_libelle")
		String uniteLibelle;
		@JsonProperty("statut")
		String statut;
		@JsonProperty("famille_metier")
		String familleMetier;
		@JsonProperty("niveau_seniorite")
		String niveauSeniorite;
		@JsonProperty("direction")
		String direction;
		@JsonProperty("departement")
		String departement;
		@JsonProperty("service")
		String service;
		@JsonProperty("profil_acces")
		String profilAcces;
		@JsonProperty("type_noeud")
		String typeNoeud;
		@JsonProperty("anciennete_mois")
		Integer ancienneteMois;
		@JsonProperty("est_manager")
		Boolean estManager;
	}
}
