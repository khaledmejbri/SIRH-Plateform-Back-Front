import { apiFetch, clearToken } from './auth';
import { statutHttp, type PersonneResume } from './detailApi';
export { statutHttp };
import type {
  DemandeHeuresSup,
  HeuresComptees,
  CreationHeuresSupRequest,
  UrgenceHeuresSupRequest,
} from './heuresSupApi';
import type { SignalVigilance } from './presenceApi';
import type {
  DemandeAdministrative,
  DemandeAdministrativeHistorique,
  DemandeAdministrativeSuivi,
  Organigramme,
} from './rhClient';
import { parseJson } from './rhClient';

/**
 * Client API unifié du Portail Web RO (`D-P34`, `D-P35`).
 * Toutes les requêtes passent par `apiFetch` (gateway) sans URL de service en dur.
 */

export class EquipePortailApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly code?: string,
  ) {
    super(message);
    this.name = 'EquipePortailApiError';
  }
}

async function lireJson<T>(res: Response): Promise<T> {
  if (res.status === 401) {
    clearToken();
    window.location.href = '/login';
    throw new EquipePortailApiError('Session expirée', 401);
  }
  if (!res.ok) {
    const corps = await parseJson<{
      erreur?: string;
      message?: string;
      code?: string;
    }>(res).catch((): { erreur?: string; message?: string; code?: string } => ({}));
    throw new EquipePortailApiError(
      corps.erreur ?? corps.message ?? (res.statusText || 'Erreur serveur'),
      res.status,
      corps.code,
    );
  }
  if (res.status === 204 || res.status === 201) {
    const text = await res.text();
    if (!text) return undefined as T;
    return JSON.parse(text) as T;
  }
  return parseJson<T>(res);
}

async function appeler<T>(chemin: string, init?: RequestInit): Promise<T> {
  let res: Response;
  try {
    res = await apiFetch(chemin, init);
  } catch {
    throw new EquipePortailApiError('Le serveur ne répond pas.', 0);
  }
  return lireJson<T>(res);
}

function jsonInit(method: string, body?: unknown): RequestInit {
  if (body === undefined) return { method };
  return {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  };
}

export function messageEquipeErreur(err: unknown, fallback = 'Une erreur est survenue.'): string {
  if (err instanceof EquipePortailApiError) return err.message;
  if (err instanceof Error && err.message) return err.message;
  return fallback;
}

/* ─── Types Référentiel & Équipe D-H03 ──────────────────────────────────── */

export type PersonneResumeDto = PersonneResume;

export type FicheAnnuaireDto = {
  collaborateur_id: string;
  nom_complet: string;
  poste_libelle?: string | null;
  intitule_role?: string | null;
  unite_id?: string | null;
  unite_libelle?: string | null;
  responsable?: {
    collaborateur_id: string;
    nom_complet: string;
  } | null;
  courriel_professionnel?: string | null;
};

export type DemandeEquipeResume = {
  identifiant: string;
  numero?: string | null;
  type_demande: string;
  type_libelle?: string | null;
  statut: string;
  statut_libelle?: string | null;
  periode_debut?: string | null;
  periode_fin?: string | null;
  cree_le: string;
};

export type FicheEquipeDto = {
  annuaire: FicheAnnuaireDto;
  demandes: DemandeEquipeResume[];
};

export type PageContrat<T> = {
  contenu: T[];
  total_elements: number;
  total_pages: number;
  page: number;
  taille: number;
};

export type DemandeAdministrativeDto = DemandeAdministrative & {
  valideur_attendu_identifiant?: string | null;
  valideur_attendu_nom_complet?: string | null;
  type_conge_libelle?: string | null;
  jours_decomptes?: number | null;
  motif_refus?: string | null;
  motif_annulation?: string | null;
  type_libelle?: string | null;
  statut_libelle?: string | null;
  workflow_mode?: string | null;
  workflow_instance_id?: string | null;
  etape_courante_libelle?: string | null;
};

export type DemandeSuiviDto = DemandeAdministrativeSuivi;
export type DemandeHistoriqueItemDto = DemandeAdministrativeHistorique;

/* ─── Types Présence, Pointages & Heures sup ────────────────────────────── */

export type PointageEquipeItemDto = {
  id: string;
  collaborateur_id: string;
  collaborateur_nom: string;
  collaborateur_matricule?: string | null;
  type: 'ENTREE' | 'SORTIE' | string;
  type_libelle?: string | null;
  statut: string;
  statut_libelle?: string | null;
  server_ts: string;
  journee: string;
  site_id?: string | null;
  site_code?: string | null;
  site_libelle?: string | null;
  manuel: boolean;
  motif_rejet?: string | null;
};

export type PointagesEquipePageDto = {
  elements: PointageEquipeItemDto[];
  page: number;
  size: number;
  total_elements: number;
  total_pages: number;
  du: string;
  au: string;
  effectif_equipe: number;
};

export type SynthesePresenceDto = {
  collaborateur_id: string;
  collaborateur_nom: string;
  collaborateur_matricule?: string | null;
  du: string;
  au: string;
  journees_pointees: number;
  temps_total_minutes: number;
  retards_nombre: number;
  retards_cumul_minutes: number;
  journees_incompletes: number;
  journees_en_cours: number;
  pointages_manuels_valides: number;
  pointages_manuels_en_attente: number;
  heures_sup_minutes: number;
};

export type PointageJourneeDto = {
  id: string;
  type: 'ENTREE' | 'SORTIE' | string;
  type_libelle?: string | null;
  statut: string;
  statut_libelle?: string | null;
  server_ts: string;
  manuel: boolean;
  motif_rejet?: string | null;
  eligible_pointage_manuel?: boolean;
  manuel_possible?: boolean | null;
  manuel_impossible_motif?: string | null;
};

export type JourneePresenceDto = {
  journee: string;
  site_id?: string | null;
  site_libelle?: string | null;
  temps_minutes: number;
  retard_minutes: number | null;
  etat?: 'COMPLET' | 'INCOMPLET' | 'EN_COURS' | string | null;
  etat_libelle?: string | null;
  pointages: PointageJourneeDto[];
};

export type DemandeManuelleDto = {
  id: string;
  numero?: string | null;
  statut: string;
  statut_libelle?: string | null;
  type: 'ENTREE' | 'SORTIE' | string;
  heure_declaree: string;
  justification: string;
  collaborateur_id: string;
  collaborateur_nom: string;
  collaborateur_matricule?: string | null;
  site_id?: string | null;
  pointage_rejete_id?: string | null;
  motif_rejet_initial?: string | null;
  valideur_nom?: string | null;
  validation_par_rh?: boolean;
  decide_par?: string | null;
  decide_le?: string | null;
  motif_refus?: string | null;
  pointage_id?: string | null;
  cree_le?: string | null;
  manuels_du_mois?: number | null;
  alerte_seuil?: boolean | null;
  refus_statut?: string | null;
  refus_statut_libelle?: string | null;
  distance_metres?: number | null;
  precision_metres?: number | null;
  rayon_metres?: number | null;
  mode_qr?: string | null;
  mode_qr_libelle?: string | null;
  delai_demande_minutes?: number | null;
  echeance?: string | null;
  delai_decision_minutes?: number | null;
  plafond_metres?: number | null;
  reprise?: boolean | null;
  avec_signal?: boolean | null;
  signaux?: SignalVigilance[] | null;
  seuil_mois?: number | null;
  refus_du_jour?: number | null;
  commentaire_valideur?: string | null;
  workflow_mode?: string | null;
  workflow_instance_id?: string | null;
  etape_courante_libelle?: string | null;
  echeance_le?: string | null;
};

export type DemandeManuelleDetailDto = DemandeManuelleDto & {
  site_libelle?: string | null;
  unite_libelle?: string | null;
  valideur?: {
    collaborateur_id: string;
    nom_complet: string;
    matricule?: string | null;
  } | null;
  pointage_rejete?: {
    statut: string;
    statut_libelle?: string | null;
    motif_rejet?: string | null;
    distance_metres?: number | null;
    server_ts?: string | null;
  } | null;
};

export type PresenceEquipeDto = {
  collaborateur: {
    collaborateur_id: string;
    nom_complet: string;
    matricule?: string | null;
  };
  synthese: SynthesePresenceDto;
  journees: JourneePresenceDto[];
  pointages_manuels: DemandeManuelleDto[];
};

export type BeneficiairePossibleDto = {
  collaborateur_id: string;
  matricule: string | null;
  nom: string;
};

/* ─── Types Évaluations Mobile / Manager (camelCase) ────────────────────── */

export type SkillLevel = 'DEBUTANT' | 'SUPERVISE' | 'AUTONOME' | 'AVANCE' | 'EXPERT';

export type EvaluationMobileItem = {
  identifiant: string;
  campaignNom: string;
  statut: string;
  collaborateurIdentifiant: string;
  collaborateurNom: string;
  collaborateurPoste?: string | null;
  superieurIdentifiant: string;
  superieurNom?: string | null;
  etapeActuelle: string;
  scoreSur20?: number | null;
  familleMetierCode?: string | null;
  familleMetierLibelle?: string | null;
  niveauSeniorite?: string | null;
  niveauSenioriteLibelle?: string | null;
  niveauLibelle?: string | null;
  validationCollaborateurLe?: string | null;
  validationSuperieurLe?: string | null;
  creeLe?: string | null;
};

export type EvaluationDetailQuestion = {
  questionId: string;
  libelle: string;
  section?: string | null;
  type: string;
  reponseCollaborateur?: string | null;
  noteCollaborateur?: number | null;
  reponseResponsable?: string | null;
  noteResponsable?: number | null;
  commentaireResponsable?: string | null;
};

export type EvaluationDetailMobileDto = {
  identifiant: string;
  campagneNom: string;
  collaborateurNom: string;
  collaborateurMatricule?: string | null;
  collaborateurPoste?: string | null;
  superieurNom?: string | null;
  statut: string;
  etapeActuelle: string;
  familleMetierLibelle?: string | null;
  niveauSenioriteLibelle?: string | null;
  monRole: string;
  messageAttente?: string | null;
  scoreSur20?: number | null;
  scores?: {
    moyenneCollaborateur?: number | null;
    moyenneResponsable?: number | null;
    appreciation?: string | null;
    appreciationLibelle?: string | null;
  } | null;
  questionsGenerales: EvaluationDetailQuestion[];
  competencesTechniques: EvaluationDetailQuestion[];
  validationCollaborateurLe?: string | null;
  validationSuperieurLe?: string | null;
  creeLe?: string | null;
};

export type QuestionGeneraleMobileDto = {
  identifiant: string;
  libelle: string;
  description?: string | null;
  type: string;
  typeQuestion?: string | null;
  obligatoire: boolean;
  ordre: number;
  optionsReponses?: string[] | null;
  valeurMinimale?: number | null;
  valeurMaximale?: number | null;
  sectionCode?: string | null;
  sectionLibelle?: string | null;
  poids?: number | null;
  labelsEchelle?: string[] | null;
};

export type EtatValidationManagerDto = {
  evaluationId: string;
  dejaValidee: boolean;
  collaborateurAValide: boolean;
  avecCompetencesTechniques: boolean;
  competencesManquantes: Array<{ questionId: string; libelle: string }>;
  nbCompetencesManquantes: number;
  peutValider: boolean;
};

/* ─── Fonctions API ─────────────────────────────────────────────────────── */

const enc = encodeURIComponent;

export function getMonEquipe(): Promise<PersonneResumeDto[]> {
  return appeler<PersonneResumeDto[]>('/api/referentiel/v1/collaborateurs/moi/equipe');
}

export function getFicheEquipe(id: string): Promise<FicheEquipeDto> {
  return appeler<FicheEquipeDto>(`/api/referentiel/v1/collaborateurs/moi/equipe/${enc(id)}`);
}

export function getDemandesEquipe(params: {
  collaborateurId?: string;
  statut?: string;
  typeDemande?: string;
  du?: string;
  au?: string;
  page?: number;
  size?: number;
} = {}): Promise<PageContrat<DemandeAdministrativeDto>> {
  const q = new URLSearchParams();
  if (params.collaborateurId) q.set('collaborateurId', params.collaborateurId);
  if (params.statut) q.set('statut', params.statut);
  if (params.typeDemande) q.set('typeDemande', params.typeDemande);
  if (params.du) q.set('du', params.du);
  if (params.au) q.set('au', params.au);
  q.set('page', String(params.page ?? 0));
  q.set('size', String(params.size ?? 20));
  return appeler<PageContrat<DemandeAdministrativeDto>>(`/api/rh/v1/demandes-administratives/equipe?${q}`);
}

export function getDemandesEnAttenteRo(): Promise<DemandeAdministrativeDto[]> {
  return appeler<DemandeAdministrativeDto[]>('/api/rh/v1/demandes-administratives/en-attente-ro');
}

export function getDemandeDetail(id: string): Promise<DemandeAdministrativeDto> {
  return appeler<DemandeAdministrativeDto>(`/api/rh/v1/demandes-administratives/${enc(id)}`);
}

export function getDemandeSuivi(id: string): Promise<DemandeSuiviDto> {
  return appeler<DemandeSuiviDto>(`/api/rh/v1/demandes-administratives/${enc(id)}/suivi`);
}

export function getDemandeHistorique(id: string): Promise<DemandeHistoriqueItemDto[]> {
  return appeler<DemandeHistoriqueItemDto[]>(`/api/rh/v1/demandes-administratives/${enc(id)}/historique`);
}

export function validerDemandeSuperieur(id: string): Promise<DemandeAdministrativeDto> {
  return appeler<DemandeAdministrativeDto>(
    `/api/rh/v1/demandes-administratives/${enc(id)}/valider-superieur`,
    jsonInit('POST'),
  );
}

export function refuserDemandeSuperieur(id: string, motif_refus: string): Promise<DemandeAdministrativeDto> {
  return appeler<DemandeAdministrativeDto>(
    `/api/rh/v1/demandes-administratives/${enc(id)}/refuser-superieur`,
    jsonInit('POST', { motif_refus }),
  );
}

export function getPointagesEquipe(params: {
  du?: string;
  au?: string;
  q?: string;
  collaborateur_id?: string;
  site_id?: string;
  page?: number;
  size?: number;
} = {}): Promise<PointagesEquipePageDto> {
  const q = new URLSearchParams();
  if (params.du) q.set('du', params.du);
  if (params.au) q.set('au', params.au);
  if (params.q?.trim()) q.set('q', params.q.trim());
  if (params.collaborateur_id) q.set('collaborateur_id', params.collaborateur_id);
  if (params.site_id) q.set('site_id', params.site_id);
  q.set('page', String(params.page ?? 0));
  q.set('size', String(params.size ?? 20));
  return appeler<PointagesEquipePageDto>(`/api/rh/v1/mobile/presence/equipe/pointages?${q}`);
}

export function getPresenceMembreEquipe(
  id: string,
  du?: string,
  au?: string,
): Promise<PresenceEquipeDto> {
  const q = new URLSearchParams();
  if (du) q.set('du', du);
  if (au) q.set('au', au);
  const qs = q.toString();
  return appeler<PresenceEquipeDto>(
    `/api/rh/v1/mobile/presence/equipe/${enc(id)}${qs ? `?${qs}` : ''}`,
  );
}

export function getDemandesManuellesAValider(): Promise<DemandeManuelleDto[]> {
  return appeler<DemandeManuelleDto[]>('/api/rh/v1/mobile/presence/demandes-manuelles/a-valider');
}

export function getDemandeManuelleDetailRo(id: string): Promise<DemandeManuelleDetailDto> {
  return appeler<DemandeManuelleDetailDto>(`/api/rh/v1/mobile/presence/demandes-manuelles/${enc(id)}`);
}

export function validerDemandeManuelleRo(
  id: string,
  commentaire?: string,
): Promise<DemandeManuelleDto> {
  return appeler<DemandeManuelleDto>(
    `/api/rh/v1/mobile/presence/demandes-manuelles/${enc(id)}/valider`,
    jsonInit('POST', commentaire !== undefined ? { commentaire } : {}),
  );
}

export function refuserDemandeManuelleRo(
  id: string,
  motif: string,
): Promise<DemandeManuelleDto> {
  return appeler<DemandeManuelleDto>(
    `/api/rh/v1/mobile/presence/demandes-manuelles/${enc(id)}/refuser`,
    jsonInit('POST', { motif }),
  );
}

export function getHeuresSupBeneficiairesPossibles(): Promise<BeneficiairePossibleDto[]> {
  return appeler<BeneficiairePossibleDto[]>(
    '/api/rh/v1/mobile/presence/heures-sup/beneficiaires-possibles',
  );
}

export function getMesDemandesHeuresSup(statut?: string): Promise<DemandeHeuresSup[]> {
  const q = new URLSearchParams();
  if (statut) q.set('statut', statut);
  const qs = q.toString();
  return appeler<DemandeHeuresSup[]>(
    `/api/rh/v1/mobile/presence/heures-sup/demandes/moi${qs ? `?${qs}` : ''}`,
  );
}

export function getMesHeuresSupComptees(params: {
  du?: string;
  au?: string;
  demande_id?: string;
} = {}): Promise<HeuresComptees[]> {
  const q = new URLSearchParams();
  if (params.du) q.set('du', params.du);
  if (params.au) q.set('au', params.au);
  if (params.demande_id) q.set('demande_id', params.demande_id);
  const qs = q.toString();
  return appeler<HeuresComptees[]>(
    `/api/rh/v1/mobile/presence/heures-sup/demandes/moi/comptees${qs ? `?${qs}` : ''}`,
  );
}

export function creerDemandeHeuresSupRo(req: CreationHeuresSupRequest): Promise<DemandeHeuresSup> {
  return appeler<DemandeHeuresSup>(
    '/api/rh/v1/mobile/presence/heures-sup/demandes',
    jsonInit('POST', req),
  );
}

export function creerUrgenceHeuresSupRo(req: UrgenceHeuresSupRequest): Promise<DemandeHeuresSup> {
  return appeler<DemandeHeuresSup>(
    '/api/rh/v1/mobile/presence/heures-sup/urgences',
    jsonInit('POST', req),
  );
}

export function annulerDemandeHeuresSupRo(id: string): Promise<DemandeHeuresSup> {
  return appeler<DemandeHeuresSup>(
    `/api/rh/v1/mobile/presence/heures-sup/demandes/${enc(id)}/annuler`,
    jsonInit('POST'),
  );
}

export function getEvaluationsManager(): Promise<EvaluationMobileItem[]> {
  return appeler<EvaluationMobileItem[]>('/api/rh/v1/mobile/evaluations/manager/pending');
}

export function getEvaluationDetailMobile(id: string): Promise<EvaluationDetailMobileDto> {
  return appeler<EvaluationDetailMobileDto>(`/api/rh/v1/mobile/evaluations/${enc(id)}/detail`);
}

export function getEvaluationQuestionsGenerales(id: string): Promise<QuestionGeneraleMobileDto[]> {
  return appeler<QuestionGeneraleMobileDto[]>(
    `/api/rh/v1/mobile/evaluations/${enc(id)}/questions/generales`,
  );
}

export function getEvaluationEtatValidationManager(id: string): Promise<EtatValidationManagerDto> {
  return appeler<EtatValidationManagerDto>(
    `/api/rh/v1/mobile/evaluations/${enc(id)}/validate/manager/etat`,
  );
}

export function repondreQuestionGeneraleManager(
  id: string,
  body: { questionId: string; reponse: string; note?: number; commentaire?: string },
): Promise<void> {
  return appeler<void>(
    `/api/rh/v1/mobile/evaluations/${enc(id)}/manager/reponses/generales`,
    jsonInit('POST', body),
  );
}

export function repondreCompetenceTechniqueManager(
  id: string,
  body: { questionId: string; niveau: SkillLevel; commentaire?: string },
): Promise<void> {
  return appeler<void>(
    `/api/rh/v1/mobile/evaluations/${enc(id)}/manager/reponses/techniques`,
    jsonInit('POST', body),
  );
}

export function validerEvaluationManager(id: string): Promise<EvaluationMobileItem> {
  return appeler<EvaluationMobileItem>(
    `/api/rh/v1/mobile/evaluations/${enc(id)}/validate/manager`,
    jsonInit('POST'),
  );
}

export function getOrganigrammeActif(): Promise<Organigramme> {
  return appeler<Organigramme>('/api/referentiel/v1/organigramme?inclure_inactifs=false');
}

export function getMonCollaborateur(): Promise<{ identifiant: string; [k: string]: unknown }> {
  return appeler<{ identifiant: string; [k: string]: unknown }>('/api/referentiel/v1/collaborateurs/moi');
}
