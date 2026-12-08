import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  getEquipeCollaborateurs,
  messageRegimeErreur,
  type MembreEquipeRegime,
} from '../../api/regimesApi';
import AffectationRegimeModal from '../../components/AffectationRegimeModal';
import { EmptyState, LoadingState, PageHeader } from '../../components/ui';
import { formatDate, formatNombre } from '../../utils/format';

function sansAccents(s: string): string {
  return s
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase();
}

function nomAffiche(m: MembreEquipeRegime): string {
  if (m.nom_complet) return m.nom_complet;
  return [m.prenom, m.nom].filter(Boolean).join(' ').trim() || 'Collaborateur';
}

function libelleRegimeCourt(r: MembreEquipeRegime['regime_actuel']): string {
  if (r.mode_calcul === 'FORFAIT_JOURS') {
    return `${r.libelle} (Forfait ${r.forfait_jours_mensuel ?? 26} j)`;
  }
  return `${r.libelle} (${formatNombre(r.heures_hebdomadaires, 2)} h)`;
}

/**
 * Portail Web RO — Gestion des régimes de travail des membres de son équipe D-H03 (D-P33).
 */
export default function EquipeRegimesPage({
  initialMembres,
}: {
  initialMembres?: MembreEquipeRegime[];
} = {}) {
  const [membres, setMembres] = useState<MembreEquipeRegime[]>(initialMembres ?? []);
  const [loading, setLoading] = useState(!initialMembres);
  const [err, setErr] = useState<string | null>(null);
  const [recherche, setRecherche] = useState('');
  const [collabModal, setCollabModal] = useState<{ id: string; nom: string } | null>(null);
  const monteRef = useRef(true);
  const reqIdRef = useRef(0);

  useEffect(() => {
    monteRef.current = true;
    return () => {
      monteRef.current = false;
    };
  }, []);

  const charger = useCallback(async () => {
    const reqId = ++reqIdRef.current;
    setLoading(true);
    setErr(null);
    try {
      const liste = await getEquipeCollaborateurs();
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      setMembres(liste);
    } catch (e) {
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      setErr(messageRegimeErreur(e, 'Impossible de charger les membres de votre équipe.'));
    } finally {
      if (monteRef.current && reqId === reqIdRef.current) {
        setLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    if (initialMembres) return;
    void charger();
  }, [charger, initialMembres]);

  const filtres = useMemo(() => {
    const q = sansAccents(recherche.trim());
    if (!q) return membres;
    return membres.filter((m) => {
      const texte = sansAccents(
        [
          m.matricule,
          nomAffiche(m),
          m.qualification,
          m.affectation,
          m.regime_actuel?.libelle,
        ]
          .filter(Boolean)
          .join(' '),
      );
      return texte.includes(q);
    });
  }, [membres, recherche]);

  return (
    <div>
      <PageHeader
        title="Régimes de mon équipe"
        lead="Consultez et planifiez les régimes de travail (48 h, 55 h, 60 h, forfait…) des membres de votre équipe."
      />

      <div className="panel">
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 12, marginBottom: 14 }}>
          <div style={{ flex: '1 1 280px', maxWidth: 420 }}>
            <label htmlFor="eq-regimes-recherche" className="field-label">
              Rechercher un membre
            </label>
            <input
              id="eq-regimes-recherche"
              type="search"
              className="field-input"
              placeholder="Matricule, nom, prénom, qualification, régime…"
              value={recherche}
              onChange={(e) => setRecherche(e.target.value)}
            />
          </div>
          <span className="muted small" aria-live="polite">
            {filtres.length} membre{filtres.length > 1 ? 's' : ''}
          </span>
        </div>

        {err ? (
          <div className="alert alert--error" role="alert">
            {err}{' '}
            <button type="button" className="btn btn--secondary btn--sm" onClick={() => void charger()}>
              Réessayer
            </button>
          </div>
        ) : null}

        {loading ? (
          <LoadingState label="Chargement de votre équipe…" />
        ) : membres.length === 0 ? (
          <EmptyState icon="users" title="Aucun membre dans votre périmètre">
            Vous n’avez actuellement aucun collaborateur rattaché à votre équipe de validation.
          </EmptyState>
        ) : filtres.length === 0 ? (
          <EmptyState icon="search" title="Aucun résultat">
            Aucun membre ne correspond à « {recherche} ».
          </EmptyState>
        ) : (
          <div className="table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th>Matricule</th>
                  <th>Nom &amp; Prénom</th>
                  <th>Qualification</th>
                  <th>Affectation</th>
                  <th>Régime en vigueur</th>
                  <th>Prochain changement planifié</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {filtres.map((m) => {
                  const nom = nomAffiche(m);
                  return (
                    <tr key={m.collaborateur_id}>
                      <td><code>{m.matricule || '—'}</code></td>
                      <td><strong>{nom}</strong></td>
                      <td>{m.qualification || '—'}</td>
                      <td>{m.affectation || '—'}</td>
                      <td>
                        <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4, alignItems: 'center' }}>
                          <span className="badge badge--info">
                            {libelleRegimeCourt(m.regime_actuel)}
                          </span>
                          {m.est_regime_defaut ? (
                            <span className="badge badge--default">Par défaut</span>
                          ) : null}
                        </div>
                      </td>
                      <td>
                        {m.prochaine_affectation ? (
                          <span className="small">
                            <strong>{m.prochaine_affectation.regime_libelle}</strong> à partir du{' '}
                            {formatDate(m.prochaine_affectation.date_debut)}
                            {m.prochaine_affectation.date_fin
                              ? ` jusqu’au ${formatDate(m.prochaine_affectation.date_fin)}`
                              : ''}
                          </span>
                        ) : (
                          <span className="muted small">Aucun</span>
                        )}
                      </td>
                      <td>
                        <button
                          type="button"
                          className="btn btn--secondary btn--sm"
                          onClick={() => setCollabModal({ id: m.collaborateur_id, nom })}
                        >
                          Gérer le régime
                        </button>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {collabModal ? (
        <AffectationRegimeModal
          collaborateurId={collabModal.id}
          collaborateurNom={collabModal.nom}
          onClose={() => setCollabModal(null)}
          onModifie={() => void charger()}
        />
      ) : null}
    </div>
  );
}
