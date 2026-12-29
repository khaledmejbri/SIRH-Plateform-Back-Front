import { useMemo, useState } from 'react';
import type { PresenceSite } from '../../api/presenceApi';
import type { RegimeTravailResponse } from '../../api/regimesApi';
import {
  messageErreurWorkflow,
  simulerEffectifReglesWorkflow,
  simulerReglesWorkflow,
  type ActionRegleCatalogue,
  type ActionsRegleMetier,
  type ActionsTempsTravail,
  type CatalogueWorkflow,
  type DefinitionWorkflow,
  type SimulationEffectifResponse,
  type SimulationReglesResponse,
} from '../../api/workflowApi';
import { ErrorAlert, LoadingState } from '../../components/ui';
import { libelleValeurListeCatalogue } from '../../workflow/conditions';
import { libelleChampModifie } from '../../workflow/libelles';
import { formaterValeurAction, LIBELLES_CELLULE_JF_EXCLU } from './PanneauReglesMetier';

export type PropsPanneauSimulationRegles = {
  versionId: string;
  definition: DefinitionWorkflow | null;
  objetType?: string;
  catalogue?: CatalogueWorkflow | null;
  regimes?: RegimeTravailResponse[];
  regimesChargement?: boolean;
  sites?: PresenceSite[];
  sitesChargement?: boolean;
  modifie?: boolean;
  initialResultat?: SimulationReglesResponse | null;
  initialSimulationEffectif?: SimulationEffectifResponse | null;
};

type ChampsUnite = {
  direction: string;
  departement: string;
  service: string;
  qualification: string;
  affectation: string;
};

type LigneComparaisonRegime = {
  regime: RegimeTravailResponse;
  resultat: SimulationReglesResponse;
};

type LigneComparaisonSite = {
  site: PresenceSite;
  resultat: SimulationReglesResponse;
};

const CODES_ACTIONS_TT_PRINCIPALES: ReadonlySet<string> = new Set([
  'comptabiliser_jour_ferie',
  'exporter_jour_ferie_excel',
  'valeur_cellule_jf_exclu',
  'generer_heures_sup',
  'seuil_jour_travaille_heures',
  'inclure_dans_export_excel',
  'observation_excel',
]);

const TYPES_POINTAGE_SCENARIOS: ReadonlyArray<{ code: string; libelle: string }> = [
  { code: 'ENTREE', libelle: 'Entrée' },
  { code: 'SORTIE', libelle: 'Sortie' },
  { code: 'DEBUT_PAUSE', libelle: 'Début pause' },
  { code: 'FIN_PAUSE', libelle: 'Fin pause' },
];

/** Construit le dictionnaire de variables envoyées à `POST .../simuler-regles` pour `TEMPS_TRAVAIL`. */
export function construireVariablesSimulation(
  regime: RegimeTravailResponse | null,
  unite: ChampsUnite,
): Record<string, unknown> {
  const vars: Record<string, unknown> = {};
  if (regime) {
    vars.regime_code = regime.code;
    vars.regime_mode = regime.mode_calcul;
    if (regime.forfait_jours_mensuel !== null && regime.forfait_jours_mensuel !== undefined) {
      vars.forfait_jours_mensuel = regime.forfait_jours_mensuel;
    }
    if (regime.heures_hebdomadaires !== null && regime.heures_hebdomadaires !== undefined) {
      vars.heures_hebdomadaires = regime.heures_hebdomadaires;
    }
    vars.est_forfait_jours = regime.mode_calcul === 'FORFAIT_JOURS';
    vars.est_regime_defaut = Boolean(regime.est_defaut);
  }
  const champs: Array<[keyof ChampsUnite, string]> = [
    ['direction', unite.direction],
    ['departement', unite.departement],
    ['service', unite.service],
    ['qualification', unite.qualification],
    ['affectation', unite.affectation],
  ];
  for (const [k, v] of champs) {
    const propre = v.trim();
    if (propre) vars[k] = propre;
  }
  return vars;
}

/** Construit les variables envoyées à `POST .../simuler-regles` pour `POINTAGE`. */
export function construireVariablesSimulationPointage(params: {
  site: PresenceSite | null;
  typePointage: string;
  enRetard: boolean;
  retardMinutes: number;
  regime: RegimeTravailResponse | null;
  unite: Pick<ChampsUnite, 'direction' | 'departement' | 'service'>;
}): Record<string, unknown> {
  const vars: Record<string, unknown> = {};
  if (params.site) {
    vars.site_id = params.site.id;
    vars.site_code = params.site.code;
    if (params.site.typeLieu) vars.site_type_lieu = params.site.typeLieu;
    if (params.site.modeQr) vars.site_mode_qr = params.site.modeQr;
  }
  if (params.typePointage) {
    vars.type_pointage = params.typePointage;
  }
  vars.en_retard = params.enRetard;
  vars.retard_minutes = params.enRetard ? Math.max(0, params.retardMinutes) : 0;
  if (params.regime) {
    vars.regime_code = params.regime.code;
    vars.est_forfait_jours = params.regime.mode_calcul === 'FORFAIT_JOURS';
  }
  for (const k of ['direction', 'departement', 'service'] as const) {
    const propre = params.unite[k].trim();
    if (propre) vars[k] = propre;
  }
  return vars;
}

export function resumeActionJfCalcul(actions: ActionsTempsTravail): {
  texte: string;
  ton: 'success' | 'warning' | 'neutral';
} {
  if (actions.comptabiliser_jour_ferie === true) {
    return { texte: 'Comptabilisés (crédités)', ton: 'success' };
  }
  if (actions.comptabiliser_jour_ferie === false) {
    return { texte: 'Non comptabilisés (0 h)', ton: 'warning' };
  }
  return { texte: 'Selon le régime', ton: 'neutral' };
}

export function resumeActionJfExcel(actions: ActionsTempsTravail): {
  texte: string;
  ton: 'success' | 'warning' | 'neutral';
} {
  if (actions.exporter_jour_ferie_excel === true) {
    return { texte: 'Exportés (« JF »)', ton: 'success' };
  }
  if (actions.exporter_jour_ferie_excel === false) {
    const code = actions.valeur_cellule_jf_exclu ?? 'VIDE';
    const lib = LIBELLES_CELLULE_JF_EXCLU[code] ?? code;
    return { texte: `Masqués (cellule : ${lib})`, ton: 'warning' };
  }
  return { texte: 'Selon le régime', ton: 'neutral' };
}

export function resumeActionHeuresSup(actions: ActionsTempsTravail): {
  texte: string;
  ton: 'success' | 'warning' | 'neutral';
} {
  if (actions.generer_heures_sup === true) return { texte: 'Activées', ton: 'success' };
  if (actions.generer_heures_sup === false) return { texte: 'Désactivées', ton: 'warning' };
  return { texte: 'Selon le régime', ton: 'neutral' };
}

export function resumeActionExportExcel(actions: ActionsTempsTravail): {
  texte: string;
  ton: 'success' | 'danger' | 'neutral';
} {
  if (actions.inclure_dans_export_excel === true) return { texte: 'Inclus', ton: 'success' };
  if (actions.inclure_dans_export_excel === false) return { texte: 'Exclu', ton: 'danger' };
  return { texte: 'Selon le régime', ton: 'neutral' };
}

export function resumeSeuilJourTravaille(actions: ActionsTempsTravail): string {
  if (typeof actions.seuil_jour_travaille_heures === 'number') {
    return `${actions.seuil_jour_travaille_heures.toLocaleString('fr-FR', { maximumFractionDigits: 2 })} h`;
  }
  return 'Selon le régime';
}

function libelleReglesAppliquees(res: SimulationReglesResponse): string {
  const appliquees = res.regles_evaluees.filter((r) => r.appliquee);
  if (appliquees.length === 0) return 'Règle par défaut (SINON)';
  return appliquees.map((r) => r.libelle || r.code).join(' + ');
}

function tonActionGenerique(valeur: unknown): 'success' | 'warning' | 'neutral' {
  if (valeur === true) return 'success';
  if (valeur === false) return 'warning';
  return 'neutral';
}

export type ContexteScenarioDryRun = {
  type_conge: string;
  type_document: string;
  type_campagne: string;
  cout_estime: string;
  origine: string;
  nb_formations_annee: string;
  duree_jours: string;
};

/** Construit `variables_contexte` pour `POST .../simuler-effectif` à partir du formulaire et du scénario. */
export function construireVariablesContexteDryRun(params: {
  objetType: string;
  regime: RegimeTravailResponse | null;
  site: PresenceSite | null;
  typePointage: string;
  unite: ChampsUnite;
  contexte: ContexteScenarioDryRun;
}): Record<string, unknown> {
  const vars: Record<string, unknown> = {};
  if (params.objetType === 'TEMPS_TRAVAIL' && params.regime) {
    vars.regime_code = params.regime.code;
  }
  if (params.objetType === 'POINTAGE') {
    if (params.site) vars.site_id = params.site.id;
    if (params.typePointage) vars.type_pointage = params.typePointage;
  }
  for (const k of ['direction', 'departement', 'service', 'qualification', 'affectation'] as const) {
    const propre = params.unite[k].trim();
    if (propre) vars[k] = propre;
  }
  const typeConge = params.contexte.type_conge.trim();
  if (typeConge) vars.type_conge = typeConge;
  const typeDocument = params.contexte.type_document.trim();
  if (typeDocument) vars.type_document = typeDocument;
  const typeCampagne = params.contexte.type_campagne.trim();
  if (typeCampagne) vars.type_campagne = typeCampagne;
  const coutBrut = params.contexte.cout_estime.trim().replace(',', '.');
  if (coutBrut !== '') {
    const n = Number(coutBrut);
    if (Number.isFinite(n) && n >= 0) vars.cout_estime = n;
  }
  const origine = params.contexte.origine.trim();
  if (origine) vars.origine = origine;
  const nbFormBrut = params.contexte.nb_formations_annee.trim().replace(',', '.');
  if (nbFormBrut !== '') {
    const n = Number(nbFormBrut);
    if (Number.isFinite(n) && n >= 0) vars.nb_formations_annee = Math.floor(n);
  }
  const dureeBrut = params.contexte.duree_jours.trim().replace(',', '.');
  if (dureeBrut !== '') {
    const n = Number(dureeBrut);
    if (Number.isFinite(n) && n >= 0) vars.duree_jours = n;
  }
  return vars;
}

/** Synthétise en français les actions finales d'une règle retournée par la simulation sur effectif réel. */
export function synthetiserActionsRegle(
  actions: ActionsRegleMetier | null | undefined,
  actionsCatalogue: ReadonlyArray<ActionRegleCatalogue> = [],
): string[] {
  if (!actions) return [];
  const indexCatalogue = new Map<string, ActionRegleCatalogue>();
  for (const act of actionsCatalogue) indexCatalogue.set(act.code, act);

  const lignes: string[] = [];
  for (const [code, valeur] of Object.entries(actions)) {
    if (valeur === undefined || valeur === null || valeur === '') continue;
    if (Array.isArray(valeur) && valeur.length === 0) continue;
    const spec = indexCatalogue.get(code);
    if (spec) {
      lignes.push(`${spec.libelle} : ${formaterValeurAction(spec, valeur)}`);
      continue;
    }
    const libelleConnu = libelleChampModifie(code);
    const libelle = libelleConnu !== 'Valeur non reconnue' && libelleConnu !== '—' ? libelleConnu : code;
    let valTexte: string;
    if (typeof valeur === 'boolean') valTexte = valeur ? 'Oui' : 'Non';
    else if (typeof valeur === 'number') valTexte = valeur.toLocaleString('fr-FR', { maximumFractionDigits: 2 });
    else if (Array.isArray(valeur)) valTexte = valeur.map((v) => libelleValeurListeCatalogue(String(v))).join(', ');
    else valTexte = libelleValeurListeCatalogue(String(valeur));
    lignes.push(`${libelle} : ${valTexte}`);
  }
  return lignes;
}

/**
 * Simulateur en direct data-driven pour les règles métier (`TEMPS_TRAVAIL`, `POINTAGE`, futurs domaines).
 * Fonctionne avant enregistrement / publication sur la définition en cours.
 */
export default function PanneauSimulationRegles({
  versionId,
  definition,
  objetType = definition?.objet_type || 'TEMPS_TRAVAIL',
  catalogue = null,
  regimes = [],
  regimesChargement = false,
  sites = [],
  sitesChargement = false,
  modifie = false,
  initialResultat = null,
  initialSimulationEffectif = null,
}: PropsPanneauSimulationRegles) {
  const estPointage = objetType === 'POINTAGE';
  const estTempsTravail = objetType === 'TEMPS_TRAVAIL';
  const sitesActifs = useMemo(() => sites.filter((s) => s.actif), [sites]);
  const actionsCatalogue: ReadonlyArray<ActionRegleCatalogue> = useMemo(
    () => catalogue?.actions_regles_metier?.[objetType] ?? [],
    [catalogue, objetType],
  );

  // État commun & TEMPS_TRAVAIL
  const [regimeCodeSelectionne, setRegimeCodeSelectionne] = useState<string>(() => regimes[0]?.code ?? '');
  const [unite, setUnite] = useState<ChampsUnite>({
    direction: '',
    departement: '',
    service: '',
    qualification: '',
    affectation: '',
  });

  // État spécifique POINTAGE
  const [siteIdSelectionne, setSiteIdSelectionne] = useState<string>(() => sitesActifs[0]?.id ?? '');
  const [typePointage, setTypePointage] = useState<string>('ENTREE');
  const [enRetard, setEnRetard] = useState<boolean>(false);
  const [retardMinutes, setRetardMinutes] = useState<number>(15);

  const [resultat, setResultat] = useState<SimulationReglesResponse | null>(initialResultat);
  const [comparaisonRegimes, setComparaisonRegimes] = useState<LigneComparaisonRegime[] | null>(null);
  const [comparaisonSites, setComparaisonSites] = useState<LigneComparaisonSite[] | null>(null);
  const [enCours, setEnCours] = useState(false);
  const [erreur, setErreur] = useState<string | null>(null);

  // État Dry-Run sur l'effectif réel (Lot R3)
  const [contexteScenario, setContexteScenario] = useState<ContexteScenarioDryRun>({
    type_conge: '',
    type_document: '',
    type_campagne: '',
    cout_estime: '',
    origine: '',
    nb_formations_annee: '',
    duree_jours: '',
  });
  const [resultatEffectif, setResultatEffectif] = useState<SimulationEffectifResponse | null>(
    initialSimulationEffectif,
  );
  const [enCoursEffectif, setEnCoursEffectif] = useState(false);
  const [erreurEffectif, setErreurEffectif] = useState<string | null>(null);

  const regimeActif = useMemo(
    () => regimes.find((r) => r.code === regimeCodeSelectionne) ?? null,
    [regimes, regimeCodeSelectionne],
  );
  const siteActif = useMemo(
    () => sitesActifs.find((s) => s.id === siteIdSelectionne) ?? null,
    [sitesActifs, siteIdSelectionne],
  );

  const actionsSupplementairesTT = useMemo(
    () =>
      objetType === 'TEMPS_TRAVAIL'
        ? actionsCatalogue.filter((a) => !CODES_ACTIONS_TT_PRINCIPALES.has(a.code))
        : [],
    [actionsCatalogue, objetType],
  );

  async function executerSimulation(variables: Record<string, unknown>) {
    setEnCours(true);
    setErreur(null);
    try {
      const res = await simulerReglesWorkflow(versionId, {
        variables,
        definition: definition ?? null,
      });
      setResultat(res);
    } catch (e) {
      setErreur(messageErreurWorkflow(e));
      setResultat(null);
    } finally {
      setEnCours(false);
    }
  }

  async function testerProfilTT(regimeCible: RegimeTravailResponse | null) {
    await executerSimulation(construireVariablesSimulation(regimeCible, unite));
  }

  async function testerPointage(overrides?: {
    site?: PresenceSite | null;
    typePointage?: string;
    enRetard?: boolean;
    retardMinutes?: number;
  }) {
    const vars = construireVariablesSimulationPointage({
      site: overrides?.site !== undefined ? overrides.site : siteActif,
      typePointage: overrides?.typePointage ?? typePointage,
      enRetard: overrides?.enRetard ?? enRetard,
      retardMinutes: overrides?.retardMinutes ?? retardMinutes,
      regime: regimeActif,
      unite,
    });
    await executerSimulation(vars);
  }

  async function comparerTousRegimes() {
    if (regimes.length === 0) return;
    setEnCours(true);
    setErreur(null);
    try {
      const lignes = await Promise.all(
        regimes.map(async (regime) => {
          const res = await simulerReglesWorkflow(versionId, {
            variables: construireVariablesSimulation(regime, unite),
            definition: definition ?? null,
          });
          return { regime, resultat: res };
        }),
      );
      setComparaisonRegimes(lignes);
    } catch (e) {
      setErreur(messageErreurWorkflow(e));
      setComparaisonRegimes(null);
    } finally {
      setEnCours(false);
    }
  }

  async function comparerTousSites() {
    if (sitesActifs.length === 0) return;
    setEnCours(true);
    setErreur(null);
    try {
      const lignes = await Promise.all(
        sitesActifs.map(async (site) => {
          const res = await simulerReglesWorkflow(versionId, {
            variables: construireVariablesSimulationPointage({
              site,
              typePointage,
              enRetard,
              retardMinutes,
              regime: regimeActif,
              unite,
            }),
            definition: definition ?? null,
          });
          return { site, resultat: res };
        }),
      );
      setComparaisonSites(lignes);
    } catch (e) {
      setErreur(messageErreurWorkflow(e));
      setComparaisonSites(null);
    } finally {
      setEnCours(false);
    }
  }

  async function simulerSurEffectifReel() {
    setEnCoursEffectif(true);
    setErreurEffectif(null);
    try {
      const variablesContexte = construireVariablesContexteDryRun({
        objetType,
        regime: regimeActif,
        site: siteActif,
        typePointage,
        unite,
        contexte: contexteScenario,
      });
      const res = await simulerEffectifReglesWorkflow(versionId, {
        definition: definition ?? null,
        variables_contexte: variablesContexte,
      });
      setResultatEffectif(res);
    } catch (e) {
      setErreurEffectif(messageErreurWorkflow(e));
      setResultatEffectif(null);
    } finally {
      setEnCoursEffectif(false);
    }
  }

  function renderCartesActionsGeneriques(actionsFinales: ActionsRegleMetier) {
    if (actionsCatalogue.length === 0) {
      const entrees = Object.entries(actionsFinales).filter(([, v]) => v !== undefined && v !== null && v !== '');
      if (entrees.length === 0) {
        return <p className="small muted">Aucune action surchargée : comportement standard appliqué.</p>;
      }
      return (
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))',
            gap: 12,
            marginBottom: 18,
          }}
        >
          {entrees.map(([k, v]) => (
            <div
              key={k}
              style={{
                border: '1px solid var(--border, #d8dee9)',
                borderRadius: 8,
                padding: 12,
                background: 'var(--bg-subtle, #f8fafc)',
              }}
            >
              <div className="small muted" style={{ marginBottom: 4 }}>{k}</div>
              <span className={`status status--${tonActionGenerique(v)}`}>
                {typeof v === 'boolean' ? (v ? 'Oui' : 'Non') : Array.isArray(v) ? v.join(', ') : String(v)}
              </span>
            </div>
          ))}
        </div>
      );
    }

    return (
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))',
          gap: 12,
          marginBottom: 18,
        }}
      >
        {actionsCatalogue.map((act) => {
          const v = actionsFinales[act.code];
          const defini = v !== undefined && v !== null && v !== '' && (!Array.isArray(v) || v.length > 0);
          const texte = defini ? formaterValeurAction(act, v) : 'Comportement standard';
          return (
            <div
              key={act.code}
              style={{
                border: '1px solid var(--border, #d8dee9)',
                borderRadius: 8,
                padding: 12,
                background: 'var(--bg-subtle, #f8fafc)',
              }}
            >
              <div className="small muted" style={{ marginBottom: 4 }}>
                {act.groupe ? `${act.groupe} · ` : ''}
                {act.libelle}
              </div>
              <span className={`status status--${defini ? tonActionGenerique(v) : 'neutral'}`}>{texte}</span>
            </div>
          );
        })}
      </div>
    );
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <section className="card">
        <h3 style={{ margin: '0 0 6px 0' }}>
          {estPointage ? 'Simuler un pointage en direct' : 'Simuler les règles en direct'}
        </h3>
        <p className="small muted" style={{ margin: '0 0 12px 0' }}>
          {estPointage
            ? 'Choisissez un site, un type de pointage et un contexte de retard pour vérifier quelles règles s’appliquent.'
            : 'Choisissez un régime de travail et, si besoin, une unité ou une qualification pour vérifier immédiatement quelles règles s’appliquent et quel sera le rendu dans le calcul et l’export Excel.'}
        </p>

        {modifie ? (
          <div className="alert alert--info" role="status" style={{ marginBottom: 12 }}>
            Simulation en direct sur vos modifications en cours (non enregistrées).
          </div>
        ) : null}

        {erreur ? <ErrorAlert>{erreur}</ErrorAlert> : null}

        {estPointage ? (
          <form
            onSubmit={(e) => {
              e.preventDefault();
              void testerPointage();
            }}
            style={{ display: 'flex', flexDirection: 'column', gap: 14 }}
          >
            {sitesActifs.length > 0 ? (
              <div>
                <div className="field-label" style={{ marginBottom: 6 }}>
                  Choix rapide d’un site
                </div>
                <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
                  {sitesActifs.map((s) => {
                    const sel = s.id === siteIdSelectionne;
                    return (
                      <button
                        key={s.id}
                        type="button"
                        className={`btn btn--sm ${sel ? 'btn--primary' : 'btn--secondary'}`}
                        aria-pressed={sel}
                        onClick={() => {
                          setSiteIdSelectionne(s.id);
                          void testerPointage({ site: s });
                        }}
                      >
                        {s.libelle}
                      </button>
                    );
                  })}
                </div>
              </div>
            ) : sitesChargement ? (
              <p className="small muted" style={{ margin: 0 }}>Chargement des sites de pointage…</p>
            ) : null}

            <div>
              <div className="field-label" style={{ marginBottom: 6 }}>
                Scénarios types rapides
              </div>
              <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
                <button
                  type="button"
                  className="btn btn--secondary btn--sm"
                  onClick={() => {
                    setTypePointage('ENTREE');
                    setEnRetard(false);
                    setRetardMinutes(0);
                    void testerPointage({ typePointage: 'ENTREE', enRetard: false, retardMinutes: 0 });
                  }}
                >
                  Entrée à l’heure
                </button>
                <button
                  type="button"
                  className="btn btn--secondary btn--sm"
                  onClick={() => {
                    setTypePointage('ENTREE');
                    setEnRetard(true);
                    setRetardMinutes(20);
                    void testerPointage({ typePointage: 'ENTREE', enRetard: true, retardMinutes: 20 });
                  }}
                >
                  Entrée en retard (20 min)
                </button>
                <button
                  type="button"
                  className="btn btn--secondary btn--sm"
                  onClick={() => {
                    setTypePointage('DEBUT_PAUSE');
                    setEnRetard(false);
                    void testerPointage({ typePointage: 'DEBUT_PAUSE', enRetard: false, retardMinutes: 0 });
                  }}
                >
                  Début pause
                </button>
                <button
                  type="button"
                  className="btn btn--secondary btn--sm"
                  onClick={() => {
                    setTypePointage('SORTIE');
                    setEnRetard(false);
                    void testerPointage({ typePointage: 'SORTIE', enRetard: false, retardMinutes: 0 });
                  }}
                >
                  Sortie
                </button>
              </div>
            </div>

            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(210px, 1fr))', gap: 12 }}>
              <div>
                <label className="field-label" htmlFor="sim-ptg-site">
                  Site de pointage
                </label>
                <select
                  id="sim-ptg-site"
                  className="field-input"
                  value={siteIdSelectionne}
                  onChange={(e) => setSiteIdSelectionne(e.target.value)}
                >
                  <option value="">Tous / aucun site sélectionné</option>
                  {sitesActifs.map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.libelle}
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="field-label" htmlFor="sim-ptg-type">
                  Type de pointage
                </label>
                <select
                  id="sim-ptg-type"
                  className="field-input"
                  value={typePointage}
                  onChange={(e) => setTypePointage(e.target.value)}
                >
                  {TYPES_POINTAGE_SCENARIOS.map((t) => (
                    <option key={t.code} value={t.code}>
                      {t.libelle}
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="field-label" htmlFor="sim-ptg-regime">
                  Régime de travail
                </label>
                <select
                  id="sim-ptg-regime"
                  className="field-input"
                  value={regimeCodeSelectionne}
                  onChange={(e) => setRegimeCodeSelectionne(e.target.value)}
                >
                  <option value="">Aucun régime sélectionné</option>
                  {regimes.map((r) => (
                    <option key={r.id || r.code} value={r.code}>
                      {r.libelle}
                    </option>
                  ))}
                </select>
              </div>
              <div style={{ display: 'flex', flexDirection: 'column', justifyContent: 'center', gap: 6 }}>
                <label
                  htmlFor="sim-ptg-retard"
                  style={{ display: 'inline-flex', alignItems: 'center', gap: 8, cursor: 'pointer', fontWeight: 600 }}
                >
                  <input
                    id="sim-ptg-retard"
                    type="checkbox"
                    checked={enRetard}
                    onChange={(e) => setEnRetard(e.target.checked)}
                  />
                  <span>En retard</span>
                </label>
                {enRetard ? (
                  <input
                    id="sim-ptg-retard-min"
                    type="number"
                    min={0}
                    max={720}
                    step={1}
                    aria-label="Minutes de retard"
                    className="field-input"
                    value={retardMinutes}
                    onChange={(e) => setRetardMinutes(Math.max(0, Number(e.target.value) || 0))}
                  />
                ) : null}
              </div>
              <div>
                <label className="field-label" htmlFor="sim-ptg-direction">
                  Direction (facultatif)
                </label>
                <input
                  id="sim-ptg-direction"
                  className="field-input"
                  value={unite.direction}
                  onChange={(e) => setUnite((u) => ({ ...u, direction: e.target.value }))}
                />
              </div>
              <div>
                <label className="field-label" htmlFor="sim-ptg-departement">
                  Département (facultatif)
                </label>
                <input
                  id="sim-ptg-departement"
                  className="field-input"
                  value={unite.departement}
                  onChange={(e) => setUnite((u) => ({ ...u, departement: e.target.value }))}
                />
              </div>
              <div>
                <label className="field-label" htmlFor="sim-ptg-service">
                  Service (facultatif)
                </label>
                <input
                  id="sim-ptg-service"
                  className="field-input"
                  value={unite.service}
                  onChange={(e) => setUnite((u) => ({ ...u, service: e.target.value }))}
                />
              </div>
            </div>

            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              <button type="submit" id="btn-tester-pointage" className="btn btn--primary" disabled={enCours}>
                {enCours ? 'Simulation…' : 'Tester ce pointage'}
              </button>
              {sitesActifs.length > 1 ? (
                <button
                  type="button"
                  id="btn-comparer-sites"
                  className="btn btn--secondary"
                  disabled={enCours}
                  onClick={() => void comparerTousSites()}
                >
                  Comparer tous les sites
                </button>
              ) : null}
            </div>
          </form>
        ) : (
          <form
            onSubmit={(e) => {
              e.preventDefault();
              void testerProfilTT(estTempsTravail ? regimeActif : null);
            }}
            style={{ display: 'flex', flexDirection: 'column', gap: 14 }}
          >
            {estTempsTravail && regimes.length > 0 ? (
              <div>
                <div className="field-label" style={{ marginBottom: 6 }}>
                  Choix rapide d’un régime
                </div>
                <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
                  {regimes.map((r) => {
                    const selectionne = r.code === regimeCodeSelectionne;
                    return (
                      <button
                        key={r.id || r.code}
                        type="button"
                        className={`btn btn--sm ${selectionne ? 'btn--primary' : 'btn--secondary'}`}
                        aria-pressed={selectionne}
                        onClick={() => {
                          setRegimeCodeSelectionne(r.code);
                          void testerProfilTT(r);
                        }}
                      >
                        {r.libelle}
                      </button>
                    );
                  })}
                </div>
              </div>
            ) : estTempsTravail && regimesChargement ? (
              <p className="small muted" style={{ margin: 0 }}>Chargement des régimes de travail…</p>
            ) : null}

            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(210px, 1fr))', gap: 12 }}>
              {estTempsTravail ? (
                <div>
                  <label className="field-label" htmlFor="sim-regle-regime">
                    Régime de travail
                  </label>
                  <select
                    id="sim-regle-regime"
                    className="field-input"
                    value={regimeCodeSelectionne}
                    onChange={(e) => setRegimeCodeSelectionne(e.target.value)}
                  >
                    <option value="">Aucun régime sélectionné</option>
                    {regimes.map((r) => (
                      <option key={r.id || r.code} value={r.code}>
                        {r.libelle}
                      </option>
                    ))}
                  </select>
                </div>
              ) : null}
              <div>
                <label className="field-label" htmlFor="sim-regle-direction">
                  Direction (facultatif)
                </label>
                <input
                  id="sim-regle-direction"
                  className="field-input"
                  value={unite.direction}
                  onChange={(e) => setUnite((u) => ({ ...u, direction: e.target.value }))}
                />
              </div>
              <div>
                <label className="field-label" htmlFor="sim-regle-departement">
                  Département (facultatif)
                </label>
                <input
                  id="sim-regle-departement"
                  className="field-input"
                  value={unite.departement}
                  onChange={(e) => setUnite((u) => ({ ...u, departement: e.target.value }))}
                />
              </div>
              <div>
                <label className="field-label" htmlFor="sim-regle-service">
                  Service (facultatif)
                </label>
                <input
                  id="sim-regle-service"
                  className="field-input"
                  value={unite.service}
                  onChange={(e) => setUnite((u) => ({ ...u, service: e.target.value }))}
                />
              </div>
              <div>
                <label className="field-label" htmlFor="sim-regle-qualification">
                  Qualification (facultatif)
                </label>
                <input
                  id="sim-regle-qualification"
                  className="field-input"
                  value={unite.qualification}
                  onChange={(e) => setUnite((u) => ({ ...u, qualification: e.target.value }))}
                />
              </div>
              <div>
                <label className="field-label" htmlFor="sim-regle-affectation">
                  Affectation (facultatif)
                </label>
                <input
                  id="sim-regle-affectation"
                  className="field-input"
                  value={unite.affectation}
                  onChange={(e) => setUnite((u) => ({ ...u, affectation: e.target.value }))}
                />
              </div>
            </div>

            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              <button type="submit" id="btn-tester-profil" className="btn btn--primary" disabled={enCours}>
                {enCours ? 'Simulation…' : 'Tester ce profil'}
              </button>
              {estTempsTravail && regimes.length > 1 ? (
                <button
                  type="button"
                  id="btn-comparer-regimes"
                  className="btn btn--secondary"
                  disabled={enCours}
                  onClick={() => void comparerTousRegimes()}
                >
                  Comparer tous les régimes
                </button>
              ) : null}
            </div>
          </form>
        )}
      </section>

      {enCours ? <LoadingState label="Évaluation des règles en cours…" /> : null}

      {resultat && !enCours ? (
        <section className="card" aria-label="Résultat de la simulation">
          <div
            style={{
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center',
              gap: 12,
              flexWrap: 'wrap',
              marginBottom: 14,
            }}
          >
            <div>
              <h4 style={{ margin: '0 0 4px 0' }}>Résultat appliqué</h4>
              <div className="small muted">
                {estPointage
                  ? siteActif
                    ? `Site testé : ${siteActif.libelle}`
                    : 'Pointage sans site spécifique'
                  : estTempsTravail
                    ? regimeActif
                      ? `Régime testé : ${regimeActif.libelle}`
                      : 'Profil sans régime sélectionné'
                    : 'Simulation de scénario'}
                {' · '}
                Mode : {resultat.mode_evaluation === 'CUMULATIVE' ? 'Cumulatif' : 'Première correspondance'}
              </div>
            </div>
            <span className={`status status--${resultat.utilise_defaut ? 'neutral' : 'success'}`}>
              {resultat.utilise_defaut
                ? 'Règle par défaut (SINON)'
                : `Règle appliquée : ${libelleReglesAppliquees(resultat)}`}
            </span>
          </div>

          {objetType === 'TEMPS_TRAVAIL' ? (
            <div
              style={{
                display: 'grid',
                gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))',
                gap: 12,
                marginBottom: 18,
              }}
            >
              {[
                { label: 'Jours fériés (calcul)', ...resumeActionJfCalcul(resultat.actions_finales) },
                { label: 'Jours fériés (Export Excel)', ...resumeActionJfExcel(resultat.actions_finales) },
                { label: 'Heures supplémentaires', ...resumeActionHeuresSup(resultat.actions_finales) },
                { label: 'Export Excel', ...resumeActionExportExcel(resultat.actions_finales) },
              ].map((carte) => (
                <div
                  key={carte.label}
                  style={{
                    border: '1px solid var(--border, #d8dee9)',
                    borderRadius: 8,
                    padding: 12,
                    background: 'var(--bg-subtle, #f8fafc)',
                  }}
                >
                  <div className="small muted" style={{ marginBottom: 4 }}>
                    {carte.label}
                  </div>
                  <span className={`status status--${carte.ton}`}>{carte.texte}</span>
                </div>
              ))}

              <div
                style={{
                  border: '1px solid var(--border, #d8dee9)',
                  borderRadius: 8,
                  padding: 12,
                  background: 'var(--bg-subtle, #f8fafc)',
                }}
              >
                <div className="small muted" style={{ marginBottom: 4 }}>
                  Seuil jour travaillé
                </div>
                <strong>{resumeSeuilJourTravaille(resultat.actions_finales)}</strong>
              </div>

              <div
                style={{
                  border: '1px solid var(--border, #d8dee9)',
                  borderRadius: 8,
                  padding: 12,
                  background: 'var(--bg-subtle, #f8fafc)',
                }}
              >
                <div className="small muted" style={{ marginBottom: 4 }}>
                  Observation Excel
                </div>
                <strong>{resultat.actions_finales.observation_excel || 'Aucune'}</strong>
              </div>

              {actionsSupplementairesTT.map((act) => {
                const v = resultat.actions_finales[act.code];
                const defini = v !== undefined && v !== null && v !== '';
                return (
                  <div
                    key={act.code}
                    style={{
                      border: '1px solid var(--border, #d8dee9)',
                      borderRadius: 8,
                      padding: 12,
                      background: 'var(--bg-subtle, #f8fafc)',
                    }}
                  >
                    <div className="small muted" style={{ marginBottom: 4 }}>
                      {act.libelle}
                    </div>
                    <span className={`status status--${defini ? tonActionGenerique(v) : 'neutral'}`}>
                      {defini ? formaterValeurAction(act, v) : 'Selon le régime'}
                    </span>
                  </div>
                );
              })}
            </div>
          ) : (
            renderCartesActionsGeneriques(resultat.actions_finales)
          )}

          <h4 style={{ margin: '0 0 8px 0' }}>Détail des règles évaluées</h4>
          {resultat.regles_evaluees.length === 0 ? (
            <p className="small muted" style={{ margin: 0 }}>
              Aucune règle conditionnelle : la règle par défaut (SINON) est appliquée.
            </p>
          ) : (
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Règle</th>
                    <th>État</th>
                    <th>Correspondance</th>
                    <th>Décision</th>
                  </tr>
                </thead>
                <tbody>
                  {resultat.regles_evaluees.map((r) => (
                    <tr key={r.code}>
                      <td>
                        <strong>{r.libelle}</strong>
                        <div className="small muted">{r.code}</div>
                      </td>
                      <td>
                        <span className={`status status--${r.active ? 'success' : 'neutral'}`}>
                          {r.active ? 'Active' : 'Désactivée'}
                        </span>
                      </td>
                      <td>
                        {!r.active ? (
                          <span className="muted small">Non évaluée</span>
                        ) : r.correspond ? (
                          <span className="status status--success">Correspond</span>
                        ) : (
                          <span className="status status--neutral">Ne correspond pas</span>
                        )}
                      </td>
                      <td>
                        {r.appliquee ? (
                          <span className="status status--success">Appliquée</span>
                        ) : (
                          <span className="status status--neutral">Ignorée</span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      ) : null}

      {estTempsTravail && comparaisonRegimes && !enCours ? (
        <section className="card" aria-label="Comparaison entre tous les régimes">
          <h4 style={{ margin: '0 0 10px 0' }}>Comparaison par régime</h4>
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Régime</th>
                  <th>Règle appliquée</th>
                  <th>JF (calcul)</th>
                  <th>JF (Excel)</th>
                  <th>Heures sup</th>
                  <th>Export Excel</th>
                </tr>
              </thead>
              <tbody>
                {comparaisonRegimes.map(({ regime, resultat: res }) => {
                  const jfCalc = resumeActionJfCalcul(res.actions_finales);
                  const jfExcel = resumeActionJfExcel(res.actions_finales);
                  const hs = resumeActionHeuresSup(res.actions_finales);
                  const exp = resumeActionExportExcel(res.actions_finales);
                  return (
                    <tr key={regime.id || regime.code}>
                      <td><strong>{regime.libelle}</strong></td>
                      <td>{libelleReglesAppliquees(res)}</td>
                      <td><span className={`status status--${jfCalc.ton}`}>{jfCalc.texte}</span></td>
                      <td><span className={`status status--${jfExcel.ton}`}>{jfExcel.texte}</span></td>
                      <td><span className={`status status--${hs.ton}`}>{hs.texte}</span></td>
                      <td><span className={`status status--${exp.ton}`}>{exp.texte}</span></td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </section>
      ) : null}

      {estPointage && comparaisonSites && !enCours ? (
        <section className="card" aria-label="Comparaison entre tous les sites">
          <h4 style={{ margin: '0 0 10px 0' }}>Comparaison par site</h4>
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Site</th>
                  <th>Règle appliquée</th>
                  {actionsCatalogue.slice(0, 4).map((act) => (
                    <th key={act.code}>{act.libelle}</th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {comparaisonSites.map(({ site, resultat: res }) => (
                  <tr key={site.id}>
                    <td><strong>{site.libelle}</strong></td>
                    <td>{libelleReglesAppliquees(res)}</td>
                    {actionsCatalogue.slice(0, 4).map((act) => {
                      const v = res.actions_finales[act.code];
                      const defini = v !== undefined && v !== null && v !== '';
                      return (
                        <td key={act.code}>
                          <span className={`status status--${defini ? tonActionGenerique(v) : 'neutral'}`}>
                            {defini ? formaterValeurAction(act, v) : 'Standard'}
                          </span>
                        </td>
                      );
                    })}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      ) : null}

      {/* Dry-Run sur l'effectif réel (Lot R3, D-P45) */}
      <section className="card" aria-label="Prévisualisation sur l’effectif réel">
        <div
          style={{
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'flex-start',
            gap: 12,
            flexWrap: 'wrap',
            marginBottom: 12,
          }}
        >
          <div>
            <h3 style={{ margin: '0 0 4px 0' }}>Prévisualisation sur l’effectif réel (Dry-Run)</h3>
            <p className="small muted" style={{ margin: 0 }}>
              Mesurez l’impact de vos règles (même non enregistrées) sur l’ensemble des collaborateurs actifs avant publication.
            </p>
          </div>
          <button
            type="button"
            id="btn-simuler-effectif"
            className="btn btn--primary"
            disabled={enCoursEffectif}
            onClick={() => void simulerSurEffectifReel()}
          >
            {enCoursEffectif ? 'Analyse en cours…' : 'Simuler sur l’effectif réel'}
          </button>
        </div>

        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))',
            gap: 12,
            marginBottom: 14,
          }}
        >
          {objetType === 'REGLES_CONGES' ? (
            <div>
              <label className="field-label" htmlFor="dryrun-type-conge">
                Type de congé (scénario)
              </label>
              <input
                id="dryrun-type-conge"
                className="field-input"
                placeholder="ex. ANNUEL, MALADIE"
                value={contexteScenario.type_conge}
                onChange={(e) => setContexteScenario((c) => ({ ...c, type_conge: e.target.value.toUpperCase() }))}
              />
            </div>
          ) : null}
          {objetType === 'REGLES_DOCUMENTS' ? (
            <div>
              <label className="field-label" htmlFor="dryrun-type-document">
                Type de document (scénario)
              </label>
              <input
                id="dryrun-type-document"
                className="field-input"
                placeholder="ex. ATTESTATION_TRAVAIL"
                value={contexteScenario.type_document}
                onChange={(e) => setContexteScenario((c) => ({ ...c, type_document: e.target.value.toUpperCase() }))}
              />
            </div>
          ) : null}
          {objetType === 'REGLES_EVALUATIONS' ? (
            <div>
              <label className="field-label" htmlFor="dryrun-type-campagne">
                Type de campagne (scénario)
              </label>
              <select
                id="dryrun-type-campagne"
                className="field-input"
                value={contexteScenario.type_campagne}
                onChange={(e) => setContexteScenario((c) => ({ ...c, type_campagne: e.target.value }))}
              >
                <option value="">Toutes les campagnes</option>
                <option value="SEMESTRIELLE">{libelleValeurListeCatalogue('SEMESTRIELLE')}</option>
                <option value="ANNUELLE">{libelleValeurListeCatalogue('ANNUELLE')}</option>
                <option value="TRIMESTRIELLE">{libelleValeurListeCatalogue('TRIMESTRIELLE')}</option>
              </select>
            </div>
          ) : null}
          {objetType === 'REGLES_FORMATIONS' ? (
            <>
              <div>
                <label className="field-label" htmlFor="dryrun-cout-estime">
                  Coût estimé (scénario)
                </label>
                <input
                  id="dryrun-cout-estime"
                  type="number"
                  min={0}
                  step={10}
                  className="field-input"
                  placeholder="ex. 1200"
                  value={contexteScenario.cout_estime}
                  onChange={(e) => setContexteScenario((c) => ({ ...c, cout_estime: e.target.value }))}
                />
              </div>
              <div>
                <label className="field-label" htmlFor="dryrun-origine">
                  Origine de la demande
                </label>
                <select
                  id="dryrun-origine"
                  className="field-input"
                  value={contexteScenario.origine}
                  onChange={(e) => setContexteScenario((c) => ({ ...c, origine: e.target.value }))}
                >
                  <option value="">Non précisée</option>
                  <option value="RESPONSABLE_OPERATIONNEL">
                    {libelleValeurListeCatalogue('RESPONSABLE_OPERATIONNEL')}
                  </option>
                  <option value="CHEF_DEPARTEMENT">
                    {libelleValeurListeCatalogue('CHEF_DEPARTEMENT')}
                  </option>
                </select>
              </div>
              <div>
                <label className="field-label" htmlFor="dryrun-nb-formations-annee">
                  Formations déjà suivies (année)
                </label>
                <input
                  id="dryrun-nb-formations-annee"
                  type="number"
                  min={0}
                  step={1}
                  className="field-input"
                  placeholder="ex. 1"
                  value={contexteScenario.nb_formations_annee}
                  onChange={(e) => setContexteScenario((c) => ({ ...c, nb_formations_annee: e.target.value }))}
                />
              </div>
              <div>
                <label className="field-label" htmlFor="dryrun-duree-jours">
                  Durée estimée (jours)
                </label>
                <input
                  id="dryrun-duree-jours"
                  type="number"
                  min={0}
                  step={0.5}
                  className="field-input"
                  placeholder="ex. 3"
                  value={contexteScenario.duree_jours}
                  onChange={(e) => setContexteScenario((c) => ({ ...c, duree_jours: e.target.value }))}
                />
              </div>
            </>
          ) : null}
        </div>

        {erreurEffectif ? <ErrorAlert>{erreurEffectif}</ErrorAlert> : null}
        {enCoursEffectif ? <LoadingState label="Analyse de l’effectif réel en cours…" /> : null}

        {resultatEffectif && !enCoursEffectif ? (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
            <div
              style={{
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                flexWrap: 'wrap',
                gap: 8,
                padding: '10px 12px',
                borderRadius: 8,
                background: 'var(--bg-subtle, #f8fafc)',
                border: '1px solid var(--border, #e2e8f0)',
              }}
            >
              <div>
                Analyse sur <strong>{resultatEffectif.total_evalues}</strong> collaborateur(s) actif(s)
              </div>
              <span className="status status--neutral">
                Mode : {resultatEffectif.mode_evaluation === 'CUMULATIVE' ? 'Cumulatif' : 'Première correspondance'}
              </span>
            </div>

            {resultatEffectif.repartition.length === 0 ? (
              <p className="small muted" style={{ margin: 0 }}>
                Aucun collaborateur actif trouvé pour cette prévisualisation.
              </p>
            ) : (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                {resultatEffectif.repartition.map((ligne) => {
                  const pct = Math.max(0, Math.min(100, Number(ligne.pourcentage) || 0));
                  const pctTexte = pct.toLocaleString('fr-FR', { maximumFractionDigits: 1 });
                  const synthese = synthetiserActionsRegle(ligne.actions_finales, actionsCatalogue);
                  return (
                    <div
                      key={`${ligne.cle_regle}-${ligne.utilise_defaut ? 'def' : 'reg'}`}
                      style={{
                        border: '1px solid var(--border, #e2e8f0)',
                        borderRadius: 8,
                        padding: 12,
                        background: '#ffffff',
                        display: 'flex',
                        flexDirection: 'column',
                        gap: 8,
                      }}
                    >
                      <div
                        style={{
                          display: 'flex',
                          justifyContent: 'space-between',
                          alignItems: 'center',
                          flexWrap: 'wrap',
                          gap: 8,
                        }}
                      >
                        <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                          <strong>{ligne.libelle_regle || ligne.cle_regle}</strong>
                          {ligne.utilise_defaut ? (
                            <span className="status status--neutral">SINON</span>
                          ) : null}
                        </div>
                        <div className="small">
                          <strong>{ligne.nb_collaborateurs}</strong> collaborateur(s) · <strong>{pctTexte} %</strong>
                        </div>
                      </div>

                      <div
                        role="progressbar"
                        aria-label={`Répartition pour ${ligne.libelle_regle || ligne.cle_regle}`}
                        aria-valuenow={pct}
                        aria-valuemin={0}
                        aria-valuemax={100}
                        style={{
                          width: '100%',
                          height: 10,
                          borderRadius: 999,
                          background: '#e2e8f0',
                          overflow: 'hidden',
                        }}
                      >
                        <div
                          style={{
                            width: `${pct}%`,
                            height: '100%',
                            borderRadius: 999,
                            background: ligne.utilise_defaut ? '#64748b' : '#2563eb',
                          }}
                        />
                      </div>

                      {ligne.exemples_noms.length > 0 ? (
                        <div className="small muted">
                          Exemples : <span>{ligne.exemples_noms.join(', ')}</span>
                        </div>
                      ) : null}

                      {synthese.length > 0 ? (
                        <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }}>
                          {synthese.map((item) => (
                            <span key={item} className="status status--neutral" style={{ fontSize: '0.78rem' }}>
                              {item}
                            </span>
                          ))}
                        </div>
                      ) : null}
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        ) : null}
      </section>
    </div>
  );
}
