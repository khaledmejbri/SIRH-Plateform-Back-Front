package com.hr.identiteacces.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ActiverCompteRequest {

	@NotBlank(message = "Le jeton d'activation est obligatoire.")
	private String token;

	@NotBlank(message = "Le nouveau mot de passe est obligatoire.")
	@Size(min = 8, max = 128, message = "Le mot de passe doit contenir entre 8 et 128 caractères.")
	@JsonProperty("nouveau_mot_de_passe")
	private String nouveauMotDePasse;
}
