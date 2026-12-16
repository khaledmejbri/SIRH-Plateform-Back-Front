package com.hr.referentiel.service;

import com.hr.referentiel.domain.StatutDemandeAdministrativeRh;
import com.hr.referentiel.dto.SyntheseAssistantDto;
import com.hr.referentiel.dto.SyntheseAssistantDto.DemandeRecenteAssistantDto;
import com.hr.referentiel.dto.SyntheseAssistantDto.SoldeAssistantDto;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.entity.DemandeAdministrativeRh;
import com.hr.referentiel.repository.CollaborateurRepository;
import com.hr.referentiel.repository.DemandeAdministrativeRhRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Agrège en lecture seule la synthèse d'un collaborateur (fiche, solde de congés, 5 dernières demandes M01)
 * pour le moteur hybride du chatbot M11 (ADR-M03-M11 § 1.6).
 */
@Service
public class SyntheseAssistantService {

	public static final Set<StatutDemandeAdministrativeRh> STATUTS_EN_ATTENTE = Set.of(
			StatutDemandeAdministrativeRh.SOUMISE,
			StatutDemandeAdministrativeRh.EN_VALIDATION_SUPERIEUR,
			StatutDemandeAdministrativeRh.EN_VALIDATION_RRH,
			StatutDemandeAdministrativeRh.EN_COURS,
			StatutDemandeAdministrativeRh.A_COMPLETER);

	private final CollaborateurRepository collaborateurRepository;
	private final SoldeCongeService soldeCongeService;
	private final DemandeAdministrativeRhRepository demandeRepository;
	private final Clock clock;

	public SyntheseAssistantService(
			CollaborateurRepository collaborateurRepository,
			SoldeCongeService soldeCongeService,
			DemandeAdministrativeRhRepository demandeRepository,
			Clock clock) {
		this.collaborateurRepository = collaborateurRepository;
		this.soldeCongeService = soldeCongeService;
		this.demandeRepository = demandeRepository;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public Optional<SyntheseAssistantDto> obtenirParCompte(UUID compteId) {
		if (compteId == null) {
			return Optional.empty();
		}
		return collaborateurRepository.findAvecUniteByCompteUtilisateurId(compteId)
				.map(this::construireSynthese);
	}

	private SyntheseAssistantDto construireSynthese(Collaborateur c) {
		String prenom = c.getPrenom() == null ? "" : c.getPrenom().trim();
		String nom = c.getNom() == null ? "" : c.getNom().trim();
		String nomComplet = (prenom + " " + nom).trim();
		String poste = c.getPosteLibelle() != null ? c.getPosteLibelle() : c.getFonction();
		String uniteNom = c.getUnite() != null ? c.getUnite().getLibelle() : null;

		BigDecimal acquis = soldeCongeService.acquis(c.getId());
		BigDecimal reserve = soldeCongeService.reserve(c.getId());
		BigDecimal disponible = acquis.subtract(reserve);
		int annee = LocalDate.now(clock).getYear();
		List<SoldeAssistantDto> soldes = List.of(
				new SoldeAssistantDto("ANNUEL", "Congé annuel", disponible, annee));

		List<DemandeRecenteAssistantDto> demandesRecentes = demandeRepository
				.findTop5ByDemandeurIdOrderByCreeLeDesc(c.getId())
				.stream()
				.map(this::versDemandeDto)
				.toList();

		long nbDemandesEnAttente = demandeRepository.countByDemandeurIdAndStatutIn(c.getId(), STATUTS_EN_ATTENTE);

		return new SyntheseAssistantDto(
				c.getId(),
				nomComplet,
				c.getMatricule(),
				poste,
				uniteNom,
				soldes,
				demandesRecentes,
				nbDemandesEnAttente);
	}

	private DemandeRecenteAssistantDto versDemandeDto(DemandeAdministrativeRh d) {
		return new DemandeRecenteAssistantDto(
				d.getId(),
				d.getNumero(),
				d.getTypeDemande() != null ? d.getTypeDemande().name() : null,
				d.getStatut() != null ? d.getStatut().name() : null,
				d.getPeriodeDebut(),
				d.getPeriodeFin());
	}
}
