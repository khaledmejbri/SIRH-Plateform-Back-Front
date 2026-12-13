package com.hr.referentiel.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.hr.referentiel.domain.ProfilAccesCollaborateur;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

public class CollaborateurCreationRequest {

	@NotBlank(message = "Le matricule est obligatoire")
	@Size(max = 64)
	@JsonProperty("matricule")
	private String matricule;

	@NotBlank(message = "Le prénom est obligatoire")
	@Size(max = 120)
	@JsonProperty("prenom")
	private String prenom;

	@NotBlank(message = "Le nom est obligatoire")
	@Size(max = 120)
	@JsonProperty("nom")
	private String nom;

	@NotBlank(message = "Le courriel professionnel est obligatoire pour créer le compte applicatif")
	@Email(message = "Courriel invalide")
	@Size(max = 255)
	@JsonProperty("courriel_professionnel")
	private String courrielProfessionnel;

	@Size(max = 255)
	@JsonProperty("poste_libelle")
	private String posteLibelle;

	@Size(max = 255)
	@JsonProperty("fonction")
	private String fonction;

	@Size(max = 500)
	@JsonProperty("qualification_affectation")
	private String qualificationAffectation;

	@Size(max = 255)
	@JsonProperty("qualite")
	private String qualite;

	@Size(max = 500)
	@JsonProperty("affectation")
	private String affectation;

	@Size(max = 255)
	@JsonProperty("departement_libelle")
	private String departementLibelle;

	@JsonProperty("date_recrutement")
	private LocalDate dateRecrutement;

	@NotBlank(message = "Le statut est obligatoire")
	@Size(max = 32)
	@JsonProperty("statut")
	private String statut;

	@NotNull(message = "L'unité est obligatoire")
	@JsonProperty("unite_identifiant")
	private UUID uniteIdentifiant;

	@JsonProperty("superieur_identifiant")
	private UUID superieurIdentifiant;

	@JsonProperty("compte_utilisateur_id")
	private UUID compteUtilisateurId;

	/**
	 * Champ historique conservé pour rétrocompatibilité API : facultatif et jamais transmis sur Kafka.
	 * Le compte créé reçoit un lien d'activation par courriel.
	 */
	@Size(max = 128)
	@JsonProperty("mot_de_passe_initial")
	private String motDePasseInitial;

	/**
	 * Catalogue unique : {@code COLLABORATEUR}, {@code RO}, {@code RESPONSABLE}, {@code RH},
	 * {@code DIRECTION}, {@code ADMIN}. Défaut : COLLABORATEUR.
	 */
	@Pattern(regexp = "|COLLABORATEUR|RO|RESPONSABLE|RH|DIRECTION|ADMIN",
			flags = Pattern.Flag.CASE_INSENSITIVE,
			message = ProfilAccesCollaborateur.MESSAGE_INVALIDE)
	@JsonProperty("profil_acces")
	private String profilAcces = "COLLABORATEUR";

	@Size(max = 64)
	@JsonProperty("famille_metier_code")
	private String familleMetierCode;

	@Size(max = 32)
	@JsonProperty("niveau_seniorite")
	private String niveauSeniorite;

	/** Valeurs initiales des champs personnalisés (facultatif) : code du champ -> valeur (annexe A bis, CR). */
	@JsonProperty("champs_personnalises")
	private java.util.Map<String, Object> champsPersonnalises;

	public java.util.Map<String, Object> getChampsPersonnalises() {
		return champsPersonnalises;
	}

	public void setChampsPersonnalises(java.util.Map<String, Object> champsPersonnalises) {
		this.champsPersonnalises = champsPersonnalises;
	}

	public String getMatricule() {
		return matricule;
	}

	public void setMatricule(String matricule) {
		this.matricule = matricule;
	}

	public String getPrenom() {
		return prenom;
	}

	public void setPrenom(String prenom) {
		this.prenom = prenom;
	}

	public String getNom() {
		return nom;
	}

	public void setNom(String nom) {
		this.nom = nom;
	}

	public String getCourrielProfessionnel() {
		return courrielProfessionnel;
	}

	public void setCourrielProfessionnel(String courrielProfessionnel) {
		this.courrielProfessionnel = courrielProfessionnel;
	}

	public String getPosteLibelle() {
		return posteLibelle;
	}

	public void setPosteLibelle(String posteLibelle) {
		this.posteLibelle = posteLibelle;
	}

	public String getFonction() {
		return fonction;
	}

	public void setFonction(String fonction) {
		this.fonction = fonction;
	}

	public String getQualificationAffectation() {
		return qualificationAffectation;
	}

	public void setQualificationAffectation(String qualificationAffectation) {
		this.qualificationAffectation = qualificationAffectation;
	}

	public String getQualite() {
		return qualite;
	}

	public void setQualite(String qualite) {
		this.qualite = qualite;
	}

	public String getAffectation() {
		return affectation;
	}

	public void setAffectation(String affectation) {
		this.affectation = affectation;
	}

	public String getDepartementLibelle() {
		return departementLibelle;
	}

	public void setDepartementLibelle(String departementLibelle) {
		this.departementLibelle = departementLibelle;
	}

	public LocalDate getDateRecrutement() {
		return dateRecrutement;
	}

	public void setDateRecrutement(LocalDate dateRecrutement) {
		this.dateRecrutement = dateRecrutement;
	}

	public String getStatut() {
		return statut;
	}

	public void setStatut(String statut) {
		this.statut = statut;
	}

	public UUID getUniteIdentifiant() {
		return uniteIdentifiant;
	}

	public void setUniteIdentifiant(UUID uniteIdentifiant) {
		this.uniteIdentifiant = uniteIdentifiant;
	}

	public UUID getSuperieurIdentifiant() {
		return superieurIdentifiant;
	}

	public void setSuperieurIdentifiant(UUID superieurIdentifiant) {
		this.superieurIdentifiant = superieurIdentifiant;
	}

	public UUID getCompteUtilisateurId() {
		return compteUtilisateurId;
	}

	public void setCompteUtilisateurId(UUID compteUtilisateurId) {
		this.compteUtilisateurId = compteUtilisateurId;
	}

	public String getMotDePasseInitial() {
		return motDePasseInitial;
	}

	public void setMotDePasseInitial(String motDePasseInitial) {
		this.motDePasseInitial = motDePasseInitial;
	}

	public String getProfilAcces() {
		return profilAcces;
	}

	public void setProfilAcces(String profilAcces) {
		this.profilAcces = profilAcces;
	}

	public String getFamilleMetierCode() {
		return familleMetierCode;
	}

	public void setFamilleMetierCode(String familleMetierCode) {
		this.familleMetierCode = familleMetierCode;
	}

	public String getNiveauSeniorite() {
		return niveauSeniorite;
	}

	public void setNiveauSeniorite(String niveauSeniorite) {
		this.niveauSeniorite = niveauSeniorite;
	}
}
