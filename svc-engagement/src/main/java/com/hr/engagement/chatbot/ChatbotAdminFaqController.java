package com.hr.engagement.chatbot;

import com.hr.engagement.chatbot.ChatbotDtos.FaqRequest;
import com.hr.engagement.chatbot.ChatbotDtos.FaqResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/rh/v1/admin/chatbot/faq")
@PreAuthorize("hasAnyRole('RH','ADMIN')")
public class ChatbotAdminFaqController {

	private final ChatbotService chatbotService;

	public ChatbotAdminFaqController(ChatbotService chatbotService) {
		this.chatbotService = chatbotService;
	}

	@GetMapping
	public List<FaqResponse> lister() {
		return chatbotService.listerFaqAdmin();
	}

	@PostMapping
	public ResponseEntity<FaqResponse> creer(@Valid @RequestBody FaqRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(chatbotService.creerFaqAdmin(request));
	}

	@PutMapping("/{id}")
	public FaqResponse modifier(@PathVariable UUID id, @Valid @RequestBody FaqRequest request) {
		return chatbotService.modifierFaqAdmin(id, request);
	}

	@DeleteMapping("/{id}")
	public ResponseEntity<Void> supprimer(@PathVariable UUID id) {
		chatbotService.supprimerFaqAdmin(id);
		return ResponseEntity.noContent().build();
	}
}
