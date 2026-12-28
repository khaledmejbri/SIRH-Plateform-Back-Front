import { useMemo, useState } from 'react';
import type { RegimeTravailResponse } from '../../api/regimesApi';
import type {
  ActionRegleCatalogue,
  ActionsTempsTravail,
  CatalogueWorkflow,
  ErreurDefinition,
  ModeEvaluationRegles,
  RegleMetierItem,
  ReglesMetierDefinition,
  ValeurCelluleJfExclu,
} from '../../api/workflowApi';
import type { OptionListeCondition } from '../../workflow/conditions';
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
    valeurs: null,
    description: 'Indique si les jours fériés sont crédités dans le calcul mensuel du temps de travail.',
  },
  {
    code: 'exporter_jour_ferie_excel',
    libelle: 'Exporter les jours fériés dans Excel (« JF »)',
    type: 'BOOLEEN',
    valeurs: null,
    description: 'Affiche la mention « JF » sur les jours fériés dans la feuille de présence Excel.',
  },
  {
    code: 'valeur_cellule_jf_exclu',
    libelle: 'Cellule Excel si jour férié exclu',
    type: 'LISTE',
    valeurs: ['VIDE', 'ZERO', 'RH', 'A'],
    description: 'Contenu affiché à la place de « JF » lorsque le jour férié n’est pas exporté.',
  },
  {
    code: 'generer_heures_sup',
    libelle: 'Générer les heures supplémentaires',
    type: 'BOOLEEN',
    valeurs: null,
    description: 'Active ou désactive le calcul automatique des heures supplémentaires.',
  },
  {
    code: 'seuil_jour_travaille_heures',
    libelle: 'Seuil d’un jour travaillé (heures)',
    type: 'DECIMAL',
    valeurs: null,
    description: 'Nombre minimal d’heures (0 à 24) pour compter une journée comme travaillée.',
  },
  {
    code: 'inclure_dans_export_excel',
    libelle: 'Inclure dans l’export Excel',
    type: 'BOOLEEN',
    valeurs: null,
    description: 'Détermine si les collaborateurs concernés apparaissent dans le fichier Excel exporté.',
  },
  {
    code: 'observation_excel',
    libelle: 'Observation ajoutée dans Excel',
    type: 'TEXTE',
    valeurs: null,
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

/** Convertit un libellé français en code technique majuscules conforme (A-Z, 0-9, _, max 40 car., commence par une lettre). */
export function genererCodeRegle(libelle: string, codesExistants: ReadonlyArray<string> = [], fallback = 'REGLE'): string {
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

function nettoyerActions(actions: ActionsTempsTravail): ActionsTempsTravail {
  const copie: ActionsTempsTravail = {};
  for (const [k, v] of Object.entries(actions)) {
    if (v !== undefined && v !== null && v !== '') {
      copie[k] = v;
    }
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

type PropsActions = {
  idPrefix: string;
  actions: ActionsTempsTravail;
  catalogueActions: ReadonlyArray<ActionRegleCatalogue>;
  libelleNeutre: string;
  disabled?: boolean;
  onChange: (maj: ActionsTempsTravail) => void;
};

function GrilleActions({ idPrefix, actions, catalogueActions, libelleNeutre, disabled, onChange }: PropsActions) {
  function majChamp(code: string, valeur: unknown) {
    const next: ActionsTempsTravail = { ...actions };
    if (valeur === undefined || valeur === null || valeur === '') {
      delete next[code];
    } else {
      next[code] = valeur;
    }
    onChange(nettoyerActions(next));
  }

  return (
    <div
      style={{
        display: 'grid',
        gridTemplateColumns: 'repeat(auto-fit, minmax(240px, 1fr))',
        gap: 12,
      }}
    >
      {catalogueActions.map((act) => {
        const inputId = `${idPrefix}-${act.code}`;
        const val = actions[act.code];

        if (act.type === 'BOOLEEN') {
          const selVal = val === true ? 'true' : val === false ? 'false' : '';
          return (
            <div key={act.code}>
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
                  majChamp(act.code, v === '' ? undefined : v === 'true');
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

        if (act.type === 'LISTE') {
          const valeurs = act.valeurs ?? (act.code === 'valeur_cellule_jf_exclu' ? ['VIDE', 'ZERO', 'RH', 'A'] : []);
          const selVal = typeof val === 'string' ? val : '';
          return (
            <div key={act.code}>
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
                  majChamp(act.code, v === '' ? undefined : (v as ValeurCelluleJfExclu));
                }}
              >
                <option value="">{libelleNeutre}</option>
                {valeurs.map((code) => (
                  <option key={code} value={code}>
                    {act.code === 'valeur_cellule_jf_exclu' ? LIBELLES_CELLULE_JF_EXCLU[code] ?? code : code}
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
          return (
            <div key={act.code}>
              <label className="field-label" htmlFor={inputId}>
                {act.libelle}
              </label>
              <input
                id={inputId}
                type="number"
                className="field-input"
                min={0}
                max={24}
                step={act.type === 'ENTIER' ? 1 : 0.25}
                disabled={disabled}
                placeholder={libelleNeutre}
                value={numVal}
                onChange={(e) => {
                  const brut = e.target.value;
                  if (brut === '') {
                    majChamp(act.code, undefined);
                    return;
                  }
                  const n = Number(brut);
                  if (Number.isFinite(n)) majChamp(act.code, n);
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
          <div key={act.code}>
            <label className="field-label" htmlFor={inputId}>
              {act.libelle}
            </label>
            <input
              id={inputId}
              type="text"
              className="field-input"
              maxLength={120}
              disabled={disabled}
              placeholder={libelleNeutre}
              value={typeof val === 'string' ? val : ''}
              onChange={(e) => majChamp(act.code, e.target.value || undefined)}
            />
            {act.description ? (
              <span className="small muted" style={{ display: 'block', marginTop: 2 }}>
                {act.description}
              </span>
            ) : null}
          </div>
        );
      })}
    </div>
  );
}

export type PropsPanneauReglesMetier = {
  valeur: ReglesMetierDefinition | null | undefined;
  catalogue: CatalogueWorkflow;
  objetType: string;
  regimes: RegimeTravailResponse[];
  regimesChargement?: boolean;
  erreurs?: ErreurDefinition[];
  disabled?: boolean;
  onChange: (maj: ReglesMetierDefinition) => void;
};

/** Éditeur visuel des règles métier dynamiques (SI … ALORS … SINON …) pour le temps de travail & l'export Excel. */
export default function PanneauReglesMetier({
  valeur,
  catalogue,
  objetType,
  regimes,
  regimesChargement = false,
  erreurs = [],
  disabled = false,
  onChange,
}: PropsPanneauReglesMetier) {
  const def = normaliserReglesMetier(valeur);
  const [confirmRemplacerModele, setConfirmRemplacerModele] = useState(false);
  const [codesPersonnalises, setCodesPersonnalises] = useState<Record<number, boolean>>({});

  const optionsDynamiques = useMemo(() => construireOptionsDynamiquesRegimes(regimes), [regimes]);

  const actionsCatalogue = useMemo(() => {
    const duCatalogue = catalogue.actions_regles_metier?.[objetType];
    return duCatalogue && duCatalogue.length > 0 ? duCatalogue : ACTIONS_TEMPS_TRAVAIL_FALLBACK;
  }, [catalogue, objetType]);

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
    const nouvelle: RegleMetierItem = {
      code: genererCodeRegle(libelle, codesExistants, `REGLE_${numero}`),
      libelle,
      description: '',
      active: true,
      condition: {
        champ: 'regime_code',
        op: 'dans',
        valeur: [],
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

  function appliquerModeleForfait26j() {
    onChange(construireModeleJoursFeriesForfait26j(regimes));
    setConfirmRemplacerModele(false);
    setCodesPersonnalises({});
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

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      {!disabled ? (
        <section className="card" aria-label="Modèles prêts à l’emploi">
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: 12, flexWrap: 'wrap' }}>
            <div>
              <h3 style={{ margin: '0 0 4px 0' }}>Modèles prêts à l’emploi</h3>
              <p className="small muted" style={{ margin: 0 }}>
                Démarrez rapidement à partir d’une configuration courante, puis ajustez librement les conditions.
              </p>
            </div>
            {regimesChargement ? <span className="small muted">Chargement des régimes…</span> : null}
          </div>

          <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginTop: 12 }}>
            <button
              type="button"
              id="btn-modele-jf-26j"
              className="btn btn--secondary btn--sm"
              onClick={() => {
                if (def.regles.length > 0) {
                  setConfirmRemplacerModele(true);
                } else {
                  appliquerModeleForfait26j();
                }
              }}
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
          </div>

          {confirmRemplacerModele ? (
            <div className="alert alert--warning" role="alert" style={{ marginTop: 12 }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
                <span>
                  Ce modèle remplacera les règles actuellement configurées ({def.regles.length}) et la règle par défaut.
                </span>
                <div style={{ display: 'flex', gap: 8 }}>
                  <button
                    type="button"
                    className="btn btn--primary btn--sm"
                    onClick={appliquerModeleForfait26j}
                  >
                    Remplacer par ce modèle
                  </button>
                  <button
                    type="button"
                    className="btn btn--ghost btn--sm"
                    onClick={() => setConfirmRemplacerModele(false)}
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
            return (
              <article
                key={`regle-${idx}`}
                className="card"
                aria-label={`Règle ${idx + 1} : ${regle.libelle || regle.code}`}
                style={{
                  opacity: estActive ? 1 : 0.78,
                  borderLeft: estActive
                    ? '4px solid var(--primary, #2563eb)'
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
                    inclureVariablesCommunes={false}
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
          borderLeft: '4px solid var(--border-strong, #64748b)',
          background: 'var(--bg-subtle, #f8fafc)',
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
          libelleNeutre="Selon le régime"
          disabled={disabled}
          onChange={(maj) => onChange({ ...def, actions_par_defaut: maj })}
        />
      </section>
    </div>
  );
}
