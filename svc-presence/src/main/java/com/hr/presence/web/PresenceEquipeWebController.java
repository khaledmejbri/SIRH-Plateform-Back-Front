package com.hr.presence.web;

import com.hr.presence.domain.EtatJourHeuresSup;
import com.hr.presence.dto.RegimeTravailDtos.EquipeCollaborateurDto;
import com.hr.presence.dto.TempsTravailDtos.TempsTravailResponse;
import com.hr.presence.service.PresenceEquipeWebService;
import com.hr.presence.service.TempsTravailExcelService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Endpoints dédiés au Portail Web RO / Responsable d'équipe (D-P33).
 * Strictement restreints au périmètre D-H03 de l'appelant.
 */
@RestController
@RequestMapping("/api/rh/v1/presence/equipe")
@PreAuthorize(PresenceSecurityExpressions.RO_PORTAIL)
public class PresenceEquipeWebController {

	private static final MediaType MEDIA_TYPE_XLSX = MediaType.parseMediaType(
			"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

	private final PresenceEquipeWebService service;

	public PresenceEquipeWebController(PresenceEquipeWebService service) {
		this.service = service;
	}

	@GetMapping("/collaborateurs")
	public List<EquipeCollaborateurDto> listerCollaborateurs() {
		return service.listerEquipe();
	}

	@GetMapping("/temps-travail")
	public TempsTravailResponse consulterTempsTravail(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au,
			@RequestParam(name = "collaborateurId", required = false) UUID collaborateurId,
			@RequestParam(name = "siteId", required = false) UUID siteId,
			@RequestParam(name = "etat", required = false) EtatJourHeuresSup etat,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size) {
		return service.consulterTempsTravail(du, au, collaborateurId, siteId, etat, page, size);
	}

	@GetMapping("/temps-travail/export")
	public ResponseEntity<byte[]> exporterTempsTravail(
			@RequestParam(name = "mois", required = false) String mois,
			@RequestParam(name = "collaborateurIds", required = false) List<UUID> collaborateurIds,
			@RequestParam(name = "siteId", required = false) UUID siteId,
			@RequestParam(name = "etat", required = false) EtatJourHeuresSup etat) {
		YearMonth ym = TempsTravailExcelService.validerMois(mois);
		List<UUID> idsValides = TempsTravailExcelService.validerCollaborateurs(collaborateurIds);
		byte[] xlsx = service.exporterTempsTravail(ym, idsValides, siteId, etat);
		String filename = String.format(Locale.ROOT, "pointage-equipe-%02d-%04d.xlsx",
				ym.getMonthValue(), ym.getYear());
		return ResponseEntity.ok()
				.contentType(MEDIA_TYPE_XLSX)
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
				.body(xlsx);
	}
}
