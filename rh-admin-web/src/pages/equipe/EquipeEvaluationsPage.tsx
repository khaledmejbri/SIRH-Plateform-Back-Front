import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  getEvaluationsManager,
  messageEquipeErreur,
  type EvaluationMobileItem,
} from '../../api/equipePortailApi';
import { EmptyState, ErrorAlert, LoadingState, PageHeader } from '../../components/ui';
import { formatDate, TIRET } from '../../utils/format';

function sansAccents(s: string): string {
  return s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();
}

type Props = {
  initialEvaluations?: EvaluationMobileItem[];
};

export default function EquipeEvaluationsPage({ initialEvaluations }: Props = {}) {
  const [evaluations, setEvaluations] = useState<EvaluationMobileItem[]>(initialEvaluations ?? []);
  const [loading, setLoading] = useState(!initialEvaluations);
  const [erreur, setErreur] = useState<string | null>(null);

  const [recherche, setRecherche] = useState('');
  const [statutFiltre, setStatutFiltre] = useState<'A_NOTER' | 'VALIDEE' | 'TOUTES'>('TOUTES');
  const [campagneFiltre, setCampagneFiltre] = useState('');

  const monteRef = useRef(true);
  useEffect(() => {
    monteRef.current = true;
    return () => {
      monteRef.current = false;
    };
  }, []);

  const charger = useCallback(async () => {
    setLoading(true);
    setErreur(null);
    try {
      const liste = await getEvaluationsManager();
      if (!monteRef.current) return;
      setEvaluations(liste);
    } catch (e) {
      if (!monteRef.current) return;
      setErreur(messageEquipeErreur(e, 'Impossible de charger les évaluations de votre équipe.'));
    } finally {
      if (monteRef.current) setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (!initialEvaluations) void charger();
  }, [charger, initialEvaluations]);

  const campagnes = useMemo(() => {
    const s = new Set<string>();
    for (const e of evaluations) {
      if (e.campaignNom) s.add(e.campaignNom);
    }
    return [...s].sort((a, b) => a.localeCompare(b, 'fr'));
  }, [evaluations]);

  const stats = useMemo(() => {
    let enAttenteCollab = 0;
    let pretesANoter = 0;
    let validees = 0;
    for (const e of evaluations) {
      if (e.validationSuperieurLe) validees += 1;
      else if (e.validationCollaborateurLe) pretesANoter += 1;
      else enAttenteCollab += 1;
    }
    return { total: evaluations.length, enAttenteCollab, pretesANoter, validees };
  }, [evaluations]);

  const filtres = useMemo(() => {
    const q = sansAccents(recherche.trim());
    return evaluations.filter((e) => {
      if (statutFiltre === 'A_NOTER' && e.validationSuperieurLe) return false;
      if (statutFiltre === 'VALIDEE' && !e.validationSuperieurLe) return false;
      if (campagneFiltre && e.campaignNom !== campagneFiltre) return false;
      if (!q) return true;
      const cible = sansAccents(
        [e.collaborateurNom, e.collaborateurPoste, e.campaignNom, e.familleMetierLibelle]
          .filter(Boolean)
          .join(' '),
      );
      return cible.includes(q);
    });
  }, [campagneFiltre, evaluations, recherche, statutFiltre]);

  return (
    <div className="page">
      <PageHeader
        title="Évaluations"
        lead="Consultez les auto-évaluations de votre équipe, notez les compétences et validez les évaluations."
      />

      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))',
          gap: 12,
          marginBottom: 18,
        }}
      >
        <div className="card" style={{ padding: 14 }}>
          <div className="small muted">Total évaluations</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, marginTop: 4 }}>{stats.total}</div>
        </div>
        <div className="card" style={{ padding: 14 }}>
          <div className="small muted">En attente collaborateur</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, marginTop: 4 }}>{stats.enAttenteCollab}</div>
        </div>
        <div className="card" style={{ padding: 14 }}>
          <div className="small muted">Prêtes à noter / valider</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, marginTop: 4 }}>{stats.pretesANoter}</div>
        </div>
        <div className="card" style={{ padding: 14 }}>
          <div className="small muted">Validées</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, marginTop: 4 }}>{stats.validees}</div>
        </div>
      </div>

      {loading ? <LoadingState /> : null}
      {erreur ? (
        <ErrorAlert>
          {erreur}{' '}
          <button type="button" className="btn btn--secondary btn--sm" onClick={() => void charger()}>
            Réessayer
          </button>
        </ErrorAlert>
      ) : null}

      {!loading && !erreur && evaluations.length === 0 ? (
        <EmptyState title="Aucune évaluation dans votre périmètre">
          Les évaluations de votre équipe apparaîtront ici dès l’activation d’une campagne.
        </EmptyState>
      ) : null}

      {!loading && !erreur && evaluations.length > 0 ? (
        <div className="panel" style={{ padding: 16 }}>
          <div style={{ display: 'flex', flexWrap: 'wrap', gap: 12, marginBottom: 14, alignItems: 'flex-end' }}>
            <div style={{ flex: '1 1 240px' }}>
              <label className="field-label" htmlFor="eval-ro-recherche">Rechercher</label>
              <input
                id="eval-ro-recherche"
                type="search"
                className="field-input"
                placeholder="Collaborateur, campagne…"
                value={recherche}
                onChange={(e) => setRecherche(e.target.value)}
              />
            </div>

            <div style={{ minWidth: 180 }}>
              <label className="field-label" htmlFor="eval-ro-statut">Statut</label>
              <select
                id="eval-ro-statut"
                className="field-input"
                value={statutFiltre}
                onChange={(e) => setStatutFiltre(e.target.value as 'A_NOTER' | 'VALIDEE' | 'TOUTES')}
              >
                <option value="TOUTES">Toutes</option>
                <option value="A_NOTER">À noter / en cours</option>
                <option value="VALIDEE">Validées</option>
              </select>
            </div>

            {campagnes.length > 1 ? (
              <div style={{ minWidth: 200 }}>
                <label className="field-label" htmlFor="eval-ro-campagne">Campagne</label>
                <select
                  id="eval-ro-campagne"
                  className="field-input"
                  value={campagneFiltre}
                  onChange={(e) => setCampagneFiltre(e.target.value)}
                >
                  <option value="">Toutes les campagnes</option>
                  {campagnes.map((c) => (
                    <option key={c} value={c}>{c}</option>
                  ))}
                </select>
              </div>
            ) : null}
          </div>

          {filtres.length === 0 ? (
            <EmptyState
              title="Aucun résultat"
              action={
                <button
                  type="button"
                  className="btn btn--secondary"
                  onClick={() => { setRecherche(''); setStatutFiltre('TOUTES'); setCampagneFiltre(''); }}
                >
                  Réinitialiser
                </button>
              }
            />
          ) : (
            <div className="table-wrap">
              <table className="data-table">
                <thead>
                  <tr>
                    <th scope="col">Campagne</th>
                    <th scope="col">Collaborateur</th>
                    <th scope="col">Profil</th>
                    <th scope="col">Étape actuelle</th>
                    <th scope="col">Statut</th>
                    <th scope="col">Score /20</th>
                    <th scope="col">Validations</th>
                    <th scope="col">Action</th>
                  </tr>
                </thead>
                <tbody>
                  {filtres.map((e) => (
                    <tr key={e.identifiant}>
                      <td>{e.campaignNom}</td>
                      <td>
                        <Link to={`/app/equipe/${encodeURIComponent(e.collaborateurIdentifiant)}`}>
                          <strong>{e.collaborateurNom}</strong>
                        </Link>
                        {e.collaborateurPoste ? (
                          <div className="small muted">{e.collaborateurPoste}</div>
                        ) : null}
                      </td>
                      <td>
                        {[e.familleMetierLibelle, e.niveauSenioriteLibelle].filter(Boolean).join(' · ') || TIRET}
                      </td>
                      <td>{e.etapeActuelle}</td>
                      <td>
                        <span className={`badge ${e.validationSuperieurLe ? 'badge--success' : 'badge--info'}`}>
                          {e.statut}
                        </span>
                      </td>
                      <td>{e.scoreSur20 != null ? `${e.scoreSur20} / 20` : TIRET}</td>
                      <td className="small">
                        <div>Collab. : {e.validationCollaborateurLe ? formatDate(e.validationCollaborateurLe) : 'En attente'}</div>
                        <div>Resp. : {e.validationSuperieurLe ? formatDate(e.validationSuperieurLe) : 'En attente'}</div>
                      </td>
                      <td>
                        <Link
                          className="btn btn--primary btn--sm"
                          to={`/app/equipe/evaluations/${encodeURIComponent(e.identifiant)}`}
                        >
                          Noter / Consulter
                        </Link>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      ) : null}
    </div>
  );
}
