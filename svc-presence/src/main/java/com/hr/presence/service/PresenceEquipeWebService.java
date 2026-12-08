package com.hr.presence.service;

import com.hr.presence.client.ReferentielClient;
import com.hr.presence.client.ReferentielClient.Affectation;
import com.hr.presence.client.ReferentielClient.CollaborateurResolu;
import com.hr.presence.client.ReferentielClient.ValideurPointage;
import com.hr.presence.config.ClockConfig;
import com.hr.presence.domain.EtatJourHeuresSup;
import com.hr.presence.dto.RegimeTravailDtos.AffectationRegimeResponse;
import com.hr.presence.dto.RegimeTravailDtos.EquipeCollaborateurDto;
import com.hr.presence.dto.RegimeTravailDtos.RegimeResume;
import com.hr.presence.dto.TempsTravailDtos.PageLignes;
import com.hr.presence.dto.TempsTravailDtos.TempsTravailResponse;
import com.hr.presence.entity.PresenceCollaborateurRegime;
import com.hr.presence.entity.PresenceRegimeTravail;
import com.hr.presence.repository.PresenceCollaborateurRegimeRepository;
import com.hr.presence.repository.PresenceRegimeTravailRepository;
import com.hr.presence.web.PresenceMetierException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Service du Portail Web RO / Responsable d'équipe (D-P33).
 * Tout appel au référentiel (périmètre D-H03) est effectué avant l'accès transactionnel JPA.
 */
@Service
public class PresenceEquipeWebService {

	private final ReferentielClient referentielClient;
	private final PresenceRegimeTravailRepository regimeRepository;
	private final PresenceCollaborateurRegimeRepository affectationRepository;
	private final TempsTravailService tempsTravailService;
	private final TempsTravailExcelService excelService;
	private final TransactionTemplate readOnlyTransactionTemplate;
	private final Clock clock;

	public PresenceEquipeWebService(
			ReferentielClient referentielClient,
			PresenceRegimeTravailRepository regimeRepository,
			PresenceCollaborateurRegimeRepository affectationRepository,
			TempsTravailService tempsTravailService,
			TempsTravailExcelService excelService,
			PlatformTransactionManager transactionManager,
			Clock clock) {
		this.referentielClient = referentielClient;
		this.regimeRepository = regimeRepository;
		this.affectationRepository = affectationRepository;
		this.tempsTravailService = tempsTravailService;
		this.excelService = excelService;
		this.readOnlyTransactionTemplate = new TransactionTemplate(transactionManager);
		this.readOnlyTransactionTemplate.setReadOnly(true);
		this.clock = clock;
	}

	public List<EquipeCollaborateurDto> listerEquipe() {
		ValideurPointage moi = referentielClient.monValideurPointage();
		List<CollaborateurResolu> perimetre = referentielClient.perimetreValidation(moi.collaborateurId());
		if (perimetre.isEmpty()) {
			return List.of();
		}
		List<UUID> ids = perimetre.stream().map(CollaborateurResolu::collaborateurId).toList();
		Map<UUID, Affectation> affsRef = new HashMap<>();
		for (Affectation a : referentielClient.affectations(ids)) {
			if (a != null && a.collaborateurId() != null) {
				affsRef.put(a.collaborateurId(), a);
			}
		}

		LocalDate aujourdhui = clock.instant().atZone(ClockConfig.ZONE_TUNIS).toLocalDate();
		LocalDate debutCycle = AffectationRegimeService.debutCycleCourant(aujourdhui);

		return readOnlyTransactionTemplate.execute(status -> {
			Map<UUID, PresenceRegimeTravail> regimesParId = regimeRepository.findAll().stream()
					.collect(Collectors.toMap(PresenceRegimeTravail::getId, r -> r));
			PresenceRegimeTravail regimeDefaut = regimesParId.values().stream()
					.filter(r -> r.isEstDefaut() && r.isActif())
					.findFirst()
					.orElse(null);

			Map<UUID, List<PresenceCollaborateurRegime>> affsParCollab = new HashMap<>();
			for (PresenceCollaborateurRegime a : affectationRepository.findActivesEtFutures(ids, aujourdhui)) {
				affsParCollab.computeIfAbsent(a.getCollaborateurId(), k -> new ArrayList<>()).add(a);
			}

			return perimetre.stream()
					.map(c -> {
						UUID id = c.collaborateurId();
						Affectation aRef = affsRef.get(id);
						List<PresenceCollaborateurRegime> liste = affsParCollab.getOrDefault(id, List.of());

						PresenceCollaborateurRegime active = liste.stream()
								.filter(a -> !a.getDateDebut().isAfter(aujourdhui)
										&& (a.getDateFin() == null || !a.getDateFin().isBefore(aujourdhui)))
								.findFirst()
								.orElse(null);

						PresenceCollaborateurRegime prochaine = liste.stream()
								.filter(a -> a.getDateDebut().isAfter(aujourdhui))
								.min(Comparator.comparing(PresenceCollaborateurRegime::getDateDebut))
								.orElse(null);

						PresenceRegimeTravail rActuel = active != null
								? regimesParId.getOrDefault(active.getRegimeId(), regimeDefaut)
								: regimeDefaut;
						RegimeResume resume = rActuel != null ? RegimeTravailService.versResume(rActuel) : null;

						AffectationRegimeResponse prochaineDto = null;
						if (prochaine != null) {
							PresenceRegimeTravail rProch = regimesParId.get(prochaine.getRegimeId());
							boolean modifiable = !prochaine.getDateDebut().isBefore(debutCycle);
							prochaineDto = AffectationRegimeService.versReponse(prochaine, rProch, modifiable);
						}

						String nom = aRef != null && aRef.nomFamille() != null && !aRef.nomFamille().isBlank()
								? aRef.nomFamille()
								: c.nom();
						String prenom = aRef != null ? aRef.prenom() : null;
						return new EquipeCollaborateurDto(
								id,
								c.compteId(),
								c.matricule(),
								nom,
								prenom,
								aRef != null ? aRef.qualificationAffichee() : null,
								aRef != null ? aRef.affectationAffichee() : null,
								aRef != null ? aRef.directionLibelle() : c.directionLibelle(),
								aRef != null ? aRef.departementLibelle() : null,
								aRef != null ? aRef.serviceLibelle() : null,
								resume,
								active == null,
								prochaineDto);
					})
					.sorted(Comparator.comparing((EquipeCollaborateurDto e) -> e.nom() == null ? "" : e.nom().toLowerCase())
							.thenComparing(EquipeCollaborateurDto::collaborateurId))
					.toList();
		});
	}

	public TempsTravailResponse consulterTempsTravail(
			LocalDate du,
			LocalDate au,
			UUID collaborateurId,
			UUID siteId,
			EtatJourHeuresSup etat,
			int page,
			int size) {
		ValideurPointage moi = referentielClient.monValideurPointage();
		List<CollaborateurResolu> perimetre = referentielClient.perimetreValidation(moi.collaborateurId());

		if (collaborateurId != null) {
			CollaborateurResolu cible = perimetre.stream()
					.filter(c -> collaborateurId.equals(c.collaborateurId()))
					.findFirst()
					.orElseThrow(() -> PresenceMetierException.forbidden("HORS_PERIMETRE",
							"Ce collaborateur ne fait pas partie de votre périmètre de validation"));
			Set<String> identites = new LinkedHashSet<>();
			identites.add(cible.collaborateurId().toString());
			if (cible.compteId() != null) {
				identites.add(cible.compteId().toString());
			}
			return tempsTravailService.consulterPourIdentites(du, au, identites, siteId, etat, page, size);
		}

		if (perimetre.isEmpty()) {
			return new TempsTravailResponse(new PageLignes(List.of(), 0, 0, Math.max(page, 0), Math.clamp(size, 1, 200)),
					0L, 0, 0, 0, List.of());
		}

		Set<String> identites = new LinkedHashSet<>();
		for (CollaborateurResolu c : perimetre) {
			if (c.collaborateurId() != null) {
				identites.add(c.collaborateurId().toString());
			}
			if (c.compteId() != null) {
				identites.add(c.compteId().toString());
			}
		}
		return tempsTravailService.consulterPourIdentites(du, au, identites, siteId, etat, page, size);
	}

	public byte[] exporterTempsTravail(
			YearMonth ym,
			List<UUID> collaborateurIds,
			UUID siteId,
			EtatJourHeuresSup etat) {
		ValideurPointage moi = referentielClient.monValideurPointage();
		List<CollaborateurResolu> perimetre = referentielClient.perimetreValidation(moi.collaborateurId());
		Set<UUID> autorises = perimetre.stream()
				.map(CollaborateurResolu::collaborateurId)
				.collect(Collectors.toSet());

		for (UUID id : collaborateurIds) {
			if (!autorises.contains(id)) {
				throw PresenceMetierException.forbidden("HORS_PERIMETRE",
						"Un ou plusieurs collaborateurs sélectionnés sont hors de votre périmètre de validation");
			}
		}
		return excelService.exporter(ym.toString(), collaborateurIds, siteId, null, etat);
	}
}
