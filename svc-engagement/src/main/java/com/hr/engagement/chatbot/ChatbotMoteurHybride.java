package com.hr.engagement.chatbot;

import com.hr.engagement.chatbot.ChatbotDtos.ActionChatbot;
import com.hr.engagement.chatbot.ChatbotDtos.SuggestionChatbot;
import com.hr.engagement.chatbot.ChatbotReferentielClient.DemandeResume;
import com.hr.engagement.chatbot.ChatbotReferentielClient.SoldeAssistantResponse;
import com.hr.engagement.chatbot.ChatbotReferentielClient.SyntheseAssistantResponse;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Moteur hybride M11 :
 * <ol>
 *   <li>Couche 1 : détection d'intention déterministe (normalisation NFD + scoring) + base SIRH + FAQ société.</li>
 *   <li>Couche 2 : données live lecture seule en Virtual Thread (soldes & demandes récentes) avec dégradation gracieuse.</li>
 *   <li>Couche 3 : adaptateur LLM optionnel désactivé par défaut.</li>
 * </ol>
 */
@Component
public class ChatbotMoteurHybride implements ChatbotMoteurPort {

	private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");

	private final ChatbotFaqRepository faqRepository;
	private final ChatbotReferentielClient referentielClient;
	private final ChatbotLlmAdapter llmAdapter;

	public ChatbotMoteurHybride(
			ChatbotFaqRepository faqRepository,
			ChatbotReferentielClient referentielClient,
			ChatbotLlmAdapter llmAdapter) {
		this.faqRepository = faqRepository;
		this.referentielClient = referentielClient;
		this.llmAdapter = llmAdapter;
	}

	@Override
	public ReponseMoteur genererReponse(RequeteMoteur requete) {
		String texteNorm = normaliser(requete.message());
		CanalChatbot canal = requete.canal() != null ? requete.canal() : CanalChatbot.WEB;
		Set<String> roles = requete.roles() != null ? requete.roles() : Set.of("COLLABORATEUR");

		ReponseMoteur deterministe = chercherDansFaq(texteNorm, roles, canal)
				.orElseGet(() -> {
					IntentionScore meilleure = detecterMeilleureIntention(texteNorm);
					if (meilleure == null || meilleure.score() == 0) {
						return reponseRepli(roles, canal);
					}
					return construireReponseIntention(meilleure.intention(), requete, roles, canal);
				});

		if (llmAdapter.estActif()) {
			String roleGenerique = roleGenerique(roles);
			Optional<String> enrichi = llmAdapter.completerSiActive(
					requete.message(), roleGenerique, canal.name(), deterministe.contenu());
			if (enrichi.isPresent()) {
				return new ReponseMoteur(deterministe.intention(), enrichi.get(), deterministe.actions());
			}
		}
		return deterministe;
	}

	private static String roleGenerique(Set<String> roles) {
		for (String r : List.of("ADMIN", "RH", "DIRECTION", "CHEF_DEPARTEMENT", "RO", "RESPONSABLE")) {
			if (roles.contains(r)) {
				return r;
			}
		}
		return "COLLABORATEUR";
	}

	@Override
	public List<SuggestionChatbot> suggestionsPour(Set<String> roles, CanalChatbot canal) {
		List<SuggestionChatbot> out = new ArrayList<>();
		out.add(new SuggestionChatbot("Solde de congés", "Quel est mon solde de congés actuel ?", "CONGES"));
		out.add(new SuggestionChatbot("Demander un document", "Comment demander une attestation de travail ?", "DOCUMENTS"));
		out.add(new SuggestionChatbot("Pointage QR / GPS", "Comment effectuer mon pointage quotidien ?", "PRESENCE"));
		out.add(new SuggestionChatbot("Notes de service", "Où consulter les dernières notes de service ?", "NOTES"));
		out.add(new SuggestionChatbot("Évaluations", "Comment fonctionnent les campagnes d'évaluation ?", "EVALUATIONS"));
		out.add(new SuggestionChatbot("Formations", "Comment s'inscrire à une formation ?", "FORMATIONS"));
		if (!estDirectionUniquement(roles)) {
			out.add(new SuggestionChatbot("Signaler une plainte", "Comment déposer une plainte ou réclamation ?", "PLAINTES"));
		}
		return out;
	}

	private Optional<ReponseMoteur> chercherDansFaq(String texteNorm, Set<String> roles, CanalChatbot canal) {
		List<ChatbotFaq> faqs = faqRepository.findByActifTrueOrderByCreeLeAsc();
		ChatbotFaq meilleure = null;
		int meilleurScore = 0;

		for (ChatbotFaq faq : faqs) {
			if (!roleAutorise(faq.getRolesAutorises(), roles)) {
				continue;
			}
			int score = scoreMotsCles(texteNorm, faq.getMotsCles());
			if (score > meilleurScore) {
				meilleurScore = score;
				meilleure = faq;
			}
		}

		if (meilleure == null || meilleurScore < 2) {
			return Optional.empty();
		}

		List<ActionChatbot> actions = new ArrayList<>();
		String route = canal == CanalChatbot.MOBILE ? meilleure.getLienMobile() : meilleure.getLienWeb();
		if (route != null && !route.isBlank() && routeAutorisee(route, roles, canal)) {
			actions.add(new ActionChatbot("Ouvrir", route.trim(), "NAVIGATION"));
		}
		return Optional.of(new ReponseMoteur("FAQ_SOCIETE", meilleure.getReponse(), actions));
	}

	private IntentionScore detecterMeilleureIntention(String texteNorm) {
		List<RegleIntention> regles = List.of(
				new RegleIntention("CONGES_ET_ABSENCES", List.of(
						"conge", "conges", "solde", "absence", "absences", "vacance", "vacances",
						"maladie", "exceptionnel", "permission", "sortie", "mission", "demande", "demandes", "rtt")),
				new RegleIntention("DOCUMENTS_RH", List.of(
						"document", "documents", "attestation", "certificat", "travail", "salaire",
						"administratif", "papier", "justificatif")),
				new RegleIntention("POINTAGE_PRESENCE", List.of(
						"pointage", "pointer", "presence", "qr", "gps", "borne", "badge", "badger",
						"entree", "sortie", "retard", "horaire", "horaires")),
				new RegleIntention("HEURES_SUP", List.of(
						"heure sup", "heures sup", "supplementaire", "supplementaires", "recuperation", "recup")),
				new RegleIntention("EVALUATIONS", List.of(
						"evaluation", "evaluations", "entretien", "campagne", "objectif", "objectifs",
						"notation", "competence", "competences", "semestrielle", "annuelle")),
				new RegleIntention("FORMATIONS", List.of(
						"formation", "formations", "catalogue", "stage", "apprendre", "inscription")),
				new RegleIntention("PLAINTES", List.of(
						"plainte", "plaintes", "reclamation", "signalement", "harcelement", "litige", "conflit")),
				new RegleIntention("NOTES_SERVICE", List.of(
						"note", "notes", "actualite", "actualites", "annonce", "communique", "information", "reglement")),
				new RegleIntention("PROFIL_COMPTE", List.of(
						"profil", "mot de passe", "password", "compte", "telephone", "adresse", "connexion", "email"))
		);

		String best = null;
		int bestScore = 0;
		for (RegleIntention regle : regles) {
			int score = 0;
			for (String mot : regle.mots()) {
				if (texteNorm.contains(mot)) {
					score += mot.contains(" ") ? 2 : 1;
				}
			}
			if (score > bestScore) {
				bestScore = score;
				best = regle.intention();
			}
		}
		return best != null ? new IntentionScore(best, bestScore) : null;
	}

	private ReponseMoteur construireReponseIntention(
			String intention, RequeteMoteur requete, Set<String> roles, CanalChatbot canal) {
		return switch (intention) {
			case "CONGES_ET_ABSENCES" -> reponseConges(requete, roles, canal);
			case "DOCUMENTS_RH" -> new ReponseMoteur(
					intention,
					"Vous pouvez demander vos documents administratifs (attestation de travail, certificat, etc.) "
							+ "depuis l'espace Demandes. Votre responsable et le service RH suivent le traitement en temps réel.",
					filtrerActions(roles, canal,
							action("Mes documents", "/app/documents-administratifs", "/app/equipe/demandes", "/documents")));
			case "POINTAGE_PRESENCE" -> new ReponseMoteur(
					intention,
					"Le pointage quotidien s'effectue via l'application mobile RH Connect par scan QR dynamique et "
							+ "vérification GPS (ou sur la borne dédiée). En cas d'oubli, vous pouvez soumettre une "
							+ "demande de régularisation.",
					filtrerActions(roles, canal,
							action("Ouvrir le pointage", "/app/pointage", "/app/equipe/pointages", "/pointage")));
			case "HEURES_SUP" -> new ReponseMoteur(
					intention,
					"Les heures supplémentaires doivent être déclarées et validées selon votre circuit d'approbation "
							+ "(RO puis RH selon le paramétrage). Consultez le suivi dans votre espace Présence.",
					filtrerActions(roles, canal,
							action("Heures supplémentaires", "/app/heures-sup", "/app/equipe/pointages", "/heures-sup/moi")));
			case "EVALUATIONS" -> new ReponseMoteur(
					intention,
					"Les campagnes d'évaluation semestrielles et annuelles vous permettent de compléter votre "
							+ "auto-évaluation et de consulter la synthèse validée par votre responsable et les RH.",
					filtrerActions(roles, canal,
							action("Mes évaluations", "/app/evaluations", "/app/equipe/evaluations", "/evaluations")));
			case "FORMATIONS" -> new ReponseMoteur(
					intention,
					"Consultez le catalogue des formations disponibles et soumettez une demande d'inscription "
							+ "directement depuis le module Formations.",
					filtrerActions(roles, canal,
							action("Catalogue formations", "/app/formations", "/app/equipe", "/formations")));
			case "PLAINTES" -> reponsePlaintes(roles, canal);
			case "NOTES_SERVICE" -> new ReponseMoteur(
					intention,
					"Les notes de service et actualités internes de votre société sont publiées en direct dans "
							+ "l'espace Notes de service. Vous pouvez les liker, les commenter et accuser lecture si demandé.",
					filtrerActions(roles, canal,
							action("Voir les notes de service", "/app/notes-service", "/app/notes-service", "/feed")));
			case "PROFIL_COMPTE" -> new ReponseMoteur(
					intention,
					"Vous pouvez consulter vos informations personnelles et modifier votre mot de passe depuis "
							+ "votre espace Profil. Pour toute modification contractuelle, contactez le service RH.",
					filtrerActions(roles, canal,
							action("Mon dossier", "/app/accueil", "/app/taches", "/dossier")));
			default -> reponseRepli(roles, canal);
		};
	}

	private ReponseMoteur reponseConges(RequeteMoteur requete, Set<String> roles, CanalChatbot canal) {
		Optional<SyntheseAssistantResponse> syntheseOpt =
				referentielClient.chargerSyntheseAsync(requete.societeId(), requete.compteId());

		StringBuilder sb = new StringBuilder();
		if (syntheseOpt.isPresent()) {
			SyntheseAssistantResponse s = syntheseOpt.get();
			sb.append("Voici votre synthèse en temps réel :");
			if (s.soldes() != null && !s.soldes().isEmpty()) {
				for (SoldeAssistantResponse solde : s.soldes()) {
					String lib = solde.libelle() != null ? solde.libelle() : solde.typeConge();
					sb.append("\n• ").append(lib).append(" (").append(solde.annee()).append(") : ")
							.append(solde.soldeActuel()).append(" jour(s)");
				}
			}
			sb.append("\n• Demandes en attente : ").append(s.nbDemandesEnAttente());
			if (s.demandesRecentes() != null && !s.demandesRecentes().isEmpty()) {
				sb.append("\n\nDernières demandes :");
				for (DemandeResume d : s.demandesRecentes()) {
					sb.append("\n- ").append(d.type()).append(" (").append(d.statut()).append(")");
					if (d.dateDebut() != null) {
						sb.append(" du ").append(d.dateDebut());
					}
				}
			}
		} else {
			sb.append("Pour consulter votre solde de congés à jour ou déposer une nouvelle demande d'absence "
					+ "(congé annuel, sortie, mission, maladie), rendez-vous dans la rubrique Congés & Demandes.");
		}

		return new ReponseMoteur(
				"CONGES_ET_ABSENCES",
				sb.toString(),
				filtrerActions(roles, canal,
						action("Mes congés & demandes", "/app/conges/soldes", "/app/equipe/demandes", "/conges/solde")));
	}

	private ReponseMoteur reponsePlaintes(Set<String> roles, CanalChatbot canal) {
		if (estDirectionUniquement(roles)) {
			return new ReponseMoteur(
					"PLAINTES",
					"Le module de traitement des plaintes est réservé aux collaborateurs (dépôt) et au service RH/Admin "
							+ "(instruction confidentielle).",
					List.of());
		}
		return new ReponseMoteur(
				"PLAINTES",
				"Vous pouvez déposer une plainte ou réclamation confidentielle auprès du service RH depuis "
						+ "votre espace dédié.",
				filtrerActions(roles, canal,
						action("Espace plaintes", "/app/plaintes", null, "/plaintes")));
	}

	private ReponseMoteur reponseRepli(Set<String> roles, CanalChatbot canal) {
		return new ReponseMoteur(
				"INCONNUE",
				"Je peux vous aider sur vos congés et soldes, demandes de documents, pointage QR/GPS, "
						+ "heures supplémentaires, évaluations, formations, notes de service et profil. "
						+ "Choisissez une suggestion ou reformulez votre question.",
				filtrerActions(roles, canal,
						action("Notes de service", "/app/notes-service", "/app/notes-service", "/feed")));
	}

	private List<ActionChatbot> filtrerActions(Set<String> roles, CanalChatbot canal, ActionCandidat... candidats) {
		List<ActionChatbot> out = new ArrayList<>();
		boolean estBackoffice = roles.contains("RH") || roles.contains("ADMIN") || roles.contains("DIRECTION");
		boolean estRo = roles.contains("RO") || roles.contains("RESPONSABLE");

		for (ActionCandidat c : candidats) {
			String route;
			if (canal == CanalChatbot.MOBILE) {
				route = c.routeMobile();
			} else if (estBackoffice) {
				route = c.routeWebBackoffice();
			} else if (estRo) {
				route = c.routeWebRo();
			} else {
				route = null;
			}
			if (route != null && !route.isBlank() && routeAutorisee(route, roles, canal)) {
				out.add(new ActionChatbot(c.libelle(), route, "NAVIGATION"));
			}
		}
		return out;
	}

	private boolean routeAutorisee(String route, Set<String> roles, CanalChatbot canal) {
		String r = route.toLowerCase(Locale.ROOT);
		if (estDirectionUniquement(roles) && r.contains("plainte")) {
			return false;
		}
		boolean estBackoffice = roles.contains("RH") || roles.contains("ADMIN") || roles.contains("DIRECTION");
		boolean estRo = roles.contains("RO") || roles.contains("RESPONSABLE");
		if (canal == CanalChatbot.WEB && !estBackoffice && !estRo) {
			return false;
		}
		return true;
	}

	private static boolean estDirectionUniquement(Set<String> roles) {
		return roles.contains("DIRECTION") && !roles.contains("RH") && !roles.contains("ADMIN");
	}

	private static boolean roleAutorise(String rolesAutorises, Set<String> roles) {
		if (rolesAutorises == null || rolesAutorises.isBlank() || "ALL".equalsIgnoreCase(rolesAutorises.trim())) {
			return true;
		}
		for (String part : rolesAutorises.split(",")) {
			if (roles.contains(part.trim().toUpperCase(Locale.ROOT))) {
				return true;
			}
		}
		return false;
	}

	private static int scoreMotsCles(String texteNorm, String motsCles) {
		if (motsCles == null || motsCles.isBlank()) {
			return 0;
		}
		int score = 0;
		for (String mot : motsCles.split("[,;\\s]+")) {
			String m = normaliser(mot);
			if (m.length() >= 3 && texteNorm.contains(m)) {
				score++;
			}
		}
		return score;
	}

	public static String normaliser(String input) {
		if (input == null) {
			return "";
		}
		String nfd = Normalizer.normalize(input, Normalizer.Form.NFD);
		return ACCENTS.matcher(nfd).replaceAll("").toLowerCase(Locale.ROOT).trim();
	}

	private static ActionCandidat action(
			String libelle, String routeWebBackoffice, String routeWebRo, String routeMobile) {
		return new ActionCandidat(libelle, routeWebBackoffice, routeWebRo, routeMobile);
	}

	private record ActionCandidat(
			String libelle, String routeWebBackoffice, String routeWebRo, String routeMobile) {
	}

	private record RegleIntention(String intention, List<String> mots) {
	}

	private record IntentionScore(String intention, int score) {
	}
}
