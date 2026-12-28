import { useMemo, useState } from 'react';
import type { RegimeTravailResponse } from '../../api/regimesApi';
import {
  messageErreurWorkflow,
  simulerReglesWorkflow,
  type ActionsTempsTravail,
  type DefinitionWorkflow,
  type SimulationReglesResponse,
} from '../../api/workflowApi';
import { ErrorAlert, LoadingState } from '../../components/ui';
import { LIBELLES_CELLULE_JF_EXCLU } from './PanneauReglesMetier';

export type PropsPanneauSimulationRegles = {
  versionId: string;
  definition: DefinitionWorkflow | null;
  regimes: RegimeTravailResponse[];
  regimesChargement?: boolean;
  modifie?: boolean;
  initialResultat?: SimulationReglesResponse | null;
};

type ChampsUnite = {
  direction: string;
  departement: string;
  service: string;
  qualification: string;
  affectation: string;
};

type LigneComparaison = {
  regime: RegimeTravailResponse;
  resultat: SimulationReglesResponse;
};

/** Construit le dictionnaire de variables envoyées à `POST .../simuler-regles`. */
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

export function resumeActionJfCalcul(actions: ActionsTempsTravail): { texte: string; ton: 'success' | 'warning' | 'neutral' } {
  if (actions.comptabiliser_jour_ferie === true) {
    return { texte: 'Comptabilisés (crédités)', ton: 'success' };
  }
  if (actions.comptabiliser_jour_ferie === false) {
    return { texte: 'Non comptabilisés (0 h)', ton: 'warning' };
  }
  return { texte: 'Selon le régime', ton: 'neutral' };
}

export function resumeActionJfExcel(actions: ActionsTempsTravail): { texte: string; ton: 'success' | 'warning' | 'neutral' } {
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

export function resumeActionHeuresSup(actions: ActionsTempsTravail): { texte: string; ton: 'success' | 'warning' | 'neutral' } {
  if (actions.generer_heures_sup === true) return { texte: 'Activées', ton: 'success' };
  if (actions.generer_heures_sup === false) return { texte: 'Désactivées', ton: 'warning' };
  return { texte: 'Selon le régime', ton: 'neutral' };
}

export function resumeActionExportExcel(actions: ActionsTempsTravail): { texte: string; ton: 'success' | 'danger' | 'neutral' } {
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

/** Simulateur en direct des règles métier `TEMPS_TRAVAIL` (fonctionne avant enregistrement/publication). */
export default function PanneauSimulationRegles({
  versionId,
  definition,
  regimes,
  regimesChargement = false,
  modifie = false,
  initialResultat = null,
}: PropsPanneauSimulationRegles) {
  const [regimeCodeSelectionne, setRegimeCodeSelectionne] = useState<string>(() => regimes[0]?.code ?? '');
  const [unite, setUnite] = useState<ChampsUnite>({
    direction: '',
    departement: '',
    service: '',
    qualification: '',
    affectation: '',
  });
  const [resultat, setResultat] = useState<SimulationReglesResponse | null>(initialResultat);
  const [comparaison, setComparaison] = useState<LigneComparaison[] | null>(null);
  const [enCours, setEnCours] = useState(false);
  const [erreur, setErreur] = useState<string | null>(null);

  const regimeActif = useMemo(
    () => regimes.find((r) => r.code === regimeCodeSelectionne) ?? null,
    [regimes, regimeCodeSelectionne],
  );

  async function testerProfil(regimeCible: RegimeTravailResponse | null) {
    setEnCours(true);
    setErreur(null);
    try {
      const variables = construireVariablesSimulation(regimeCible, unite);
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
      setComparaison(lignes);
    } catch (e) {
      setErreur(messageErreurWorkflow(e));
      setComparaison(null);
    } finally {
      setEnCours(false);
    }
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
      <section className="card">
        <h3 style={{ margin: '0 0 6px 0' }}>Simuler les règles en direct</h3>
        <p className="small muted" style={{ margin: '0 0 12px 0' }}>
          Choisissez un régime de travail et, si besoin, une unité ou une qualification pour vérifier immédiatement quelles règles s’appliquent et quel sera le rendu dans le calcul et l’export Excel.
        </p>

        {modifie ? (
          <div className="alert alert--info" role="status" style={{ marginBottom: 12 }}>
            Simulation en direct sur vos modifications en cours (non enregistrées).
          </div>
        ) : null}

        {erreur ? <ErrorAlert>{erreur}</ErrorAlert> : null}

        <form
          onSubmit={(e) => {
            e.preventDefault();
            void testerProfil(regimeActif);
          }}
          style={{ display: 'flex', flexDirection: 'column', gap: 14 }}
        >
          {regimes.length > 0 ? (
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
                        void testerProfil(r);
                      }}
                    >
                      {r.libelle}
                    </button>
                  );
                })}
              </div>
            </div>
          ) : regimesChargement ? (
            <p className="small muted" style={{ margin: 0 }}>Chargement des régimes de travail…</p>
          ) : null}

          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(210px, 1fr))', gap: 12 }}>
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
            {regimes.length > 1 ? (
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
      </section>

      {enCours ? <LoadingState label="Évaluation des règles en cours…" /> : null}

      {resultat && !enCours ? (
        <section className="card" aria-label="Résultat de la simulation">
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, flexWrap: 'wrap', marginBottom: 14 }}>
            <div>
              <h4 style={{ margin: '0 0 4px 0' }}>Résultat appliqué</h4>
              <div className="small muted">
                {regimeActif ? `Régime testé : ${regimeActif.libelle}` : 'Profil sans régime sélectionné'}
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
          </div>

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

      {comparaison && !enCours ? (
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
                {comparaison.map(({ regime, resultat: res }) => {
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
    </div>
  );
}
