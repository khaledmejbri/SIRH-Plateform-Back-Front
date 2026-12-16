package com.hr.engagement.tempsreel;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Hub SSE multi-tenant pour les événements temps réel des notes de service (M03).
 * Utilise {@link ReentrantLock} (jamais {@code synchronized}) pour éviter le pinning des Virtual Threads.
 */
@Service
public class SseHubService {

	private static final Logger log = LoggerFactory.getLogger(SseHubService.class);
	private static final long TIMEOUT_SSE_MS = 3_600_000L;

	private final Map<UUID, List<SseEmitter>> emetteursParSociete = new ConcurrentHashMap<>();
	private final ReentrantLock verrou = new ReentrantLock();
	private final ObjectMapper objectMapper;

	public SseHubService(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public SseEmitter abonner(UUID societeId) {
		SseEmitter emitter = new SseEmitter(TIMEOUT_SSE_MS);
		verrou.lock();
		try {
			emetteursParSociete.computeIfAbsent(societeId, k -> new ArrayList<>()).add(emitter);
		} finally {
			verrou.unlock();
		}

		Runnable nettoyage = () -> retirer(societeId, emitter);
		emitter.onCompletion(nettoyage);
		emitter.onTimeout(nettoyage);
		emitter.onError(e -> nettoyage.run());

		try {
			emitter.send(SseEmitter.event().name("connected").data("ok"));
		} catch (IOException ex) {
			retirer(societeId, emitter);
		}
		return emitter;
	}

	public void diffuser(UUID societeId, String evenement, String payloadJson) {
		if (societeId == null) {
			return;
		}
		List<SseEmitter> copie = listerCopie(societeId);
		if (copie.isEmpty()) {
			return;
		}
		List<SseEmitter> morts = new ArrayList<>();
		for (SseEmitter emitter : copie) {
			try {
				emitter.send(SseEmitter.event().name(evenement).data(payloadJson));
			} catch (Exception ex) {
				morts.add(emitter);
			}
		}
		retirerTous(societeId, morts);
	}

	public void diffuserObjet(UUID societeId, String evenement, Object payload) {
		try {
			diffuser(societeId, evenement, objectMapper.writeValueAsString(payload));
		} catch (Exception ex) {
			log.warn("Impossible de sérialiser l'événement SSE {} : {}", evenement, ex.getMessage());
		}
	}

	@Scheduled(fixedDelayString = "${engagement.sse.heartbeat-secondes:25}000")
	public void envoyerHeartbeat() {
		List<Map.Entry<UUID, List<SseEmitter>>> snapshot;
		verrou.lock();
		try {
			snapshot = new ArrayList<>();
			for (Map.Entry<UUID, List<SseEmitter>> entry : emetteursParSociete.entrySet()) {
				snapshot.add(Map.entry(entry.getKey(), new ArrayList<>(entry.getValue())));
			}
		} finally {
			verrou.unlock();
		}

		for (Map.Entry<UUID, List<SseEmitter>> entry : snapshot) {
			List<SseEmitter> morts = new ArrayList<>();
			for (SseEmitter emitter : entry.getValue()) {
				try {
					emitter.send(SseEmitter.event().comment("ping"));
				} catch (Exception ex) {
					morts.add(emitter);
				}
			}
			retirerTous(entry.getKey(), morts);
		}
	}

	private List<SseEmitter> listerCopie(UUID societeId) {
		verrou.lock();
		try {
			List<SseEmitter> liste = emetteursParSociete.get(societeId);
			return liste == null ? List.of() : new ArrayList<>(liste);
		} finally {
			verrou.unlock();
		}
	}

	private void retirer(UUID societeId, SseEmitter emitter) {
		verrou.lock();
		try {
			List<SseEmitter> liste = emetteursParSociete.get(societeId);
			if (liste != null) {
				liste.remove(emitter);
				if (liste.isEmpty()) {
					emetteursParSociete.remove(societeId);
				}
			}
		} finally {
			verrou.unlock();
		}
	}

	private void retirerTous(UUID societeId, List<SseEmitter> morts) {
		if (morts.isEmpty()) {
			return;
		}
		verrou.lock();
		try {
			List<SseEmitter> liste = emetteursParSociete.get(societeId);
			if (liste != null) {
				liste.removeAll(morts);
				if (liste.isEmpty()) {
					emetteursParSociete.remove(societeId);
				}
			}
		} finally {
			verrou.unlock();
		}
	}
}
