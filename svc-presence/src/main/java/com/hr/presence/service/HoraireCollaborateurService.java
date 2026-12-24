package com.hr.presence.service;

import com.hr.presence.domain.JourSemaine;
import com.hr.presence.dto.HoraireCollaborateurDtos.GrilleHoraireCollaborateurRequest;
import com.hr.presence.dto.HoraireCollaborateurDtos.GrilleHoraireCollaborateurResponse;
import com.hr.presence.dto.HoraireCollaborateurDtos.HoraireCollaborateurResponse;
import com.hr.presence.dto.HoraireCollaborateurDtos.JourHoraireCollaborateurRequest;
import com.hr.presence.dto.HoraireDtos.JourHoraireRequest;
import com.hr.presence.entity.PresenceHoraireCollaborateur;
import com.hr.presence.repository.PresenceHoraireCollaborateurRepository;
import com.hr.presence.security.ActeurResolver;
import com.hr.presence.security.ActeurResolver.Acteur;
import com.hr.presence.service.FenetreHoraireService.Horaire;
import com.hr.presence.web.PresenceMetierException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Gestion des horaires spécifiques par collaborateur / gardien de nuit (D-P41).
 * Réutilise la validation de semaine et d'anti-chevauchement de {@link HoraireSiteService} et {@link FenetreHoraireService}.
 */
@Service
public class HoraireCollaborateurService {

	private final PresenceHoraireCollaborateurRepository repository;
	private final ActeurResolver acteurResolver;
	private final Clock clock;

	public HoraireCollaborateurService(
			PresenceHoraireCollaborateurRepository repository,
			ActeurResolver acteurResolver,
			Clock clock) {
		this.repository = repository;
		this.acteurResolver = acteurResolver;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public List<HoraireCollaborateurResponse> lister(UUID collaborateurId) {
		List<PresenceHoraireCollaborateur> lignes = collaborateurId != null
				? repository.findByCollaborateurIdOrderByDateDebutDescJourSemaineAsc(collaborateurId)
				: repository.findByActifTrueOrderByCollaborateurIdAscJourSemaineAsc();
		return lignes.stream().map(HoraireCollaborateurService::versReponse).toList();
	}

	@Transactional
	public GrilleHoraireCollaborateurResponse remplacerGrille(UUID collaborateurId, GrilleHoraireCollaborateurRequest req) {
		if (req == null) {
			throw PresenceMetierException.badRequest("REQUETE_INVALIDE", "Corps de requête requis");
		}
		UUID cible = collaborateurId != null ? collaborateurId : req.collaborateurId();
		if (cible == null) {
			throw PresenceMetierException.badRequest("COLLABORATEUR_OBLIGATOIRE", "Le collaborateur est obligatoire");
		}
		LocalDate dateDebut = req.dateDebut();
		LocalDate dateFin = req.dateFin();
		if (dateDebut == null) {
			throw PresenceMetierException.badRequest("DATE_DEBUT_OBLIGATOIRE", "La date de début est obligatoire");
		}
		if (dateFin != null && dateFin.isBefore(dateDebut)) {
			throw PresenceMetierException.badRequest("PERIODE_INVALIDE", "La date de fin précède la date de début");
		}

		int tolAvant = HoraireSiteService.exigerTolerance(req.toleranceAvantMinutes());
		int tolApres = HoraireSiteService.exigerTolerance(req.toleranceApresMinutes());
		List<JourHoraireRequest> joursConvertis = req.jours() == null ? List.of() : req.jours().stream()
				.map(j -> j == null ? null : new JourHoraireRequest(j.jour(), j.debut(), j.fin()))
				.toList();
		Map<DayOfWeek, Horaire> nouveaux = HoraireSiteService.lireJours(joursConvertis);
		verifierRegles(nouveaux, tolAvant, tolApres);

		Acteur auteur = acteurResolver.depuisJwt();
		String updatedBy = auteur.login() != null ? auteur.login() : auteur.libelle();
		Instant maintenant = clock.instant();

		// Désactive les anciennes lignes actives chevauchant la nouvelle période pour ce collaborateur.
		List<PresenceHoraireCollaborateur> existantes = repository.findByCollaborateurIdAndActifTrueOrderByJourSemaineAsc(cible);
		for (PresenceHoraireCollaborateur e : existantes) {
			if (periodesSeChevauchent(e.getDateDebut(), e.getDateFin(), dateDebut, dateFin)) {
				e.setActif(false);
				e.setUpdatedAt(maintenant);
				e.setUpdatedBy(updatedBy);
				repository.save(e);
			}
		}

		List<PresenceHoraireCollaborateur> crees = new ArrayList<>();
		List<Map.Entry<DayOfWeek, Horaire>> tries = nouveaux.entrySet().stream()
				.sorted(Map.Entry.comparingByKey())
				.toList();
		for (Map.Entry<DayOfWeek, Horaire> e : tries) {
			PresenceHoraireCollaborateur h = new PresenceHoraireCollaborateur();
			h.setCollaborateurId(cible);
			h.setJourSemaine(e.getKey().getValue());
			h.setHeureDebut(e.getValue().debut());
			h.setHeureFin(e.getValue().fin());
			h.setToleranceAvantMinutes(tolAvant);
			h.setToleranceApresMinutes(tolApres);
			h.setDateDebut(dateDebut);
			h.setDateFin(dateFin);
			h.setActif(true);
			h.setCreatedAt(maintenant);
			h.setUpdatedAt(maintenant);
			h.setUpdatedBy(updatedBy);
			crees.add(repository.save(h));
		}

		List<HoraireCollaborateurResponse> lignes = crees.stream()
				.sorted(Comparator.comparingInt(PresenceHoraireCollaborateur::getJourSemaine))
				.map(HoraireCollaborateurService::versReponse)
				.toList();
		return new GrilleHoraireCollaborateurResponse(cible, dateDebut, dateFin, tolAvant, tolApres, true, lignes);
	}

	@Transactional
	public HoraireCollaborateurResponse desactiver(UUID id) {
		PresenceHoraireCollaborateur h = exigerLigne(id);
		Acteur auteur = acteurResolver.depuisJwt();
		h.setActif(false);
		h.setUpdatedAt(clock.instant());
		h.setUpdatedBy(auteur.login() != null ? auteur.login() : auteur.libelle());
		return versReponse(repository.save(h));
	}

	@Transactional
	public void supprimer(UUID id) {
		PresenceHoraireCollaborateur h = exigerLigne(id);
		repository.delete(h);
	}

	private PresenceHoraireCollaborateur exigerLigne(UUID id) {
		return repository.findById(id)
				.orElseThrow(() -> PresenceMetierException.notFound("HORAIRE_COLLABORATEUR_INTROUVABLE",
						"Horaire spécifique introuvable"));
	}

	private static void verifierRegles(Map<DayOfWeek, Horaire> jours, int toleranceAvant, int toleranceApres) {
		for (Map.Entry<DayOfWeek, Horaire> e : jours.entrySet()) {
			if (e.getValue().debut().equals(e.getValue().fin())) {
				throw PresenceMetierException.unprocessable("HORAIRE_INVALIDE",
						"L'heure de début et l'heure de fin ne peuvent pas être identiques ("
								+ JourSemaine.de(e.getKey()).name() + ")");
			}
		}
		FenetreHoraireService.verifierSemaineSansChevauchement(jours, toleranceAvant, toleranceApres);
	}

	static boolean periodesSeChevauchent(LocalDate debutA, LocalDate finA, LocalDate debutB, LocalDate finB) {
		boolean aAvantB = finA != null && finA.isBefore(debutB);
		boolean bAvantA = finB != null && finB.isBefore(debutA);
		return !aAvantB && !bAvantA;
	}

	static HoraireCollaborateurResponse versReponse(PresenceHoraireCollaborateur h) {
		String jourNom = JourSemaine.de(DayOfWeek.of(h.getJourSemaine())).name();
		return new HoraireCollaborateurResponse(
				h.getId(),
				h.getCollaborateurId(),
				jourNom,
				h.getJourSemaine(),
				FenetreHoraireService.HEURE_MINUTE.format(h.getHeureDebut()),
				FenetreHoraireService.HEURE_MINUTE.format(h.getHeureFin()),
				h.estDeNuit(),
				h.getToleranceAvantMinutes(),
				h.getToleranceApresMinutes(),
				h.getDateDebut(),
				h.getDateFin(),
				h.isActif(),
				h.getCreatedAt(),
				h.getUpdatedAt(),
				h.getUpdatedBy());
	}
}
