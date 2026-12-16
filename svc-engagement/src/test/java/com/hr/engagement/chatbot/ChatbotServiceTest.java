package com.hr.engagement.chatbot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hr.engagement.web.EngagementMetierException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatbotServiceTest {

	@Mock
	private ChatbotConversationRepository conversationRepo;
	@Mock
	private ChatbotMessageRepository messageRepo;
	@Mock
	private ChatbotFaqRepository faqRepo;
	@Mock
	private ChatbotMoteurPort moteur;

	private ChatbotService service;

	@BeforeEach
	void setUp() {
		service = new ChatbotService(conversationRepo, messageRepo, faqRepo, moteur, new ObjectMapper(), null);
	}

	@Test
	void antiIdorRefuseMessagesAutreUtilisateur403() {
		UUID convId = UUID.randomUUID();
		UUID proprietaire = UUID.randomUUID();
		UUID intrus = UUID.randomUUID();

		ChatbotConversation conv = new ChatbotConversation();
		conv.setId(convId);
		conv.setCompteId(proprietaire);
		when(conversationRepo.findById(convId)).thenReturn(Optional.of(conv));

		assertThatThrownBy(() -> service.listerMessages(convId, intrus, 0, 20))
				.isInstanceOf(EngagementMetierException.class)
				.satisfies(ex -> assertThat(((EngagementMetierException) ex).getHttpStatus()).isEqualTo(403));
	}

	@Test
	void antiIdorRefuseFeedbackAutreUtilisateur403() {
		UUID convId = UUID.randomUUID();
		UUID msgId = UUID.randomUUID();
		UUID proprietaire = UUID.randomUUID();
		UUID intrus = UUID.randomUUID();

		ChatbotMessage msg = new ChatbotMessage();
		msg.setId(msgId);
		msg.setConversationId(convId);
		msg.setRole(RoleMessageChatbot.ASSISTANT);

		ChatbotConversation conv = new ChatbotConversation();
		conv.setId(convId);
		conv.setCompteId(proprietaire);

		when(messageRepo.findById(msgId)).thenReturn(Optional.of(msg));
		when(conversationRepo.findById(convId)).thenReturn(Optional.of(conv));

		assertThatThrownBy(() -> service.enregistrerFeedback(msgId, intrus, FeedbackChatbot.UTILE))
				.isInstanceOf(EngagementMetierException.class)
				.satisfies(ex -> assertThat(((EngagementMetierException) ex).getHttpStatus()).isEqualTo(403));
	}
}
