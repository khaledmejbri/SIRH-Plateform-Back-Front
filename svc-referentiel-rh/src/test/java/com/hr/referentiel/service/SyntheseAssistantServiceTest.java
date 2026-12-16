package com.hr.referentiel.service;

import com.hr.referentiel.domain.StatutDemandeAdministrativeRh;
import com.hr.referentiel.domain.TypeDemandeAdministrativeRh;
import com.hr.referentiel.dto.SyntheseAssistantDto;
import com.hr.referentiel.entity.Collaborateur;
import com.hr.referentiel.entity.DemandeAdministrativeRh;
import com.hr.referentiel.entity.UniteOrganisation;
import com.hr.referentiel.repository.CollaborateurRepository;
import com.hr.referentiel.repository.DemandeAdministrativeRhRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SyntheseAssistantServiceTest {

	private final CollaborateurRepository collaborateurRepository = mock(CollaborateurRepository.class);
	private final SoldeCongeService soldeCongeService = mock(SoldeCongeService.class);
	private final DemandeAdministrativeRhRepository demandeRepository = mock(DemandeAdministrativeRhRepository.class);
	private final Clock clock = Clock.fixed(Instant.parse("2026-12-15T10:00:00Z"), ZoneOffset.UTC);

	private final SyntheseAssistantService service = new SyntheseAssistantService(
			collaborateurRepository, soldeCongeService, demandeRepository, clock);

	@Test
	void compteNull_retourneVide() {
		assertThat(service.obtenirParCompte(null)).isEmpty();
		verifyNoInteractions(collaborateurRepository, soldeCongeService, demandeRepository);
	}

	@Test
	void compteInconnu_retourneVide() {
		UUID compteId = UUID.randomUUID();
		when(collaborateurRepository.findAvecUniteByCompteUtilisateurId(compteId)).thenReturn(Optional.empty());

		assertThat(service.obtenirParCompte(compteId)).isEmpty();
		verifyNoInteractions(soldeCongeService, demandeRepository);
	}

	@Test
	void nominal_agregeFicheSoldesEtDemandes() {
		UUID compteId = UUID.randomUUID();
		UUID collabId = UUID.randomUUID();

		UniteOrganisation unite = new UniteOrganisation();
		unite.setLibelle("Direction Technique");

		Collaborateur c = new Collaborateur();
		c.setId(collabId);
		c.setPrenom("Sami");
		c.setNom("Trabelsi");
		c.setMatricule("MAT-101");
		c.setPosteLibelle("Développeur Senior");
		c.setUnite(unite);

		DemandeAdministrativeRh demande = new DemandeAdministrativeRh();
		demande.setNumero("CONG-2026-0012");
		demande.setTypeDemande(TypeDemandeAdministrativeRh.CONGE);
		demande.setStatut(StatutDemandeAdministrativeRh.EN_VALIDATION_RRH);
		demande.setPeriodeDebut(LocalDate.of(2026, 12, 20));
		demande.setPeriodeFin(LocalDate.of(2026, 12, 24));

		when(collaborateurRepository.findAvecUniteByCompteUtilisateurId(compteId)).thenReturn(Optional.of(c));
		when(soldeCongeService.acquis(collabId)).thenReturn(new BigDecimal("18.0"));
		when(soldeCongeService.reserve(collabId)).thenReturn(new BigDecimal("3.0"));
		when(demandeRepository.findTop5ByDemandeurIdOrderByCreeLeDesc(collabId)).thenReturn(List.of(demande));
		when(demandeRepository.countByDemandeurIdAndStatutIn(collabId, SyntheseAssistantService.STATUTS_EN_ATTENTE))
				.thenReturn(2L);

		Optional<SyntheseAssistantDto> resultat = service.obtenirParCompte(compteId);
		assertThat(resultat).isPresent();
		SyntheseAssistantDto dto = resultat.get();
		assertThat(dto.collaborateurId()).isEqualTo(collabId);
		assertThat(dto.nomComplet()).isEqualTo("Sami Trabelsi");
		assertThat(dto.matricule()).isEqualTo("MAT-101");
		assertThat(dto.poste()).isEqualTo("Développeur Senior");
		assertThat(dto.uniteNom()).isEqualTo("Direction Technique");
		assertThat(dto.soldes()).hasSize(1);
		assertThat(dto.soldes().get(0).typeConge()).isEqualTo("ANNUEL");
		assertThat(dto.soldes().get(0).soldeActuel()).isEqualByComparingTo("15.0");
		assertThat(dto.soldes().get(0).annee()).isEqualTo(2026);
		assertThat(dto.demandesRecentes()).hasSize(1);
		assertThat(dto.demandesRecentes().get(0).numero()).isEqualTo("CONG-2026-0012");
		assertThat(dto.demandesRecentes().get(0).type()).isEqualTo("CONGE");
		assertThat(dto.demandesRecentes().get(0).statut()).isEqualTo("EN_VALIDATION_RRH");
		assertThat(dto.nbDemandesEnAttente()).isEqualTo(2L);
	}
}
