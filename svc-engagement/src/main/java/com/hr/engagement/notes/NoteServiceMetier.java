package com.hr.engagement.notes;

import com.hr.commun.societe.SocieteContexte;
import com.hr.engagement.chatbot.ChatbotReferentielClient;
import com.hr.engagement.notes.NoteDtos.*;
import com.hr.engagement.web.EngagementMetierException;
import jakarta.persistence.criteria.Predicate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
public class NoteServiceMetier {

	private static final DateTimeFormatter PERIODE_FMT = DateTimeFormatter.ofPattern("yyyyMM").withZone(ZoneOffset.UTC);

	private final NoteServiceRepository noteRepo;
	private final CompteurNumeroRepository compteurRepo;
	private final NoteLikeRepository likeRepo;
	private final NoteCommentaireRepository commentaireRepo;
	private final NoteLectureRepository lectureRepo;
	private final StockageImageService stockageImageService;
	private final ApplicationEventPublisher eventPublisher;
	private final TransactionTemplate txTemplate;
	private final ChatbotReferentielClient referentielClient;

	public NoteServiceMetier(
			NoteServiceRepository noteRepo,
			CompteurNumeroRepository compteurRepo,
			NoteLikeRepository likeRepo,
			NoteCommentaireRepository commentaireRepo,
			NoteLectureRepository lectureRepo,
			StockageImageService stockageImageService,
			ApplicationEventPublisher eventPublisher,
			ObjectProvider<PlatformTransactionManager> txManagerProvider) {
		this(noteRepo, compteurRepo, likeRepo, commentaireRepo, lectureRepo,
				stockageImageService, eventPublisher, txManagerProvider, null);
	}

	@Autowired
	public NoteServiceMetier(
			NoteServiceRepository noteRepo,
			CompteurNumeroRepository compteurRepo,
			NoteLikeRepository likeRepo,
			NoteCommentaireRepository commentaireRepo,
			NoteLectureRepository lectureRepo,
			StockageImageService stockageImageService,
			ApplicationEventPublisher eventPublisher,
			ObjectProvider<PlatformTransactionManager> txManagerProvider,
			ChatbotReferentielClient referentielClient) {
		this.noteRepo = noteRepo;
		this.compteurRepo = compteurRepo;
		this.likeRepo = likeRepo;
		this.commentaireRepo = commentaireRepo;
		this.lectureRepo = lectureRepo;
		this.stockageImageService = stockageImageService;
		this.eventPublisher = eventPublisher;
		PlatformTransactionManager txManager = txManagerProvider != null ? txManagerProvider.getIfAvailable() : null;
		this.txTemplate = txManager != null ? new TransactionTemplate(txManager) : null;
		this.referentielClient = referentielClient;
	}

	@Transactional(readOnly = true)
	public PageResponse<NoteResponse> listerPubliees(
			UUID compteId, CategorieNote categorie, String q, boolean epingleeUniquement, int page, int taille) {
		Sort tri = Sort.by(Sort.Order.desc("epinglee"), Sort.Order.desc("publieeLe"), Sort.Order.desc("creeLe"));
		Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(50, Math.max(1, taille)), tri);
		Specification<NoteService> spec = construireSpecification(
				StatutNote.PUBLIEE, categorie, epingleeUniquement ? Boolean.TRUE : null, null, q);
		Page<NoteService> result = noteRepo.findAll(spec, pageable);
		return mapperPage(result, compteId);
	}

	@Transactional(readOnly = true)
	public NoteResponse obtenirPubliee(UUID noteId, UUID compteId) {
		NoteService note = noteRepo.findByIdAndStatut(noteId, StatutNote.PUBLIEE)
				.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));
		boolean aime = likeRepo.existsByNoteIdAndCompteId(noteId, compteId);
		boolean lu = lectureRepo.existsByNoteIdAndCompteId(noteId, compteId);
		return mapperNote(note, aime, lu);
	}

	@Transactional
	public NoteResponse liker(UUID noteId, UUID compteId) {
		NoteService note = noteRepo.findByIdAndStatut(noteId, StatutNote.PUBLIEE)
				.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));

		UUID societeId = SocieteContexte.courante();
		int affected = likeRepo.insererSiAbsent(UUID.randomUUID(), societeId, noteId, compteId, Instant.now());
		int nbLikes = note.getNbLikes();
		if (affected == 1) {
			noteRepo.incrementerLikes(noteId);
			nbLikes = note.getNbLikes() + 1;
			eventPublisher.publishEvent(new EngagementEvenements.NoteLikeMajEvent(societeId, noteId, nbLikes));
		}
		boolean lu = lectureRepo.existsByNoteIdAndCompteId(noteId, compteId);
		return mapperNote(note, true, lu, nbLikes, note.getNbCommentaires(), note.getNbLectures());
	}

	@Transactional
	public NoteResponse deliker(UUID noteId, UUID compteId) {
		NoteService note = noteRepo.findByIdAndStatut(noteId, StatutNote.PUBLIEE)
				.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));

		UUID societeId = SocieteContexte.courante();
		int affected = likeRepo.supprimerSiPresent(societeId, noteId, compteId);
		int nbLikes = note.getNbLikes();
		if (affected == 1) {
			noteRepo.decrementerLikes(noteId);
			nbLikes = Math.max(0, note.getNbLikes() - 1);
			eventPublisher.publishEvent(new EngagementEvenements.NoteLikeMajEvent(societeId, noteId, nbLikes));
		}
		boolean lu = lectureRepo.existsByNoteIdAndCompteId(noteId, compteId);
		return mapperNote(note, false, lu, nbLikes, note.getNbCommentaires(), note.getNbLectures());
	}

	@Transactional
	public NoteResponse accuserLecture(UUID noteId, UUID compteId, String nomComplet) {
		NoteService note = noteRepo.findByIdAndStatut(noteId, StatutNote.PUBLIEE)
				.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));

		UUID societeId = SocieteContexte.courante();
		String nom = nomComplet != null && !nomComplet.isBlank() ? nomComplet : "Collaborateur";
		int affected = lectureRepo.insererSiAbsent(UUID.randomUUID(), societeId, noteId, compteId, nom, Instant.now());
		int nbLectures = note.getNbLectures();
		if (affected == 1) {
			noteRepo.incrementerLectures(noteId);
			nbLectures = note.getNbLectures() + 1;
		}
		boolean aime = likeRepo.existsByNoteIdAndCompteId(noteId, compteId);
		return mapperNote(note, aime, true, note.getNbLikes(), note.getNbCommentaires(), nbLectures);
	}

	@Transactional(readOnly = true)
	public PageResponse<CommentaireResponse> listerCommentaires(
			UUID noteId, UUID compteId, boolean estRhOuAdmin, int page, int taille) {
		NoteService note = noteRepo.findById(noteId)
				.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));
		verifierLectureNote(note, compteId, estRhOuAdmin);
		Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, taille)));
		Page<NoteCommentaire> result = commentaireRepo.findByNoteIdOrderByCreeLeAsc(noteId, pageable);
		List<CommentaireResponse> contenu = result.getContent().stream()
				.map(c -> mapperCommentaire(c, compteId, estRhOuAdmin)).toList();
		return new PageResponse<>(contenu, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
	}

	@Transactional
	public CommentaireResponse ajouterCommentaire(
			UUID noteId, UUID compteId, String nomComplet, String role, CreerCommentaireRequest req) {
		NoteService note = noteRepo.findByIdAndStatut(noteId, StatutNote.PUBLIEE)
				.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));

		NoteCommentaire c = new NoteCommentaire();
		c.setNoteId(noteId);
		c.setAuteurCompteId(compteId);
		c.setAuteurNom(nomComplet);
		c.setAuteurRole(role);
		c.setContenu(req.contenu().trim());
		NoteCommentaire saved = commentaireRepo.save(c);

		noteRepo.incrementerCommentaires(noteId);
		int nouveauNb = note.getNbCommentaires() + 1;

		eventPublisher.publishEvent(new EngagementEvenements.NoteCommentaireAjouteEvent(
				SocieteContexte.courante(),
				noteId,
				note.getNumero(),
				note.getTitre(),
				note.getAuteurCompteId(),
				saved.getId(),
				compteId,
				nomComplet,
				saved.getContenu(),
				nouveauNb,
				saved.getCreeLe()
		));
		return mapperCommentaire(saved, compteId, false);
	}

	@Transactional
	public void supprimerCommentaire(UUID noteId, UUID commentId, UUID compteId, boolean estRhOuAdmin) {
		NoteService note = noteRepo.findById(noteId)
				.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));
		verifierLectureNote(note, compteId, estRhOuAdmin);

		NoteCommentaire c = commentaireRepo.findByIdAndNoteId(commentId, noteId)
				.orElseThrow(() -> EngagementMetierException.notFound("COMMENTAIRE_INTROUVABLE", "Commentaire introuvable."));

		if (!estRhOuAdmin && !c.getAuteurCompteId().equals(compteId)) {
			throw EngagementMetierException.forbidden("ACCES_REFUSE",
					"Vous ne pouvez supprimer que vos propres commentaires.");
		}
		commentaireRepo.delete(c);
		noteRepo.decrementerCommentaires(noteId);
		int nouveauNb = Math.max(0, note.getNbCommentaires() - 1);

		eventPublisher.publishEvent(new EngagementEvenements.NoteCommentaireSupprimeEvent(
				SocieteContexte.courante(), noteId, commentId, nouveauNb));
	}

	/**
	 * Télécharge l'image HORS transaction JDBC (B-CONC-1) avec contrôle anti-IDOR DIRECTION (B-SEC-1).
	 */
	public ImageChargee telechargerImage(UUID noteId, UUID compteId, boolean estRhOuAdmin) {
		ImageMeta meta = enTransaction(() -> {
			NoteService note = noteRepo.findById(noteId)
					.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note introuvable."));
			verifierLectureNote(note, compteId, estRhOuAdmin);
			if (note.getImageObjetMinio() == null || note.getImageObjetMinio().isBlank()) {
				throw EngagementMetierException.notFound("IMAGE_INTROUVABLE", "Cette note ne possède pas d'image.");
			}
			String ct = note.getImageContentType() != null ? note.getImageContentType() : "image/jpeg";
			return new ImageMeta(note.getImageObjetMinio(), ct);
		});
		byte[] octets = stockageImageService.telecharger(meta.cleObjet());
		return new ImageChargee(octets, meta.contentType());
	}

	// --- Administration (RH, ADMIN, DIRECTION avec règle A4) ---

	@Transactional(readOnly = true)
	public PageResponse<NoteResponse> listerAdmin(
			UUID compteId, boolean estRhOuAdmin, StatutNote statut, CategorieNote categorie, String q, int page, int taille) {
		Sort tri = Sort.by(Sort.Order.desc("epinglee"), Sort.Order.desc("creeLe"));
		Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(50, Math.max(1, taille)), tri);
		UUID filtreAuteur = estRhOuAdmin ? null : compteId;
		Specification<NoteService> spec = construireSpecification(statut, categorie, null, filtreAuteur, q);
		Page<NoteService> result = noteRepo.findAll(spec, pageable);
		return mapperPage(result, compteId);
	}

	private static Specification<NoteService> construireSpecification(
			StatutNote statut, CategorieNote categorie, Boolean epinglee, UUID auteurCompteId, String q) {
		return (root, query, cb) -> {
			List<Predicate> predicats = new ArrayList<>();
			if (statut != null) {
				predicats.add(cb.equal(root.get("statut"), statut));
			}
			if (categorie != null) {
				predicats.add(cb.equal(root.get("categorie"), categorie));
			}
			if (Boolean.TRUE.equals(epinglee)) {
				predicats.add(cb.isTrue(root.get("epinglee")));
			}
			if (auteurCompteId != null) {
				predicats.add(cb.equal(root.get("auteurCompteId"), auteurCompteId));
			}
			if (q != null && !q.isBlank()) {
				String motif = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
				predicats.add(cb.or(
						cb.like(cb.lower(root.get("titre")), motif),
						cb.like(cb.lower(root.get("contenu")), motif),
						cb.like(cb.lower(root.get("numero")), motif)
				));
			}
			return cb.and(predicats.toArray(new Predicate[0]));
		};
	}

	@Transactional
	public NoteResponse creerAdmin(UUID compteId, String nomComplet, String role, CreerNoteRequest req) {
		NoteService note = new NoteService();
		note.setNumero(genererNumeroSequentiel());
		note.setTitre(req.titre().trim());
		note.setContenu(req.contenu().trim());
		note.setCategorie(req.categorie() != null ? req.categorie() : CategorieNote.GENERALE);
		note.setEpinglee(Boolean.TRUE.equals(req.epinglee()));
		note.setAccuseLectureRequis(Boolean.TRUE.equals(req.accuseLectureRequis()));
		note.setAuteurCompteId(compteId);
		note.setAuteurNom(nomComplet);
		note.setAuteurRole(role);

		boolean publier = Boolean.TRUE.equals(req.publierImmediatement());
		if (publier) {
			note.setStatut(StatutNote.PUBLIEE);
			note.setPublieeLe(Instant.now());
		} else {
			note.setStatut(StatutNote.BROUILLON);
		}
		NoteService saved = noteRepo.save(note);
		if (publier) {
			publierEvenementPublication(saved);
		}
		return mapperNote(saved, false, false);
	}

	@Transactional
	public NoteResponse modifierAdmin(UUID noteId, UUID compteId, boolean estRhOuAdmin, ModifierNoteRequest req) {
		NoteService note = noteRepo.findById(noteId)
				.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));
		verifierDroitModification(note, compteId, estRhOuAdmin);
		if (note.getStatut() == StatutNote.ARCHIVEE) {
			throw EngagementMetierException.conflict("NOTE_ARCHIVEE", "Une note archivée ne peut plus être modifiée.");
		}
		note.setTitre(req.titre().trim());
		note.setContenu(req.contenu().trim());
		if (req.categorie() != null) {
			note.setCategorie(req.categorie());
		}
		if (req.epinglee() != null) {
			note.setEpinglee(req.epinglee());
		}
		if (req.accuseLectureRequis() != null) {
			note.setAccuseLectureRequis(req.accuseLectureRequis());
		}
		note.setModifieeLe(Instant.now());
		NoteService saved = noteRepo.save(note);
		boolean aime = likeRepo.existsByNoteIdAndCompteId(noteId, compteId);
		boolean lu = lectureRepo.existsByNoteIdAndCompteId(noteId, compteId);
		return mapperNote(saved, aime, lu);
	}

	@Transactional
	public NoteResponse publierAdmin(UUID noteId, UUID compteId, boolean estRhOuAdmin) {
		NoteService note = noteRepo.findById(noteId)
				.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));
		verifierDroitModification(note, compteId, estRhOuAdmin);
		if (note.getStatut() == StatutNote.ARCHIVEE) {
			throw EngagementMetierException.conflict("NOTE_ARCHIVEE", "Une note archivée ne peut pas être republiée.");
		}
		if (note.getStatut() != StatutNote.PUBLIEE) {
			note.setStatut(StatutNote.PUBLIEE);
			note.setPublieeLe(Instant.now());
			note.setModifieeLe(Instant.now());
			note = noteRepo.save(note);
			publierEvenementPublication(note);
		}
		boolean aime = likeRepo.existsByNoteIdAndCompteId(noteId, compteId);
		boolean lu = lectureRepo.existsByNoteIdAndCompteId(noteId, compteId);
		return mapperNote(note, aime, lu);
	}

	@Transactional
	public NoteResponse archiverAdmin(UUID noteId, UUID compteId, boolean estRhOuAdmin) {
		NoteService note = noteRepo.findById(noteId)
				.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));
		verifierDroitModification(note, compteId, estRhOuAdmin);
		if (note.getStatut() != StatutNote.ARCHIVEE) {
			note.setStatut(StatutNote.ARCHIVEE);
			note.setEpinglee(false);
			note.setModifieeLe(Instant.now());
			note = noteRepo.save(note);
			eventPublisher.publishEvent(new EngagementEvenements.NoteArchiveeEvent(
					SocieteContexte.courante(), note.getId(), note.getNumero()));
		}
		boolean aime = likeRepo.existsByNoteIdAndCompteId(noteId, compteId);
		boolean lu = lectureRepo.existsByNoteIdAndCompteId(noteId, compteId);
		return mapperNote(note, aime, lu);
	}

	/**
	 * Téléverse l'image vers MinIO HORS transaction JDBC (B-CONC-1).
	 */
	public NoteResponse televerserImageAdmin(UUID noteId, UUID compteId, boolean estRhOuAdmin, MultipartFile fichier) {
		UUID societeId = enTransaction(() -> {
			NoteService note = noteRepo.findById(noteId)
					.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));
			verifierDroitModification(note, compteId, estRhOuAdmin);
			return SocieteContexte.courante();
		});

		StockageImageService.ImageStockee stockee = stockageImageService.televerser(societeId, noteId, fichier);

		return enTransaction(() -> {
			NoteService note = noteRepo.findById(noteId)
					.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));
			verifierDroitModification(note, compteId, estRhOuAdmin);
			note.setImageObjetMinio(stockee.cleObjet());
			note.setImageContentType(stockee.contentType());
			note.setModifieeLe(Instant.now());
			NoteService saved = noteRepo.save(note);
			boolean aime = likeRepo.existsByNoteIdAndCompteId(noteId, compteId);
			boolean lu = lectureRepo.existsByNoteIdAndCompteId(noteId, compteId);
			return mapperNote(saved, aime, lu);
		});
	}

	@Transactional(readOnly = true)
	public PageResponse<LectureResponse> listerLecturesAdmin(
			UUID noteId, UUID compteId, boolean estRhOuAdmin, int page, int taille) {
		NoteService note = noteRepo.findById(noteId)
				.orElseThrow(() -> EngagementMetierException.notFound("NOTE_INTROUVABLE", "Note de service introuvable."));
		verifierDroitModification(note, compteId, estRhOuAdmin);
		Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, taille)));
		Page<NoteLecture> result = lectureRepo.findByNoteIdOrderByLuLeDesc(noteId, pageable);
		List<LectureResponse> contenu = result.getContent().stream()
				.map(l -> new LectureResponse(
						l.getId(),
						l.getNoteId(),
						l.getCompteId(),
						resoudreNomAffiche(l.getCompteId(), l.getNomComplet(), "Collaborateur"),
						l.getLuLe()))
				.toList();
		return new PageResponse<>(contenu, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
	}

	private void verifierLectureNote(NoteService note, UUID compteId, boolean estRhOuAdmin) {
		if (note.getStatut() != StatutNote.PUBLIEE
				&& !estRhOuAdmin
				&& !note.getAuteurCompteId().equals(compteId)) {
			throw EngagementMetierException.forbidden("ACCES_REFUSE",
					"Accès refusé à une note non publiée.");
		}
	}

	/**
	 * Décision A4 : RH et ADMIN gèrent toutes les notes ; DIRECTION gère ses propres notes uniquement.
	 */
	private void verifierDroitModification(NoteService note, UUID compteId, boolean estRhOuAdmin) {
		if (!estRhOuAdmin && !note.getAuteurCompteId().equals(compteId)) {
			throw EngagementMetierException.forbidden("ACCES_REFUSE",
					"Le rôle DIRECTION ne peut gérer que ses propres notes de service.");
		}
	}

	private void publierEvenementPublication(NoteService note) {
		eventPublisher.publishEvent(new EngagementEvenements.NotePublieeEvent(
				SocieteContexte.courante(),
				note.getId(),
				note.getNumero(),
				note.getTitre(),
				note.getCategorie(),
				note.isEpinglee(),
				note.getAuteurCompteId(),
				note.getAuteurNom(),
				note.getPublieeLe()
		));
	}

	private String genererNumeroSequentiel() {
		String periode = PERIODE_FMT.format(Instant.now());
		UUID societeId = SocieteContexte.courante();
		compteurRepo.amorcerSiAbsent(UUID.randomUUID(), societeId, periode);
		CompteurNumero compteur = compteurRepo.trouverPourMiseAJour(periode)
				.orElseThrow(() -> new IllegalStateException("Compteur introuvable pour période " + periode));
		int suivant = compteur.getDernierNumero() + 1;
		compteur.setDernierNumero(suivant);
		compteurRepo.save(compteur);
		return String.format("NDS-%s-%04d", periode, suivant);
	}

	private <T> T enTransaction(Supplier<T> action) {
		if (txTemplate == null) {
			return action.get();
		}
		return txTemplate.execute(s -> action.get());
	}

	private PageResponse<NoteResponse> mapperPage(Page<NoteService> page, UUID compteId) {
		List<UUID> ids = page.getContent().stream().map(NoteService::getId).toList();
		Set<UUID> aimes = ids.isEmpty() ? Set.of()
				: likeRepo.findByNoteIdInAndCompteId(ids, compteId).stream()
						.map(NoteLike::getNoteId).collect(Collectors.toSet());
		Set<UUID> lus = ids.isEmpty() ? Set.of()
				: lectureRepo.findByNoteIdInAndCompteId(ids, compteId).stream()
						.map(NoteLecture::getNoteId).collect(Collectors.toSet());

		List<NoteResponse> contenu = page.getContent().stream()
				.map(n -> mapperNote(n, aimes.contains(n.getId()), lus.contains(n.getId())))
				.toList();
		return new PageResponse<>(contenu, page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
	}

	private NoteResponse mapperNote(NoteService n, boolean aimeParMoi, boolean luParMoi) {
		return mapperNote(n, aimeParMoi, luParMoi, n.getNbLikes(), n.getNbCommentaires(), n.getNbLectures());
	}

	private NoteResponse mapperNote(
			NoteService n, boolean aimeParMoi, boolean luParMoi,
			int nbLikes, int nbCommentaires, int nbLectures) {
		boolean aImage = n.getImageObjetMinio() != null && !n.getImageObjetMinio().isBlank();
		String imageUrl = aImage ? "/api/rh/v1/notes/" + n.getId() + "/image" : null;
		return new NoteResponse(
				n.getId(),
				n.getNumero(),
				n.getTitre(),
				n.getContenu(),
				n.getCategorie(),
				n.getStatut(),
				n.isEpinglee(),
				n.isAccuseLectureRequis(),
				aImage,
				imageUrl,
				n.getAuteurCompteId(),
				resoudreNomAffiche(n.getAuteurCompteId(), n.getAuteurNom(), "Direction RH"),
				n.getAuteurRole(),
				nbLikes,
				nbCommentaires,
				nbLectures,
				aimeParMoi,
				luParMoi,
				n.getPublieeLe(),
				n.getCreeLe(),
				n.getModifieeLe(),
				n.getVersion()
		);
	}

	private CommentaireResponse mapperCommentaire(NoteCommentaire c, UUID compteId, boolean estRhOuAdmin) {
		boolean supprimable = estRhOuAdmin || c.getAuteurCompteId().equals(compteId);
		return new CommentaireResponse(
				c.getId(),
				c.getNoteId(),
				c.getAuteurCompteId(),
				resoudreNomAffiche(c.getAuteurCompteId(), c.getAuteurNom(), "Collaborateur"),
				c.getAuteurRole(),
				c.getContenu(),
				supprimable,
				c.getCreeLe()
		);
	}

	private String resoudreNomAffiche(UUID compteId, String nomStocke, String repli) {
		if (!ChatbotReferentielClient.estCodeOuVide(nomStocke)) {
			return nomStocke.trim();
		}
		if (referentielClient != null && compteId != null) {
			UUID societeId = SocieteContexte.couranteOuVide().orElse(null);
			return referentielClient.resoudreNomComplet(societeId, compteId, null, repli);
		}
		return repli;
	}

	private record ImageMeta(String cleObjet, String contentType) {
	}

	public record ImageChargee(byte[] octets, String contentType) {
	}
}
