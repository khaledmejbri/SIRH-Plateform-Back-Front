import { useMemo, useState } from 'react';
import type { PresenceSite } from '../../api/presenceApi';
import type { RegimeTravailResponse } from '../../api/regimesApi';
import type {
  ActionRegleCatalogue,
  ActionsRegleMetier,
  CatalogueWorkflow,
  ConditionWorkflow,
  ErreurDefinition,
  ModeEvaluationRegles,
  NotificationsDynamiquesDefinition,
  PresetRegleCatalogue,
  RegleMetierItem,
  ReglesMetierDefinition,
} from '../../api/workflowApi';
import {
  libelleValeurListeCatalogue,
  resumeCondition,
  type OptionListeCondition,
} from '../../workflow/conditions';
import { libelleNiveauErreur } from '../../workflow/libelles';
import ConstructeurCondition from './ConstructeurCondition';

export const REGLES_METIER_PAR_DEFAUT: ReglesMetierDefinition = {
  mode_evaluation: 'PREMIERE_CORRESPONDANCE',
  regles: [],
  actions_par_defaut: {},
};

const ACTIONS_TEMPS_TRAVAIL_FALLBACK: ReadonlyArray<ActionRegleCatalogue> = [
  {
    code: 'comptabiliser_jour_ferie',
    libelle: 'Comptabiliser les jours fériés (calcul)',
    type: 'BOOLEEN',
    groupe: 'Jours fériés',
    valeurs: null,
    description: 'Indique si les jours fériés sont crédités dans le calcul mensuel du temps de travail.',
  },
  {
    code: 'exporter_jour_ferie_excel',
    libelle: 'Exporter les jours fériés dans Excel (« JF »)',
    type: 'BOOLEEN',
    groupe: 'Jours fériés',
    valeurs: null,
    description: 'Affiche la mention « JF » sur les jours fériés dans la feuille de présence Excel.',
  },
  {
    code: 'valeur_cellule_jf_exclu',
    libelle: 'Cellule Excel si jour férié exclu',
    type: 'LISTE',
    groupe: 'Jours fériés',
    valeurs: ['VIDE', 'ZERO', 'RH', 'A'],
    libelles_valeurs: {
      VIDE: 'Cellule vide',
      ZERO: '« 0 »',
      RH: '« RH » (Repos)',
      A: '« A » (Absence)',
    },
    description: 'Contenu affiché à la place de « JF » lorsque le jour férié n’est pas exporté.',
  },
  {
    code: 'generer_heures_sup',
    libelle: 'Générer les heures supplémentaires',
    type: 'BOOLEEN',
    groupe: 'Calcul & Plafonds',
    valeurs: null,
    description: 'Active ou désactive le calcul automatique des heures supplémentaires.',
  },
  {
    code: 'seuil_jour_travaille_heures',
    libelle: 'Seuil d’un jour travaillé (heures)',
    type: 'DECIMAL',
    groupe: 'Calcul & Plafonds',
    valeurs: null,
    min: 0,
    max: 24,
    pas: 0.25,
    description: 'Nombre minimal d’heures (0 à 24) pour compter une journée comme travaillée.',
  },
  {
    code: 'inclure_dans_export_excel',
    libelle: 'Inclure dans l’export Excel',
    type: 'BOOLEEN',
    groupe: 'Export Excel',
    valeurs: null,
    description: 'Détermine si les collaborateurs concernés apparaissent dans le fichier Excel exporté.',
  },
  {
    code: 'observation_excel',
    libelle: 'Observation ajoutée dans Excel',
    type: 'TEXTE',
    groupe: 'Export Excel',
    valeurs: null,
    max_longueur: 120,
    description: 'Texte court (max. 120 caractères) reporté en observation dans l’export.',
  },
];

export const LIBELLES_CELLULE_JF_EXCLU: Readonly<Record<string, string>> = {
  VIDE: 'Cellule vide',
  ZERO: '« 0 »',
  RH: '« RH » (Repos)',
  A: '« A » (Absence)',
};

export function normaliserReglesMetier(
  valeur: ReglesMetierDefinition | null | undefined,
): ReglesMetierDefinition {
  const mode: ModeEvaluationRegles =
    valeur?.mode_evaluation === 'CUMULATIVE' ? 'CUMULATIVE' : 'PREMIERE_CORRESPONDANCE';
  const regles = Array.isArray(valeur?.regles)
    ? valeur.regles.map((r) => ({
        ...r,
        active: r.active !== false,
        actions: { ...(r.actions ?? {}) },
      }))
    : [];
  return {
    mode_evaluation: mode,
    regles,
    actions_par_defaut: valeur?.actions_par_defaut ? { ...valeur.actions_par_defaut } : {},
  };
}

/** Construit les options dynamiques de liste pour le constructeur de conditions (régimes réels + modes). */
export function construireOptionsDynamiquesRegimes(
  regimes: ReadonlyArray<RegimeTravailResponse>,
): Record<string, OptionListeCondition[]> {
  return {
    regime_code: regimes.map((r) => ({ code: r.code, libelle: r.libelle })),
    regime_mode: [
      { code: 'HEBDOMADAIRE', libelle: 'Hebdomadaire' },
      { code: 'FORFAIT_JOURS', libelle: 'Forfait jours' },
    ],
  };
}

/** Construit les options dynamiques de tous les domaines (régimes, sites, types de lieu/QR/pointage). */
export function construireOptionsDynamiques(params: {
  regimes?: ReadonlyArray<RegimeTravailResponse>;
  sites?: ReadonlyArray<PresenceSite>;
}): Record<string, OptionListeCondition[]> {
  const regimes = params.regimes ?? [];
  const sites = (params.sites ?? []).filter((s) => s.actif);
  return {
    ...construireOptionsDynamiquesRegimes(regimes),
    site_id: sites.map((s) => ({ code: s.id, libelle: s.libelle })),
    site_type_lieu: [
      { code: 'EXTERIEUR', libelle: 'Extérieur (chantier)' },
      { code: 'INTERIEUR', libelle: 'Intérieur (siège, bureaux)' },
    ],
    site_mode_qr: [
      { code: 'PAPIER', libelle: 'QR papier' },
      { code: 'ECRAN', libelle: 'Borne écran' },
    ],
    type_pointage: [
      { code: 'ENTREE', libelle: 'Entrée' },
      { code: 'SORTIE', libelle: 'Sortie' },
      { code: 'DEBUT_PAUSE', libelle: 'Début pause' },
      { code: 'FIN_PAUSE', libelle: 'Fin pause' },
    ],
  };
}

/**
 * Convertit un libellé français en code technique majuscules conforme (A-Z, 0-9, _, max 40 car., commence par une lettre).
 */
export function genererCodeRegle(
  libelle: string,
  codesExistants: ReadonlyArray<string> = [],
  fallback = 'REGLE',
): string {
  const normalise = libelle
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toUpperCase()
    .replace(/[^A-Z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '');
  const prefixe = /^[0-9]/.test(normalise) ? `R_${normalise}` : normalise;
  const base = prefixe.slice(0, 34);
  const racine = base.length >= 2 ? base : fallback;
  const pris = new Set(codesExistants.map((c) => c.toUpperCase()));
  if (!pris.has(racine)) return racine;
  let n = 2;
  while (pris.has(`${racine}_${n}`.slice(0, 40))) n += 1;
  return `${racine}_${n}`.slice(0, 40);
}

/** Construit le modèle prêt à l'emploi « Jours fériés uniquement pour le forfait 26 jours ». */
export function construireModeleJoursFeriesForfait26j(
  regimes: ReadonlyArray<RegimeTravailResponse>,
): ReglesMetierDefinition {
  const codes26j = regimes
    .filter((r) => r.mode_calcul === 'FORFAIT_JOURS' && r.forfait_jours_mensuel === 26)
    .map((r) => r.code);
  const codesForfait = regimes
    .filter((r) => r.mode_calcul === 'FORFAIT_JOURS')
    .map((r) => r.code);
  const codesCibles = codes26j.length > 0 ? codes26j : codesForfait.length > 0 ? codesForfait : ['CADRE_26J'];

  return {
    mode_evaluation: 'PREMIERE_CORRESPONDANCE',
    regles: [
      {
        code: 'JF_FORFAIT_26J',
        libelle: 'Jours fériés pour le forfait 26 jours',
        description: 'Comptabilise et exporte les jours fériés uniquement pour les collaborateurs au forfait 26 jours.',
        active: true,
        condition: {
          champ: 'regime_code',
          op: 'dans',
          valeur: codesCibles,
        },
        actions: {
          comptabiliser_jour_ferie: true,
          exporter_jour_ferie_excel: true,
        },
      },
    ],
    actions_par_defaut: {
      comptabiliser_jour_ferie: false,
      exporter_jour_ferie_excel: false,
      valeur_cellule_jf_exclu: 'VIDE',
    },
  };
}

/**
 * Migration transparente d'une ancienne configuration `POINTAGE` (`notifications_dynamiques`)
 * vers une définition générique `regles_metier` éditable et simulable dans le moteur R1.
 */
export function migrerNotificationsVersReglesPointage(
  nd: NotificationsDynamiquesDefinition,
): ReglesMetierDefinition {
  const typesNotifies = Array.isArray(nd.types_pointage) ? [...nd.types_pointage] : [];
  const canal = nd.canal === 'BOTH' ? 'BOTH' : 'WEBSOCKET';

  if (!nd.notifier_ro) {
    return {
      mode_evaluation: 'PREMIERE_CORRESPONDANCE',
      regles: [],
      actions_par_defaut: {
        notifier_ro: false,
        ...(typesNotifies.length > 0 ? { notifier_types_pointage: typesNotifies } : {}),
        canal_notification: canal,
      },
    };
  }

  const clauses: ConditionWorkflow[] = [];
  if (typesNotifies.length > 0) {
    clauses.push({
      champ: 'type_pointage',
      op: 'dans',
      valeur: typesNotifies,
    });
  }
  const restreintSites =
    nd.portee_sites === 'SITES_SELECTIONNES' && Array.isArray(nd.site_ids) && nd.site_ids.length > 0;
  if (restreintSites) {
    clauses.push({
      champ: 'site_id',
      op: 'dans',
      valeur: [...nd.site_ids],
    });
  }

  const condition: ConditionWorkflow | null =
    clauses.length === 0 ? null : clauses.length === 1 ? clauses[0] : { et: clauses };

  return {
    mode_evaluation: 'PREMIERE_CORRESPONDANCE',
    regles: [
      {
        code: 'LEGACY_NOTIF_RO',
        libelle: restreintSites
          ? 'Notifier le responsable sur les sites sélectionnés'
          : 'Notifier le responsable sur toute la société',
        description: 'Règle migrée depuis l’ancien panneau de notifications de pointage.',
        active: true,
        condition,
        actions: {
          notifier_ro: true,
          ...(typesNotifies.length > 0 ? { notifier_types_pointage: typesNotifies } : {}),
          canal_notification: canal,
        },
      },
    ],
    actions_par_defaut: {
      notifier_ro: false,
    },
  };
}

/** Libellé lisible d'une valeur d'action en utilisant `libelles_valeurs` du catalogue puis les traductions connues. */
export function formaterValeurAction(act: ActionRegleCatalogue, valeur: unknown): string {
  if (valeur === undefined || valeur === null || valeur === '') return 'Hériter du défaut';
  if (typeof valeur === 'boolean') return valeur ? 'Oui' : 'Non';
  if (Array.isArray(valeur)) {
    if (valeur.length === 0) return 'Aucune valeur';
    return valeur
      .map((item) => {
        const s = String(item);
        return act.libelles_valeurs?.[s] ?? libelleValeurListeCatalogue(s);
      })
      .join(', ');
  }
  if (typeof valeur === 'number') {
    return valeur.toLocaleString('fr-FR', { maximumFractionDigits: 2 });
  }
  const str = String(valeur);
  if (act.libelles_valeurs?.[str]) return act.libelles_valeurs[str];
  if (act.code === 'valeur_cellule_jf_exclu' && LIBELLES_CELLULE_JF_EXCLU[str]) {
    return LIBELLES_CELLULE_JF_EXCLU[str];
  }
  return libelleValeurListeCatalogue(str);
}

/** Génère un résumé en français naturel d'une règle (`SI … → ALORS …`). */
export function resumerRegleEnFrancais(
  regle: RegleMetierItem,
  catalogue: CatalogueWorkflow,
  objetType: string,
  actionsCatalogue: ReadonlyArray<ActionRegleCatalogue>,
  libellesOptions?: Readonly<Record<string, string>>,
): string {
  const si = regle.condition
    ? resumeCondition(regle.condition, catalogue, libellesOptions, objetType)
    : 'Pour toute situation';
  const parties: string[] = [];
  for (const act of actionsCatalogue) {
    const val = regle.actions?.[act.code];
    if (val === undefined || val === null || val === '') continue;
    parties.push(`${act.libelle} : ${formaterValeurAction(act, val)}`);
  }
  const alors = parties.length > 0 ? parties.join(' · ') : 'aucune action spécifique (hérite du défaut)';
  return `${si} → ${alors}`;
}

/** Extrait l'index d'une règle depuis un chemin d'erreur serveur (`regles_metier.regles[i]...`). */
export function indexRegleDepuisChemin(chemin: string | null | undefined): number | null {
  if (!chemin) return null;
  const m = /^regles_metier\.regles\[(\d+)\]/.exec(chemin.trim());
  if (!m) return null;
  const idx = Number(m[1]);
  return Number.isInteger(idx) ? idx : null;
}

/** Déplace une règle vers le haut (-1) ou vers le bas (+1) sans muter le tableau d'origine. */
export function deplacerRegleDansListe(
  regles: ReadonlyArray<RegleMetierItem>,
  idx: number,
  delta: -1 | 1,
): RegleMetierItem[] {
  const cible = idx + delta;
  if (idx < 0 || idx >= regles.length || cible < 0 || cible >= regles.length) {
    return [...regles];
  }
  const next = [...regles];
  const [item] = next.splice(idx, 1);
  next.splice(cible, 0, item);
  return next;
}

/** Duplique une règle juste après elle avec un code unique. */
export function dupliquerRegleDansListe(
  regles: ReadonlyArray<RegleMetierItem>,
  idx: number,
): RegleMetierItem[] {
  if (idx < 0 || idx >= regles.length) return [...regles];
  const source = regles[idx];
  const codesExistants = regles.map((r) => r.code);
  const libelle = `${source.libelle} (copie)`.slice(0, 80);
  const copie: RegleMetierItem = {
    ...source,
    code: genererCodeRegle(source.code, codesExistants, 'COPIE'),
    libelle,
    condition: source.condition
      ? (JSON.parse(JSON.stringify(source.condition)) as RegleMetierItem['condition'])
      : null,
    actions: { ...(source.actions ?? {}) },
  };
  const next = [...regles];
  next.splice(idx + 1, 0, copie);
  return next;
}

/** Supprime la règle à l'index indiqué sans muter le tableau d'origine. */
export function supprimerRegleDansListe(
  regles: ReadonlyArray<RegleMetierItem>,
  idx: number,
): RegleMetierItem[] {
  return regles.filter((_, i) => i !== idx);
}

function nettoyerActions(actions: ActionsRegleMetier): ActionsRegleMetier {
  const copie: ActionsRegleMetier = {};
  for (const [k, v] of Object.entries(actions)) {
    if (v === undefined || v === null || v === '') continue;
    if (Array.isArray(v) && v.length === 0) continue;
    copie[k] = v;
  }
  return copie;
}

function ErreursListe({ erreurs }: { erreurs: ErreurDefinition[] }) {
  if (erreurs.length === 0) return null;
  return (
    <ul className="small field-error" role="alert" style={{ margin: '6px 0 0 18px', padding: 0 }}>
      {erreurs.map((e, i) => (
        <li key={`${e.code}-${i}`}>
          {e.niveau === 'AVERTISSEMENT' ? `${libelleNiveauErreur(e.niveau)} : ` : ''}
          {e.message}
        </li>
      ))}
    </ul>
  );
}

function libelleOptionAction(act: ActionRegleCatalogue, code: string): string {
  if (act.libelles_valeurs?.[code]) return act.libelles_valeurs[code];
  if (act.code === 'valeur_cellule_jf_exclu' && LIBELLES_CELLULE_JF_EXCLU[code]) {
    return LIBELLES_CELLULE_JF_EXCLU[code];
  }
  return libelleValeurListeCatalogue(code);
}

type PropsActions = {
  idPrefix: string;
  actions: ActionsRegleMetier;
  catalogueActions: ReadonlyArray<ActionRegleCatalogue>;
  libelleNeutre: string;
  disabled?: boolean;
  onChange: (maj: ActionsRegleMetier) => void;
};

function ChampAction({
  act,
  idPrefix,
  val,
  libelleNeutre,
  disabled,
  onMaj,
}: {
  act: ActionRegleCatalogue;
  idPrefix: string;
  val: unknown;
  libelleNeutre: string;
  disabled?: boolean;
  onMaj: (valeur: unknown) => void;
}) {
  const inputId = `${idPrefix}-${act.code}`;

  if (act.type === 'BOOLEEN') {
    const selVal = val === true ? 'true' : val === false ? 'false' : '';
    return (
      <div>
        <label className="field-label" htmlFor={inputId}>
          {act.libelle}
        </label>
        <select
          id={inputId}
          className="field-input"
          disabled={disabled}
          value={selVal}
          onChange={(e) => {
            const v = e.target.value;
            onMaj(v === '' ? undefined : v === 'true');
          }}
        >
          <option value="">{libelleNeutre}</option>
          <option value="true">Oui</option>
          <option value="false">Non</option>
        </select>
        {act.description ? (
          <span className="small muted" style={{ display: 'block', marginTop: 2 }}>
            {act.description}
          </span>
        ) : null}
      </div>
    );
  }

  if (act.type === 'MULTI_LISTE') {
    const valeurs = act.valeurs ?? [];
    const selection = Array.isArray(val) ? val.map(String) : [];
    const estDefini = Array.isArray(val) && val.length > 0;
    return (
      <div style={{ gridColumn: '1 / -1' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, marginBottom: 4 }}>
          <span className="field-label" style={{ margin: 0 }}>
            {act.libelle}
          </span>
          {!disabled && estDefini ? (
            <button
              type="button"
              className="btn btn--ghost btn--sm"
              style={{ fontSize: '0.75rem', padding: '2px 8px' }}
              onClick={() => onMaj(undefined)}
            >
              Hériter du défaut
            </button>
          ) : null}
        </div>
        <div
          role="group"
          aria-label={act.libelle}
          style={{
            display: 'flex',
            flexWrap: 'wrap',
            gap: 10,
            padding: '8px 10px',
            borderRadius: 8,
            border: '1px solid var(--border, #cbd5e1)',
            background: '#ffffff',
          }}
        >
          {valeurs.map((code) => {
            const coche = selection.includes(code);
            const cbId = `${inputId}-${code}`;
            return (
              <label
                key={code}
                htmlFor={cbId}
                style={{ display: 'inline-flex', alignItems: 'center', gap: 6, cursor: disabled ? 'default' : 'pointer' }}
              >
                <input
                  id={cbId}
                  type="checkbox"
                  checked={coche}
                  disabled={disabled}
                  onChange={() => {
                    const next = coche ? selection.filter((x) => x !== code) : [...selection, code];
                    onMaj(next.length > 0 ? next : undefined);
                  }}
                />
                <span className="small">{libelleOptionAction(act, code)}</span>
              </label>
            );
          })}
          {!estDefini ? <span className="small muted">({libelleNeutre})</span> : null}
        </div>
        {act.description ? (
          <span className="small muted" style={{ display: 'block', marginTop: 2 }}>
            {act.description}
          </span>
        ) : null}
      </div>
    );
  }

  if (act.type === 'LISTE') {
    const valeurs = act.valeurs ?? (act.code === 'valeur_cellule_jf_exclu' ? ['VIDE', 'ZERO', 'RH', 'A'] : []);
    const selVal = typeof val === 'string' ? val : '';
    return (
      <div>
        <label className="field-label" htmlFor={inputId}>
          {act.libelle}
        </label>
        <select
          id={inputId}
          className="field-input"
          disabled={disabled}
          value={selVal}
          onChange={(e) => {
            const v = e.target.value;
            onMaj(v === '' ? undefined : v);
          }}
        >
          <option value="">{libelleNeutre}</option>
          {valeurs.map((code) => (
            <option key={code} value={code}>
              {libelleOptionAction(act, code)}
            </option>
          ))}
        </select>
        {act.description ? (
          <span className="small muted" style={{ display: 'block', marginTop: 2 }}>
            {act.description}
          </span>
        ) : null}
      </div>
    );
  }

  if (act.type === 'DECIMAL' || act.type === 'ENTIER') {
    const numVal = typeof val === 'number' ? String(val) : '';
    const min = typeof act.min === 'number' ? act.min : 0;
    const max = typeof act.max === 'number' ? act.max : act.type === 'ENTIER' ? undefined : 24;
    const pas = typeof act.pas === 'number' ? act.pas : act.type === 'ENTIER' ? 1 : 0.25;
    return (
      <div>
        <label className="field-label" htmlFor={inputId}>
          {act.libelle}
        </label>
        <input
          id={inputId}
          type="number"
          className="field-input"
          min={min}
          max={max}
          step={pas}
          disabled={disabled}
          placeholder={libelleNeutre}
          value={numVal}
          onChange={(e) => {
            const brut = e.target.value;
            if (brut === '') {
              onMaj(undefined);
              return;
            }
            const n = Number(brut);
            if (Number.isFinite(n)) onMaj(n);
          }}
        />
        {act.description ? (
          <span className="small muted" style={{ display: 'block', marginTop: 2 }}>
            {act.description}
          </span>
        ) : null}
      </div>
    );
  }

  return (
    <div>
      <label className="field-label" htmlFor={inputId}>
        {act.libelle}
      </label>
      <input
        id={inputId}
        type="text"
        className="field-input"
        maxLength={typeof act.max_longueur === 'number' ? act.max_longueur : 120}
        disabled={disabled}
        placeholder={libelleNeutre}
        value={typeof val === 'string' ? val : ''}
        onChange={(e) => onMaj(e.target.value || undefined)}
      />
      {act.description ? (
        <span className="small muted" style={{ display: 'block', marginTop: 2 }}>
          {act.description}
        </span>
      ) : null}
    </div>
  );
}

function GrilleActions({ idPrefix, actions, catalogueActions, libelleNeutre, disabled, onChange }: PropsActions) {
  function majChamp(code: string, valeur: unknown) {
    const next: ActionsRegleMetier = { ...actions };
    if (valeur === undefined || valeur === null || valeur === '' || (Array.isArray(valeur) && valeur.length === 0)) {
      delete next[code];
    } else {
      next[code] = valeur;
    }
    onChange(nettoyerActions(next));
  }

  const aGroupes = catalogueActions.some((a) => Boolean(a.groupe && a.groupe.trim()));

  if (!aGroupes) {
    return (
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fit, minmax(240px, 1fr))',
          gap: 12,
        }}
      >
        {catalogueActions.map((act) => (
          <ChampAction
            key={act.code}
            act={act}
            idPrefix={idPrefix}
            val={actions[act.code]}
            libelleNeutre={libelleNeutre}
            disabled={disabled}
            onMaj={(v) => majChamp(act.code, v)}
          />
        ))}
      </div>
    );
  }

  const groupes: Array<{ nom: string; items: ActionRegleCatalogue[] }> = [];
  const indexParNom = new Map<string, number>();
  for (const act of catalogueActions) {
    const nom = act.groupe?.trim() || 'Autres paramètres';
    const existingIdx = indexParNom.get(nom);
    if (existingIdx !== undefined) {
      groupes[existingIdx].items.push(act);
    } else {
      indexParNom.set(nom, groupes.length);
      groupes.push({ nom, items: [act] });
    }
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
      {groupes.map((g) => (
        <div
          key={g.nom}
          style={{
            border: '1px solid #e2e8f0',
            borderRadius: 10,
            padding: 12,
            background: '#f8fafc',
          }}
        >
          <div
            style={{
              fontSize: '0.76rem',
              fontWeight: 700,
              letterSpacing: '0.04em',
              textTransform: 'uppercase',
              color: '#475569',
              marginBottom: 10,
            }}
          >
            {g.nom}
          </div>
          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(auto-fit, minmax(230px, 1fr))',
              gap: 12,
            }}
          >
            {g.items.map((act) => (
              <ChampAction
                key={act.code}
                act={act}
                idPrefix={idPrefix}
                val={actions[act.code]}
                libelleNeutre={libelleNeutre}
                disabled={disabled}
                onMaj={(v) => majChamp(act.code, v)}
              />
            ))}
          </div>
        </div>
      ))}
    </div>
  );
}

export type PropsPanneauReglesMetier = {
  valeur: ReglesMetierDefinition | null | undefined;
  catalogue: CatalogueWorkflow;
  objetType: string;
  regimes?: RegimeTravailResponse[];
  regimesChargement?: boolean;
  sites?: PresenceSite[];
  sitesChargement?: boolean;
  erreurs?: ErreurDefinition[];
  disabled?: boolean;
  onChange: (maj: ReglesMetierDefinition) => void;
};

/**
 * Éditeur visuel 100 % data-driven des règles métier dynamiques (SI … ALORS … SINON …)
 * pour `TEMPS_TRAVAIL`, `POINTAGE`, et tout futur domaine `REGLES_METIER`.
 */
export default function PanneauReglesMetier({
  valeur,
  catalogue,
  objetType,
  regimes = [],
  regimesChargement = false,
  sites = [],
  sitesChargement = false,
  erreurs = [],
  disabled = false,
  onChange,
}: PropsPanneauReglesMetier) {
  const def = normaliserReglesMetier(valeur);
  const [presetEnAttente, setPresetEnAttente] = useState<{ libelle: string; definition: ReglesMetierDefinition } | null>(
    null,
  );
  const [codesPersonnalises, setCodesPersonnalises] = useState<Record<number, boolean>>({});

  const typeMeta = useMemo(
    () => catalogue.types.find((t) => t.objet_type === objetType),
    [catalogue.types, objetType],
  );
  const inclureVariablesCommunes = typeMeta?.inclure_variables_communes ?? false;

  const optionsDynamiques = useMemo(
    () => construireOptionsDynamiques({ regimes, sites }),
    [regimes, sites],
  );

  const libellesOptions = useMemo(() => {
    const map: Record<string, string> = {};
    for (const opts of Object.values(optionsDynamiques)) {
      for (const opt of opts) {
        map[opt.code] = opt.libelle;
      }
    }
    return map;
  }, [optionsDynamiques]);

  const actionsCatalogue = useMemo(() => {
    const duCatalogue = catalogue.actions_regles_metier?.[objetType];
    if (duCatalogue && duCatalogue.length > 0) return duCatalogue;
    if (objetType === 'TEMPS_TRAVAIL') return ACTIONS_TEMPS_TRAVAIL_FALLBACK;
    return [];
  }, [catalogue, objetType]);

  const presetsCatalogue: ReadonlyArray<PresetRegleCatalogue> = useMemo(() => {
    const duCatalogue = catalogue.presets_regles_metier?.[objetType];
    return duCatalogue && duCatalogue.length > 0 ? duCatalogue : [];
  }, [catalogue.presets_regles_metier, objetType]);

  const erreursGlobales = erreurs.filter((e) => {
    if (!e.chemin) return false;
    return (
      e.chemin === 'regles_metier' ||
      e.chemin === 'regles_metier.mode_evaluation' ||
      e.chemin === 'regles_metier.regles'
    );
  });

  const erreursDefaut = erreurs.filter((e) =>
    Boolean(e.chemin?.startsWith('regles_metier.actions_par_defaut')),
  );

  function majRegle(idx: number, patch: Partial<RegleMetierItem>) {
    const next = def.regles.map((r, i) => (i === idx ? { ...r, ...patch } : r));
    onChange({ ...def, regles: next });
  }

  function ajouterRegle() {
    const codesExistants = def.regles.map((r) => r.code);
    const numero = def.regles.length + 1;
    const libelle = `Nouvelle règle ${numero}`;
    const premiereVar = typeMeta?.variables?.[0];
    const champParDefaut =
      premiereVar?.nom ?? (objetType === 'POINTAGE' ? 'site_id' : 'regime_code');
    const ops = premiereVar ? catalogue.operateurs[premiereVar.type] ?? ['egal'] : ['dans'];
    const opParDefaut = ops.includes('dans') ? 'dans' : ops[0] ?? 'egal';
    const valParDefaut =
      opParDefaut === 'dans' || opParDefaut === 'hors'
        ? []
        : premiereVar?.type === 'BOOLEEN'
          ? true
          : '';
    const nouvelle: RegleMetierItem = {
      code: genererCodeRegle(libelle, codesExistants, `REGLE_${numero}`),
      libelle,
      description: '',
      active: true,
      condition: {
        champ: champParDefaut,
        op: opParDefaut,
        valeur: valParDefaut,
      },
      actions: {},
    };
    onChange({ ...def, regles: [...def.regles, nouvelle] });
  }

  function deplacerRegle(idx: number, delta: -1 | 1) {
    const next = deplacerRegleDansListe(def.regles, idx, delta);
    if (next === def.regles) return;
    onChange({ ...def, regles: next });
    setCodesPersonnalises({});
  }

  function dupliquerRegle(idx: number) {
    onChange({ ...def, regles: dupliquerRegleDansListe(def.regles, idx) });
  }

  function supprimerRegle(idx: number) {
    onChange({ ...def, regles: supprimerRegleDansListe(def.regles, idx) });
    setCodesPersonnalises({});
  }

  function appliquerDefinition(definitionCible: ReglesMetierDefinition) {
    onChange(normaliserReglesMetier(JSON.parse(JSON.stringify(definitionCible)) as ReglesMetierDefinition));
    setPresetEnAttente(null);
    setCodesPersonnalises({});
  }

  function demanderPreset(libelle: string, definitionCible: ReglesMetierDefinition) {
    if (def.regles.length > 0) {
      setPresetEnAttente({ libelle, definition: definitionCible });
    } else {
      appliquerDefinition(definitionCible);
    }
  }

  function ajouterModeleDesactiverHs() {
    const codesExistants = def.regles.map((r) => r.code);
    const code = genererCodeRegle('DESACTIVER_HS', codesExistants, 'DESACTIVER_HS');
    const nouvelle: RegleMetierItem = {
      code,
      libelle: 'Désactiver les heures supplémentaires',
      description: 'À personnaliser : choisissez le régime ou l’unité concerné(e).',
      active: true,
      condition: {
        champ: 'regime_code',
        op: 'dans',
        valeur: regimes.length > 0 ? [regimes[0].code] : [],
      },
      actions: {
        generer_heures_sup: false,
      },
    };
    onChange({ ...def, regles: [...def.regles, nouvelle] });
  }

  function ajouterModeleExclureExport() {
    const codesExistants = def.regles.map((r) => r.code);
    const code = genererCodeRegle('EXCLURE_EXPORT_EXCEL', codesExistants, 'EXCLURE_EXPORT_EXCEL');
    const nouvelle: RegleMetierItem = {
      code,
      libelle: 'Exclure une catégorie de l’export Excel',
      description: 'À personnaliser : indiquez la qualification, la direction ou le service à exclure.',
      active: true,
      condition: {
        champ: 'qualification',
        op: 'egal',
        valeur: '',
      },
      actions: {
        inclure_dans_export_excel: false,
      },
    };
    onChange({ ...def, regles: [...def.regles, nouvelle] });
  }

  const afficherSectionPresets =
    !disabled && (presetsCatalogue.length > 0 || objetType === 'TEMPS_TRAVAIL');

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      {afficherSectionPresets ? (
        <section className="card" aria-label="Modèles prêts à l’emploi">
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: 12, flexWrap: 'wrap' }}>
            <div>
              <h3 style={{ margin: '0 0 4px 0' }}>Modèles prêts à l’emploi</h3>
              <p className="small muted" style={{ margin: 0 }}>
                Démarrez rapidement à partir d’une configuration courante, puis ajustez librement les conditions.
              </p>
            </div>
            {regimesChargement || sitesChargement ? (
              <span className="small muted">Chargement des référentiels…</span>
            ) : null}
          </div>

          <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginTop: 12 }}>
            {presetsCatalogue.length > 0 ? (
              presetsCatalogue.map((preset) => (
                <button
                  key={preset.code}
                  type="button"
                  id={`btn-modele-${preset.code.toLowerCase()}`}
                  className="btn btn--secondary btn--sm"
                  title={preset.description ?? undefined}
                  onClick={() => demanderPreset(preset.libelle, preset.definition)}
                >
                  {preset.libelle}
                </button>
              ))
            ) : objetType === 'TEMPS_TRAVAIL' ? (
              <>
                <button
                  type="button"
                  id="btn-modele-jf-26j"
                  className="btn btn--secondary btn--sm"
                  onClick={() =>
                    demanderPreset(
                      'Jours fériés uniquement pour le forfait 26 jours',
                      construireModeleJoursFeriesForfait26j(regimes),
                    )
                  }
                >
                  Jours fériés uniquement pour le forfait 26 jours
                </button>
                <button
                  type="button"
                  id="btn-modele-desactiver-hs"
                  className="btn btn--secondary btn--sm"
                  onClick={ajouterModeleDesactiverHs}
                >
                  Désactiver les heures sup pour un régime ou une unité
                </button>
                <button
                  type="button"
                  id="btn-modele-exclure-export"
                  className="btn btn--secondary btn--sm"
                  onClick={ajouterModeleExclureExport}
                >
                  Exclure une catégorie de l’export Excel
                </button>
              </>
            ) : null}
          </div>

          {presetEnAttente ? (
            <div className="alert alert--warning" role="alert" style={{ marginTop: 12 }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
                <span>
                  Le modèle « {presetEnAttente.libelle} » remplacera les règles actuellement configurées ({def.regles.length}) et la règle par défaut.
                </span>
                <div style={{ display: 'flex', gap: 8 }}>
                  <button
                    type="button"
                    className="btn btn--primary btn--sm"
                    onClick={() => appliquerDefinition(presetEnAttente.definition)}
                  >
                    Remplacer par ce modèle
                  </button>
                  <button
                    type="button"
                    className="btn btn--ghost btn--sm"
                    onClick={() => setPresetEnAttente(null)}
                  >
                    Annuler
                  </button>
                </div>
              </div>
            </div>
          ) : null}
        </section>
      ) : null}

      <section className="card" aria-label="Mode d’évaluation">
        <h3 style={{ margin: '0 0 8px 0' }}>Mode d’évaluation des règles</h3>
        <ErreursListe erreurs={erreursGlobales} />
        <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
          <label
            htmlFor="regles-mode-premiere"
            style={{ display: 'inline-flex', alignItems: 'flex-start', gap: 8, cursor: disabled ? 'default' : 'pointer' }}
          >
            <input
              id="regles-mode-premiere"
              type="radio"
              name="regles-mode-evaluation"
              value="PREMIERE_CORRESPONDANCE"
              checked={def.mode_evaluation === 'PREMIERE_CORRESPONDANCE'}
              disabled={disabled}
              onChange={() => onChange({ ...def, mode_evaluation: 'PREMIERE_CORRESPONDANCE' })}
              style={{ marginTop: 3 }}
            />
            <span>
              <strong>Première règle qui correspond (recommandé)</strong>
              <span className="small muted" style={{ display: 'block' }}>
                Les règles sont évaluées de haut en bas ; seule la première règle active correspondante est appliquée.
              </span>
            </span>
          </label>

          <label
            htmlFor="regles-mode-cumulative"
            style={{ display: 'inline-flex', alignItems: 'flex-start', gap: 8, cursor: disabled ? 'default' : 'pointer' }}
          >
            <input
              id="regles-mode-cumulative"
              type="radio"
              name="regles-mode-evaluation"
              value="CUMULATIVE"
              checked={def.mode_evaluation === 'CUMULATIVE'}
              disabled={disabled}
              onChange={() => onChange({ ...def, mode_evaluation: 'CUMULATIVE' })}
              style={{ marginTop: 3 }}
            />
            <span>
              <strong>Cumulatif</strong>
              <span className="small muted" style={{ display: 'block' }}>
                Toutes les règles actives correspondantes s’appliquent dans l’ordre (les suivantes complètent ou remplacent les actions déjà définies).
              </span>
            </span>
          </label>
        </div>
      </section>

      <section aria-label="Liste des règles métier" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
          <h3 style={{ margin: 0 }}>
            Règles conditionnelles ({def.regles.length})
          </h3>
          {!disabled ? (
            <button type="button" id="btn-ajouter-regle" className="btn btn--primary btn--sm" onClick={ajouterRegle}>
              + Ajouter une règle
            </button>
          ) : null}
        </div>

        {def.regles.length === 0 ? (
          <div className="card">
            <p className="muted" style={{ margin: 0 }}>
              Aucune règle conditionnelle définie. Toutes les situations utiliseront la règle par défaut (SINON) ci-dessous.
              Ajoutez une règle ou choisissez un modèle prêt à l’emploi.
            </p>
          </div>
        ) : (
          def.regles.map((regle, idx) => {
            const estActive = regle.active !== false;
            const erreursRegle = erreurs.filter((e) => indexRegleDepuisChemin(e.chemin) === idx);
            const syntheseFr = resumerRegleEnFrancais(
              regle,
              catalogue,
              objetType,
              actionsCatalogue,
              libellesOptions,
            );
            return (
              <article
                key={`regle-${idx}`}
                className="card"
                aria-label={`Règle ${idx + 1} : ${regle.libelle || regle.code}`}
                style={{
                  opacity: estActive ? 1 : 0.78,
                  borderLeft: estActive
                    ? '4px solid var(--color-primary, #2563eb)'
                    : '4px solid var(--border, #cbd5e1)',
                  display: 'flex',
                  flexDirection: 'column',
                  gap: 14,
                }}
              >
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: 12, flexWrap: 'wrap' }}>
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 8, flex: '1 1 320px' }}>
                    <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                      <span className="chip chip--neutral">Règle #{idx + 1}</span>
                      <span className={`status status--${estActive ? 'success' : 'neutral'}`}>
                        {estActive ? 'Active' : 'Désactivée'}
                      </span>
                      <label
                        htmlFor={`regle-active-${idx}`}
                        style={{ display: 'inline-flex', alignItems: 'center', gap: 6, cursor: disabled ? 'default' : 'pointer' }}
                      >
                        <input
                          id={`regle-active-${idx}`}
                          type="checkbox"
                          checked={estActive}
                          disabled={disabled}
                          onChange={(e) => majRegle(idx, { active: e.target.checked })}
                        />
                        <span className="small">Active</span>
                      </label>
                    </div>

                    <div style={{ display: 'grid', gridTemplateColumns: 'minmax(220px, 2fr) minmax(160px, 1fr)', gap: 10 }}>
                      <div>
                        <label className="field-label" htmlFor={`regle-libelle-${idx}`}>
                          Libellé
                        </label>
                        <input
                          id={`regle-libelle-${idx}`}
                          className="field-input"
                          maxLength={80}
                          disabled={disabled}
                          value={regle.libelle}
                          onChange={(e) => {
                            const nouveauLibelle = e.target.value;
                            if (!codesPersonnalises[idx]) {
                              const autresCodes = def.regles.filter((_, i) => i !== idx).map((x) => x.code);
                              majRegle(idx, {
                                libelle: nouveauLibelle,
                                code: genererCodeRegle(nouveauLibelle, autresCodes, `REGLE_${idx + 1}`),
                              });
                            } else {
                              majRegle(idx, { libelle: nouveauLibelle });
                            }
                          }}
                        />
                      </div>
                      <div>
                        <label className="field-label" htmlFor={`regle-code-${idx}`}>
                          Code technique
                        </label>
                        <input
                          id={`regle-code-${idx}`}
                          className="field-input"
                          maxLength={40}
                          disabled={disabled}
                          placeholder="CODE_REGLE"
                          style={{ fontSize: '0.85rem' }}
                          value={regle.code}
                          onChange={(e) => {
                            setCodesPersonnalises((prev) => ({ ...prev, [idx]: true }));
                            majRegle(idx, { code: e.target.value.toUpperCase() });
                          }}
                        />
                      </div>
                    </div>

                    <div>
                      <label className="field-label" htmlFor={`regle-desc-${idx}`}>
                        Description (facultatif)
                      </label>
                      <input
                        id={`regle-desc-${idx}`}
                        className="field-input"
                        maxLength={250}
                        disabled={disabled}
                        placeholder="Expliquez l’intention métier de cette règle…"
                        value={regle.description ?? ''}
                        onChange={(e) => majRegle(idx, { description: e.target.value })}
                      />
                    </div>
                  </div>

                  {!disabled ? (
                    <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap', alignItems: 'center' }}>
                      <button
                        type="button"
                        className="btn btn--ghost btn--sm"
                        aria-label={`Monter la règle ${idx + 1}`}
                        disabled={idx === 0}
                        onClick={() => deplacerRegle(idx, -1)}
                      >
                        ↑
                      </button>
                      <button
                        type="button"
                        className="btn btn--ghost btn--sm"
                        aria-label={`Descendre la règle ${idx + 1}`}
                        disabled={idx === def.regles.length - 1}
                        onClick={() => deplacerRegle(idx, 1)}
                      >
                        ↓
                      </button>
                      <button
                        type="button"
                        className="btn btn--secondary btn--sm"
                        aria-label={`Dupliquer la règle ${idx + 1}`}
                        onClick={() => dupliquerRegle(idx)}
                      >
                        Dupliquer
                      </button>
                      <button
                        type="button"
                        className="btn btn--ghost btn--sm"
                        aria-label={`Supprimer la règle ${idx + 1}`}
                        onClick={() => supprimerRegle(idx)}
                      >
                        Supprimer
                      </button>
                    </div>
                  ) : null}
                </div>

                {/* Bande de synthèse en français naturel */}
                <div
                  style={{
                    padding: '9px 12px',
                    borderRadius: 8,
                    background: '#eff6ff',
                    border: '1px solid #bfdbfe',
                    color: '#1e3a8a',
                    fontSize: '0.86rem',
                    lineHeight: 1.4,
                  }}
                >
                  <strong>Résumé :</strong> {syntheseFr}
                </div>

                {erreursRegle.length > 0 ? <ErreursListe erreurs={erreursRegle} /> : null}

                <div
                  style={{
                    padding: 12,
                    borderRadius: 8,
                    border: '1px solid var(--border, #d8dee9)',
                    background: 'var(--bg-subtle, #f8fafc)',
                  }}
                >
                  <div className="field-label" style={{ marginBottom: 8 }}>
                    SI — Condition d’application
                  </div>
                  <ConstructeurCondition
                    valeur={regle.condition}
                    catalogue={catalogue}
                    objetType={objetType}
                    optionsDynamiques={optionsDynamiques}
                    inclureVariablesCommunes={inclureVariablesCommunes}
                    disabled={disabled}
                    onChange={(cond) => majRegle(idx, { condition: cond })}
                  />
                </div>

                <div
                  style={{
                    padding: 12,
                    borderRadius: 8,
                    border: '1px solid var(--border, #d8dee9)',
                  }}
                >
                  <div className="field-label" style={{ marginBottom: 8 }}>
                    ALORS — Actions appliquées
                  </div>
                  <GrilleActions
                    idPrefix={`regle-${idx}-action`}
                    actions={regle.actions ?? {}}
                    catalogueActions={actionsCatalogue}
                    libelleNeutre="Hériter du défaut"
                    disabled={disabled}
                    onChange={(maj) => majRegle(idx, { actions: maj })}
                  />
                </div>
              </article>
            );
          })
        )}
      </section>

      <section
        className="card"
        aria-label="Règle par défaut (SINON)"
        style={{
          borderLeft: '4px solid #64748b',
          background: '#f8fafc',
        }}
      >
        <div style={{ marginBottom: 12 }}>
          <h3 style={{ margin: '0 0 4px 0' }}>SINON — Règle par défaut</h3>
          <p className="small muted" style={{ margin: 0 }}>
            Appliquée lorsqu’aucune règle ci-dessus ne correspond, ou pour compléter les actions laissées sur « Hériter du défaut ».
          </p>
        </div>
        <ErreursListe erreurs={erreursDefaut} />
        <GrilleActions
          idPrefix="regle-defaut-action"
          actions={def.actions_par_defaut ?? {}}
          catalogueActions={actionsCatalogue}
          libelleNeutre={objetType === 'POINTAGE' ? 'Comportement standard' : 'Selon le régime'}
          disabled={disabled}
          onChange={(maj) => onChange({ ...def, actions_par_defaut: maj })}
        />
      </section>
    </div>
  );
}
