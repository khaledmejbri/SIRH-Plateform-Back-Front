import { apiFetch, clearToken } from './auth';
import {
  estMoisIsoValide,
  handlePresenceResponse,
  messagePresenceErreur,
  PresenceApiError,
  type PresenceSite,
  type TempsTravailExportFiltres,
  type TempsTravailFiltres,
  type TempsTravailReponse,
} from './presenceApi';
import { parseJson } from './rhClient';

export type ModeCalculRegime = 'HEBDOMADAIRE' | 'FORFAIT_JOURS';

export type JourSemaineRegime = 'LUN' | 'MAR' | 'MER' | 'JEU' | 'VEN' | 'SAM' | 'DIM';

export const JOURS_SEMAINE_ORDRE: ReadonlyArray<{ code: JourSemaineRegime; libelle: string; court: string }> = [
  { code: 'LUN', libelle: 'Lundi', court: 'Lun' },
  { code: 'MAR', libelle: 'Mardi', court: 'Mar' },
  { code: 'MER', libelle: 'Mercredi', court: 'Mer' },
  { code: 'JEU', libelle: 'Jeudi', court: 'Jeu' },
  { code: 'VEN', libelle: 'Vendredi', court: 'Ven' },
  { code: 'SAM', libelle: 'Samedi', court: 'Sam' },
  { code: 'DIM', libelle: 'Dimanche', court: 'Dim' },
];

export type RegimeTravailRequest = {
  code: string;
  libelle: string;
  description?: string | null;
  mode_calcul: ModeCalculRegime;
  heures_hebdomadaires: number | null;
  forfait_jours_mensuel: number | null;
  heures_jour_reference: number;
  plafond_mensuel_heures: number;
  seuil_jour_travaille_heures: number;
  jours_ouvres: JourSemaineRegime[];
  genere_heures_sup: boolean;
  version?: number;
};

export type RegimeTravailResponse = {
  id: string;
  code: string;
  libelle: string;
  description: string | null;
  mode_calcul: ModeCalculRegime;
  heures_hebdomadaires: number | null;
  forfait_jours_mensuel: number | null;
  heures_jour_reference: number;
  plafond_mensuel_heures: number;
  seuil_jour_travaille_heures: number;
  jours_ouvres: JourSemaineRegime[];
  genere_heures_sup: boolean;
  est_defaut: boolean;
  actif: boolean;
  nb_affectations: number;
  version: number;
  cree_le: string;
  modifie_le: string;
};

export type RegimeResume = {
  id: string;
  code: string;
  libelle: string;
  mode_calcul: ModeCalculRegime;
  heures_hebdomadaires: number | null;
  forfait_jours_mensuel: number | null;
  est_defaut?: boolean;
};

export type AffecterRegimeRequest = {
  regime_id: string;
  date_debut: string;
  date_fin: string | null;
  retour_regime_precedent: boolean;
  motif?: string | null;
};

export type AffectationRegimeItem = {
  id: string;
  collaborateur_id: string;
  regime_id: string;
  regime_code: string;
  regime_libelle: string;
  mode_calcul: ModeCalculRegime;
  heures_hebdomadaires: number | null;
  forfait_jours_mensuel: number | null;
  date_debut: string;
  date_fin: string | null;
  motif: string | null;
  cree_le: string;
  cree_par_nom: string | null;
  cree_par_role: string;
  modifiable_par_appelant: boolean;
};

export type HistoriqueRegimeCollaborateurResponse = {
  collaborateur_id: string;
  collaborateur_nom: string | null;
  collaborateur_matricule: string | null;
  regime_actuel: RegimeResume;
  est_regime_defaut: boolean;
  affectations: AffectationRegimeItem[];
};

export type ProchaineAffectationResume = {
  id: string;
  regime_id: string;
  regime_code: string;
  regime_libelle: string;
  date_debut: string;
  date_fin: string | null;
};

export type MembreEquipeRegime = {
  collaborateur_id: string;
  matricule: string | null;
  nom: string | null;
  prenom: string | null;
  nom_complet?: string | null;
  qualification?: string | null;
  affectation?: string | null;
  regime_actuel: RegimeResume;
  est_regime_defaut: boolean;
  prochaine_affectation?: ProchaineAffectationResume | null;
};

export const MESSAGES_REGIME_ERREUR: Record<string, string> = {
  CODE_REGIME_EXISTANT: 'Un régime avec ce code existe déjà.',
  LIBELLE_REGIME_EXISTANT: 'Un régime actif avec ce libellé existe déjà.',
  REGIME_MODE_FIGE: 'Le mode de calcul ne peut plus être modifié car ce régime est déjà utilisé.',
  REGIME_INTROUVABLE: 'Régime de travail introuvable.',
  REGIME_INACTIF: 'Ce régime est archivé et ne peut pas être sélectionné.',
  REGIME_DEFAUT_PROTEGE: 'Impossible d’archiver ou de supprimer le régime par défaut. Désignez d’abord un autre régime par défaut.',
  REGIME_UTILISE: 'Ce régime est référencé par des affectations : archivez-le plutôt que de le supprimer.',
  CONFLIT_VERSION: 'Ce régime a été modifié entre-temps. Rechargez la liste et recommencez.',
  CHEVAUCHEMENT_AFFECTATION: 'Cette période chevauche une affectation existante pour ce collaborateur.',
  DATES_INVALIDES: 'La date de fin doit être postérieure ou égale à la date de début.',
  DATE_HORS_CYCLE_RO: 'Seule la RH peut modifier un régime sur une période mensuelle clôturée.',
  AFFECTATION_INTROUVABLE: 'Affectation de régime introuvable.',
  HORS_PERIMETRE: 'Ce collaborateur est hors de votre périmètre d’équipe.',
  REFERENTIEL_INDISPONIBLE: 'Le référentiel RH est momentanément indisponible, réessayez dans un instant.',
  ACCESS_DENIED: 'Accès refusé — droits insuffisants pour cette action.',
  VALIDATION_ERROR: 'Certaines valeurs saisies sont invalides.',
};

export function messageRegimeErreur(err: unknown, fallback = 'Erreur lors de l’opération'): string {
  if (err instanceof PresenceApiError && err.code && MESSAGES_REGIME_ERREUR[err.code]) {
    return MESSAGES_REGIME_ERREUR[err.code];
  }
  return messagePresenceErreur(err, fallback);
}

/* ─── Catalogue des régimes ─────────────────────────────────────────────── */

export function getRegimesActifs(): Promise<RegimeTravailResponse[]> {
  return apiFetch('/api/rh/v1/presence/regimes-travail').then((r) =>
    handlePresenceResponse<RegimeTravailResponse[]>(r),
  );
}

export function getCatalogueRegimes(): Promise<RegimeTravailResponse[]> {
  return apiFetch('/api/rh/v1/admin/presence/regimes-travail').then((r) =>
    handlePresenceResponse<RegimeTravailResponse[]>(r),
  );
}

export function creerRegimeTravail(req: RegimeTravailRequest): Promise<RegimeTravailResponse> {
  return apiFetch('/api/rh/v1/admin/presence/regimes-travail', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  }).then((r) => handlePresenceResponse<RegimeTravailResponse>(r));
}

export function modifierRegimeTravail(id: string, req: RegimeTravailRequest): Promise<RegimeTravailResponse> {
  return apiFetch(`/api/rh/v1/admin/presence/regimes-travail/${encodeURIComponent(id)}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  }).then((r) => handlePresenceResponse<RegimeTravailResponse>(r));
}

export function definirRegimeDefaut(id: string): Promise<RegimeTravailResponse> {
  return apiFetch(`/api/rh/v1/admin/presence/regimes-travail/${encodeURIComponent(id)}/definir-defaut`, {
    method: 'POST',
  }).then((r) => handlePresenceResponse<RegimeTravailResponse>(r));
}

export function archiverRegimeTravail(id: string): Promise<RegimeTravailResponse> {
  return apiFetch(`/api/rh/v1/admin/presence/regimes-travail/${encodeURIComponent(id)}/archiver`, {
    method: 'POST',
  }).then((r) => handlePresenceResponse<RegimeTravailResponse>(r));
}

export function reactiverRegimeTravail(id: string): Promise<RegimeTravailResponse> {
  return apiFetch(`/api/rh/v1/admin/presence/regimes-travail/${encodeURIComponent(id)}/reactiver`, {
    method: 'POST',
  }).then((r) => handlePresenceResponse<RegimeTravailResponse>(r));
}

export function supprimerRegimeTravail(id: string): Promise<void> {
  return apiFetch(`/api/rh/v1/admin/presence/regimes-travail/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  }).then((r) => handlePresenceResponse<void>(r));
}

/* ─── Affectations par collaborateur ────────────────────────────────────── */

export function getHistoriqueRegimeCollaborateur(
  collaborateurId: string,
): Promise<HistoriqueRegimeCollaborateurResponse> {
  return apiFetch(`/api/rh/v1/presence/collaborateurs/${encodeURIComponent(collaborateurId)}/regimes`).then((r) =>
    handlePresenceResponse<HistoriqueRegimeCollaborateurResponse>(r),
  );
}

export function affecterRegimeCollaborateur(
  collaborateurId: string,
  req: AffecterRegimeRequest,
): Promise<AffectationRegimeItem> {
  return apiFetch(`/api/rh/v1/presence/collaborateurs/${encodeURIComponent(collaborateurId)}/regimes`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  }).then((r) => handlePresenceResponse<AffectationRegimeItem>(r));
}

export function supprimerAffectationRegime(affectationId: string): Promise<void> {
  return apiFetch(`/api/rh/v1/presence/affectations-regimes/${encodeURIComponent(affectationId)}`, {
    method: 'DELETE',
  }).then((r) => handlePresenceResponse<void>(r));
}

/* ─── Portail Web RO (/api/rh/v1/presence/equipe/**) ────────────────────── */

export function getEquipeCollaborateurs(): Promise<MembreEquipeRegime[]> {
  return apiFetch('/api/rh/v1/presence/equipe/collaborateurs').then((r) =>
    handlePresenceResponse<MembreEquipeRegime[]>(r),
  );
}

export function getEquipeTempsTravail(
  f: Omit<TempsTravailFiltres, 'uniteId'>,
  page = 0,
  size = 50,
): Promise<TempsTravailReponse> {
  const q = new URLSearchParams();
  q.set('du', f.du);
  q.set('au', f.au);
  if (f.collaborateurId) q.set('collaborateurId', f.collaborateurId);
  if (f.siteId) q.set('siteId', f.siteId);
  if (f.etat) q.set('etat', f.etat);
  q.set('page', String(page));
  q.set('size', String(size));
  return apiFetch(`/api/rh/v1/presence/equipe/temps-travail?${q}`).then((r) =>
    handlePresenceResponse<TempsTravailReponse>(r),
  );
}

function nomFichierDepuisEntete(res: Response, defaut: string): string {
  const cd = res.headers?.get?.('Content-Disposition') ?? '';
  const m = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(cd);
  if (!m) return defaut;
  try {
    return decodeURIComponent(m[1].trim());
  } catch {
    return m[1].trim();
  }
}

export async function exporterEquipeTempsTravailExcel(
  f: TempsTravailExportFiltres & { siteId?: string; etat?: string },
): Promise<void> {
  const mois = (f.mois ?? '').trim();
  if (!estMoisIsoValide(mois)) {
    throw new PresenceApiError('Sélectionnez un mois et une année valides (AAAA-MM).', 400, 'MOIS_INVALIDE');
  }
  const ids = Array.from(new Set((f.collaborateurIds ?? []).map((id) => id.trim()).filter(Boolean)));
  if (ids.length === 0) {
    throw new PresenceApiError('Sélectionnez au moins un collaborateur pour exporter.', 400, 'COLLABORATEURS_REQUIS');
  }

  const q = new URLSearchParams();
  q.set('mois', mois);
  for (const id of ids) q.append('collaborateurIds', id);
  if (f.siteId) q.set('siteId', f.siteId);
  if (f.etat) q.set('etat', f.etat);

  const res = await apiFetch(`/api/rh/v1/presence/equipe/temps-travail/export?${q}`, {
    headers: { Accept: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet, */*' },
  });
  if (res.status === 401) {
    clearToken();
    window.location.href = '/login';
    throw new PresenceApiError('Session expirée', 401);
  }
  if (!res.ok) {
    const body = await parseJson<{ erreur?: string; message?: string; code?: string }>(res).catch(
      () => ({}) as { erreur?: string; message?: string; code?: string },
    );
    throw new PresenceApiError(
      body.erreur ?? body.message ?? (res.statusText || 'Export impossible'),
      res.status,
      body.code,
    );
  }

  const [yyyy, mm] = mois.split('-');
  const nomParDefaut = `pointage-equipe-${mm}-${yyyy}.xlsx`;
  const blob = await res.blob();
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = nomFichierDepuisEntete(res, nomParDefaut);
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

export async function getSitesMobile(): Promise<Pick<PresenceSite, 'id' | 'code' | 'libelle'>[]> {
  const raw = await apiFetch('/api/rh/v1/mobile/presence/sites').then((r) =>
    handlePresenceResponse<unknown>(r),
  );
  const liste = Array.isArray(raw)
    ? raw
    : raw && typeof raw === 'object' && Array.isArray((raw as { contenu?: unknown[] }).contenu)
      ? (raw as { contenu: unknown[] }).contenu
      : raw && typeof raw === 'object' && Array.isArray((raw as { content?: unknown[] }).content)
        ? (raw as { content: unknown[] }).content
        : [];
  return liste.map((s) => {
    const o = s as Record<string, unknown>;
    return {
      id: String(o.id ?? o.identifiant ?? ''),
      code: String(o.code ?? ''),
      libelle: String(o.libelle ?? o.code ?? ''),
    };
  });
}
