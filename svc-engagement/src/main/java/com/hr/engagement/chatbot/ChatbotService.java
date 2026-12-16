package com.hr.engagement.chatbot;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.engagement.chatbot.ChatbotDtos.*;
import com.hr.engagement.web.EngagementMetierException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class ChatbotService {

	private final ChatbotConversationRepository conversationRepo;
	private final ChatbotMessageRepository messageRepo;
	private final ChatbotFaqRepository faqRepo;
	private final ChatbotMoteurPort moteur;
	private final ObjectMapper objectMapper;
	private final TransactionTemplate txTemplate;

	public ChatbotService(
			ChatbotConversationRepository conversationRepo,
			ChatbotMessageRepository messageRepo,
			ChatbotFaqRepository faqRepo,
			ChatbotMoteurPort moteur,
			ObjectMapper objectMapper,
			ObjectProvider<PlatformTransactionManager> txManagerProvider) {
		this.conversationRepo = conversationRepo;
		this.messageRepo = messageRepo;
		this.faqRepo = faqRepo;
		this.moteur = moteur;
		this.objectMapper = objectMapper;
		PlatformTransactionManager txManager = txManagerProvider != null ? txManagerProvider.getIfAvailable() : null;
		this.txTemplate = txManager != null ? new TransactionTemplate(txManager) : null;
	}

	public List<SuggestionChatbot> suggestions(Set<String> roles, CanalChatbot canal) {
		return moteur.suggestionsPour(roles, canal != null ? canal : CanalChatbot.WEB);
	}

	@Transactional(readOnly = true)
	public PageResponse<ConversationResponse> listerConversations(UUID compteId, int page, int taille) {
		Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(50, Math.max(1, taille)));
		Page<ChatbotConversation> res = conversationRepo.findByCompteIdOrderByModifieeLeDesc(compteId, pageable);
		List<ConversationResponse> contenu = res.getContent().stream()
				.map(c -> new ConversationResponse(c.getId(), c.getTitre(), c.getCanal(), c.getCreeLe(), c.getModifieeLe()))
				.toList();
		return new PageResponse<>(contenu, res.getNumber(), res.getSize(), res.getTotalElements(), res.getTotalPages());
	}

	@Transactional(readOnly = true)
	public PageResponse<MessageResponse> listerMessages(UUID conversationId, UUID compteId, int page, int taille) {
		ChatbotConversation conv = conversationRepo.findById(conversationId)
				.orElseThrow(() -> EngagementMetierException.notFound("CONVERSATION_INTROUVABLE", "Conversation introuvable."));
		if (!conv.getCompteId().equals(compteId)) {
			throw EngagementMetierException.forbidden("ACCES_REFUSE", "Accès interdit à cette conversation.");
		}
		Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, taille)));
		Page<ChatbotMessage> res = messageRepo.findByConversationIdOrderByCreeLeAsc(conversationId, pageable);
		List<MessageResponse> contenu = res.getContent().stream().map(this::mapperMessage).toList();
		return new PageResponse<>(contenu, res.getNumber(), res.getSize(), res.getTotalElements(), res.getTotalPages());
	}

	/**
	 * Traite un échange complet en isolant l'appel moteur (HTTP aval éventuel) hors transaction JDBC.
	 */
	public EchangeChatbotResponse envoyerMessage(
			UUID societeId,
			UUID compteId,
			String nomComplet,
			Set<String> roles,
			EnvoyerMessageRequest req) {
		CanalChatbot canal = req.canal() != null ? req.canal() : CanalChatbot.WEB;
		String texte = req.message().trim();

		// 1. Créer/vérifier conversation + sauver message utilisateur (transaction courte)
		ConversationEtMsgUser debut = enTransaction(() ->
				enregistrerQuestionUtilisateur(compteId, req.conversationId(), canal, texte));

		// 2. Exécuter le moteur hybride HORS transaction JDBC (peut appeler svc-referentiel-rh)
		ChatbotMoteurPort.ReponseMoteur rep = moteur.genererReponse(
				new ChatbotMoteurPort.RequeteMoteur(societeId, compteId, nomComplet, roles, canal, texte));

		// 3. Sauvegarder la réponse assistant (transaction courte)
		MessageResponse msgAssistant = enTransaction(() ->
				enregistrerReponseAssistant(debut.conversationId(), rep));

		return new EchangeChatbotResponse(debut.conversationId(), debut.messageUtilisateur(), msgAssistant);
	}

	private <T> T enTransaction(Supplier<T> action) {
		if (txTemplate == null) {
			return action.get();
		}
		return txTemplate.execute(s -> action.get());
	}

	private ConversationEtMsgUser enregistrerQuestionUtilisateur(
			UUID compteId, UUID conversationId, CanalChatbot canal, String texte) {
		ChatbotConversation conv;
		if (conversationId != null) {
			conv = conversationRepo.findById(conversationId)
					.orElseThrow(() -> EngagementMetierException.notFound("CONVERSATION_INTROUVABLE", "Conversation introuvable."));
			if (!conv.getCompteId().equals(compteId)) {
				throw EngagementMetierException.forbidden("ACCES_REFUSE", "Accès interdit à cette conversation.");
			}
			conv.setModifieeLe(Instant.now());
			conversationRepo.save(conv);
		} else {
			conv = new ChatbotConversation();
			conv.setCompteId(compteId);
			conv.setCanal(canal);
			conv.setTitre(texte.length() > 60 ? texte.substring(0, 57) + "..." : texte);
			conv = conversationRepo.save(conv);
		}

		ChatbotMessage msgUser = new ChatbotMessage();
		msgUser.setConversationId(conv.getId());
		msgUser.setRole(RoleMessageChatbot.UTILISATEUR);
		msgUser.setContenu(texte);
		msgUser = messageRepo.save(msgUser);
		return new ConversationEtMsgUser(conv.getId(), mapperMessage(msgUser));
	}

	private MessageResponse enregistrerReponseAssistant(UUID conversationId, ChatbotMoteurPort.ReponseMoteur rep) {
		ChatbotMessage msgAssistant = new ChatbotMessage();
		msgAssistant.setConversationId(conversationId);
		msgAssistant.setRole(RoleMessageChatbot.ASSISTANT);
		msgAssistant.setContenu(rep.contenu());
		msgAssistant.setIntention(rep.intention());
		msgAssistant.setActionsJson(serialiserActions(rep.actions()));
		msgAssistant = messageRepo.save(msgAssistant);
		return mapperMessage(msgAssistant);
	}

	@Transactional
	public MessageResponse enregistrerFeedback(UUID messageId, UUID compteId, FeedbackChatbot feedback) {
		ChatbotMessage msg = messageRepo.findById(messageId)
				.orElseThrow(() -> EngagementMetierException.notFound("MESSAGE_INTROUVABLE", "Message introuvable."));
		ChatbotConversation conv = conversationRepo.findById(msg.getConversationId())
				.orElseThrow(() -> EngagementMetierException.notFound("CONVERSATION_INTROUVABLE", "Conversation introuvable."));
		if (!conv.getCompteId().equals(compteId)) {
			throw EngagementMetierException.forbidden("ACCES_REFUSE", "Accès interdit à ce message.");
		}
		if (msg.getRole() != RoleMessageChatbot.ASSISTANT) {
			throw EngagementMetierException.badRequest("FEEDBACK_INVALIDE",
					"Le feedback ne s'applique qu'aux réponses de l'assistant.");
		}
		msg.setFeedback(feedback);
		return mapperMessage(messageRepo.save(msg));
	}

	// --- Administration FAQ ---

	@Transactional(readOnly = true)
	public List<FaqResponse> listerFaqAdmin() {
		return faqRepo.findAllByOrderByCreeLeDesc().stream().map(this::mapperFaq).toList();
	}

	@Transactional
	public FaqResponse creerFaqAdmin(FaqRequest req) {
		ChatbotFaq faq = new ChatbotFaq();
		appliquerFaq(faq, req);
		return mapperFaq(faqRepo.save(faq));
	}

	@Transactional
	public FaqResponse modifierFaqAdmin(UUID id, FaqRequest req) {
		ChatbotFaq faq = faqRepo.findById(id)
				.orElseThrow(() -> EngagementMetierException.notFound("FAQ_INTROUVABLE", "Entrée FAQ introuvable."));
		appliquerFaq(faq, req);
		faq.setModifieeLe(Instant.now());
		return mapperFaq(faqRepo.save(faq));
	}

	@Transactional
	public void supprimerFaqAdmin(UUID id) {
		if (!faqRepo.existsById(id)) {
			throw EngagementMetierException.notFound("FAQ_INTROUVABLE", "Entrée FAQ introuvable.");
		}
		faqRepo.deleteById(id);
	}

	private void appliquerFaq(ChatbotFaq faq, FaqRequest req) {
		faq.setQuestion(req.question().trim());
		faq.setMotsCles(req.motsCles().trim());
		faq.setReponse(req.reponse().trim());
		faq.setCategorie(req.categorie() != null && !req.categorie().isBlank() ? req.categorie().trim() : "GENERALE");
		faq.setRolesAutorises(req.rolesAutorises() != null && !req.rolesAutorises().isBlank()
				? req.rolesAutorises().trim() : "ALL");
		faq.setLienWeb(req.lienWeb());
		faq.setLienMobile(req.lienMobile());
		if (req.actif() != null) {
			faq.setActif(req.actif());
		}
	}

	private MessageResponse mapperMessage(ChatbotMessage m) {
		return new MessageResponse(
				m.getId(),
				m.getConversationId(),
				m.getRole(),
				m.getContenu(),
				m.getIntention(),
				deserialiserActions(m.getActionsJson()),
				m.getFeedback(),
				m.getCreeLe());
	}

	private FaqResponse mapperFaq(ChatbotFaq f) {
		return new FaqResponse(
				f.getId(),
				f.getQuestion(),
				f.getMotsCles(),
				f.getReponse(),
				f.getCategorie(),
				f.getRolesAutorises(),
				f.getLienWeb(),
				f.getLienMobile(),
				f.isActif(),
				f.getCreeLe(),
				f.getModifieeLe());
	}

	private String serialiserActions(List<ActionChatbot> actions) {
		if (actions == null || actions.isEmpty()) {
			return "[]";
		}
		try {
			return objectMapper.writeValueAsString(actions);
		} catch (Exception e) {
			return "[]";
		}
	}

	private List<ActionChatbot> deserialiserActions(String json) {
		if (json == null || json.isBlank()) {
			return List.of();
		}
		try {
			return objectMapper.readValue(json, new TypeReference<>() {
			});
		} catch (Exception e) {
			return List.of();
		}
	}

	private record ConversationEtMsgUser(UUID conversationId, MessageResponse messageUtilisateur) {
	}
}
