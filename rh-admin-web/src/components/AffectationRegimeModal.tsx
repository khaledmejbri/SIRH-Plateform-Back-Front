import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import {
  affecterRegimeCollaborateur,
  getHistoriqueRegimeCollaborateur,
  getRegimesActifs,
  messageRegimeErreur,
  supprimerAffectationRegime,
  type AffectationRegimeItem,
  type AffecterRegimeRequest,
  type HistoriqueRegimeCollaborateurResponse,
  type RegimeTravailResponse,
} from '../api/regimesApi';
import { SaisieDate } from './ChampsFr';
import { useConfirm } from './ConfirmDialog';
import { LoadingState } from './ui';
import { DialogPanel } from './useDialogA11y';
import { formatDate, formatNombre, jourIso } from '../utils/format';

type Props = {
  collaborateurId: string;
  collaborateurNom?: string | null;
  lectureSeule?: boolean;
  onClose: () => void;
  onModifie: () => void;
};

function libelleResumeRegime(r: {
  libelle: string;
  mode_calcul: string;
  heures_hebdomadaires: number | null;
  forfait_jours_mensuel: number | null;
}): string {
  if (r.mode_calcul === 'FORFAIT_JOURS') {
    return `${r.libelle} (Forfait ${r.forfait_jours_mensuel ?? 26} j)`;
  }
  return `${r.libelle} (${formatNombre(r.heures_hebdomadaires, 2)} h/sem)`;
}

/** Envoie une affectation de régime puis recharge l'historique complet (le POST retourne AffectationRegimeItem). */
export async function enregistrerEtRechargerAffectation(
  collaborateurId: string,
  req: AffecterRegimeRequest,
  recharger: () => Promise<void>,
  onModifie: () => void,
): Promise<AffectationRegimeItem> {
  const creee = await affecterRegimeCollaborateur(collaborateurId, req);
  await recharger();
  onModifie();
  return creee;
}

/** Modale accessible de gestion et d'historique des régimes de travail d'un collaborateur (D-P30). */
export default function AffectationRegimeModal({
  collaborateurId,
  collaborateurNom,
  lectureSeule = false,
  onClose,
  onModifie,
}: Props) {
  const confirm = useConfirm();
  const [loading, setLoading] = useState(true);
  const [erreurChargement, setErreurChargement] = useState<string | null>(null);
  const [historique, setHistorique] = useState<HistoriqueRegimeCollaborateurResponse | null>(null);
  const [regimesActifs, setRegimesActifs] = useState<RegimeTravailResponse[]>([]);

  const [regimeId, setRegimeId] = useState('');
  const [dateDebut, setDateDebut] = useState(() => jourIso());
  const [dateFin, setDateFin] = useState('');
  const [retourPrecedent, setRetourPrecedent] = useState(true);
  const [motif, setMotif] = useState('');
  const [envoi, setEnvoi] = useState(false);
  const [erreurForm, setErreurForm] = useState<string | null>(null);
  const [succesMsg, setSuccesMsg] = useState<string | null>(null);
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
    setErreurChargement(null);
    try {
      const [hist, actifs] = await Promise.all([
        getHistoriqueRegimeCollaborateur(collaborateurId),
        getRegimesActifs(),
      ]);
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      setHistorique(hist);
      setRegimesActifs(actifs);
      setRegimeId((prev) => {
        if (prev && actifs.some((r) => r.id === prev)) return prev;
        return actifs[0]?.id ?? '';
      });
    } catch (err) {
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      setErreurChargement(messageRegimeErreur(err, 'Impossible de charger le régime du collaborateur.'));
    } finally {
      if (monteRef.current && reqId === reqIdRef.current) {
        setLoading(false);
      }
    }
  }, [collaborateurId]);

  useEffect(() => {
    void charger();
  }, [charger]);

  function changerDateFin(nouvelleFin: string) {
    const etaitVide = !dateFin;
    setDateFin(nouvelleFin);
    if (etaitVide && nouvelleFin) {
      setRetourPrecedent(true);
    }
  }

  async function soumettre(e: FormEvent) {
    e.preventDefault();
    setErreurForm(null);
    setSuccesMsg(null);

    if (!regimeId) {
      setErreurForm('Sélectionnez un régime de travail.');
      return;
    }
    if (!dateDebut) {
      setErreurForm('Renseignez la date de début.');
      return;
    }
    if (dateFin && dateFin < dateDebut) {
      setErreurForm('La date de fin doit être postérieure ou égale à la date de début.');
      return;
    }

    setEnvoi(true);
    try {
      await enregistrerEtRechargerAffectation(
        collaborateurId,
        {
          regime_id: regimeId,
          date_debut: dateDebut,
          date_fin: dateFin || null,
          retour_regime_precedent: dateFin ? retourPrecedent : false,
          motif: motif.trim() ? motif.trim() : null,
        },
        charger,
        onModifie,
      );
      setDateFin('');
      setMotif('');
      setSuccesMsg('Affectation de régime enregistrée.');
    } catch (err) {
      setErreurForm(messageRegimeErreur(err, 'Impossible d’enregistrer l’affectation.'));
    } finally {
      setEnvoi(false);
    }
  }

  async function annulerAffectation(a: AffectationRegimeItem) {
    setErreurForm(null);
    setSuccesMsg(null);
    const ok = await confirm({
      title: 'Annuler cette affectation de régime ?',
      message: `Supprimer l’affectation « ${a.regime_libelle} » à partir du ${formatDate(a.date_debut)} ? La période non couverte retombera sur le régime par défaut.`,
      confirmLabel: 'Annuler l’affectation',
      danger: true,
    });
    if (!ok) return;

    setEnvoi(true);
    try {
      await supprimerAffectationRegime(a.id);
      setSuccesMsg('Affectation annulée.');
      await charger();
      onModifie();
    } catch (err) {
      setErreurForm(messageRegimeErreur(err, 'Impossible d’annuler cette affectation.'));
    } finally {
      setEnvoi(false);
    }
  }

  const nomAffiche =
    historique?.collaborateur_nom ||
    collaborateurNom ||
    'Collaborateur';

  return (
    <div
      className="modal-backdrop"
      onMouseDown={(e) => {
        if (e.target === e.currentTarget && !envoi) onClose();
      }}
    >
      <DialogPanel
        onClose={() => {
          if (!envoi) onClose();
        }}
        label={`Régime de travail — ${nomAffiche}`}
        className="modal"
        style={{ maxWidth: 760, width: '95vw' }}
      >
        <div className="modal__head" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
          <div>
            <h2 className="modal__title" style={{ margin: 0 }}>
              Régime de travail — {nomAffiche}
            </h2>
            {historique?.collaborateur_matricule ? (
              <span className="muted small">Matricule : {historique.collaborateur_matricule}</span>
            ) : null}
          </div>
          <button
            type="button"
            className="btn btn--ghost btn--sm"
            onClick={onClose}
            disabled={envoi}
            aria-label="Fermer la fenêtre"
          >
            ✕
          </button>
        </div>

        <div className="modal__body">
          {loading ? (
            <LoadingState label="Chargement du régime…" />
          ) : erreurChargement ? (
            <div className="alert alert--error" role="alert">
              {erreurChargement}{' '}
              <button type="button" className="btn btn--secondary btn--sm" onClick={() => void charger()}>
                Réessayer
              </button>
            </div>
          ) : historique ? (
            <>
              <div
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  gap: 8,
                  flexWrap: 'wrap',
                  padding: '10px 12px',
                  borderRadius: 6,
                  background: 'var(--color-surface-subtle, #f8fafc)',
                  border: '1px solid var(--color-border, #d8dee9)',
                  marginBottom: 16,
                }}
              >
                <span className="muted small">Régime en vigueur :</span>
                <span className="badge badge--info">
                  {libelleResumeRegime(historique.regime_actuel)}
                </span>
                {historique.est_regime_defaut ? (
                  <span className="badge badge--default">Par défaut</span>
                ) : null}
              </div>

              {succesMsg ? (
                <div className="alert alert--success" role="status" style={{ marginBottom: 12 }}>
                  {succesMsg}
                </div>
              ) : null}

              {erreurForm ? (
                <div className="alert alert--error" role="alert" style={{ marginBottom: 12 }}>
                  {erreurForm}
                </div>
              ) : null}

              {!lectureSeule ? (
                <form
                  onSubmit={(e) => void soumettre(e)}
                  style={{
                    border: '1px solid var(--color-border, #d8dee9)',
                    borderRadius: 8,
                    padding: 14,
                    marginBottom: 16,
                  }}
                >
                  <h3 style={{ margin: '0 0 10px', fontSize: '0.95rem' }}>
                    Planifier ou modifier le régime
                  </h3>

                  <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(190px, 1fr))', gap: 12 }}>
                    <div>
                      <label htmlFor="aff-regime" className="field-label">Régime *</label>
                      <select
                        id="aff-regime"
                        className="field-input"
                        value={regimeId}
                        disabled={envoi}
                        onChange={(e) => setRegimeId(e.target.value)}
                        required
                      >
                        {regimesActifs.map((r) => (
                          <option key={r.id} value={r.id}>
                            {libelleResumeRegime(r)}
                            {r.est_defaut ? ' — Défaut' : ''}
                          </option>
                        ))}
                      </select>
                    </div>

                    <div>
                      <label htmlFor="aff-debut" className="field-label">Date de début *</label>
                      <SaisieDate
                        id="aff-debut"
                        valeur={dateDebut}
                        onChange={setDateDebut}
                        disabled={envoi}
                        required
                      />
                    </div>

                    <div>
                      <label htmlFor="aff-fin" className="field-label">Date de fin (optionnelle)</label>
                      <SaisieDate
                        id="aff-fin"
                        valeur={dateFin}
                        min={dateDebut || undefined}
                        onChange={changerDateFin}
                        disabled={envoi}
                      />
                    </div>
                  </div>

                  {dateFin ? (
                    <div style={{ marginTop: 10 }}>
                      <label style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                        <input
                          type="checkbox"
                          checked={retourPrecedent}
                          disabled={envoi}
                          onChange={(e) => setRetourPrecedent(e.target.checked)}
                        />
                        <span>Revenir au régime précédent après la date de fin</span>
                      </label>
                    </div>
                  ) : null}

                  <div style={{ marginTop: 10 }}>
                    <label htmlFor="aff-motif" className="field-label">Motif</label>
                    <input
                      id="aff-motif"
                      className="field-input"
                      value={motif}
                      disabled={envoi}
                      maxLength={300}
                      placeholder="Ex. Remplacement poste gardien semaine 46"
                      onChange={(e) => setMotif(e.target.value)}
                    />
                  </div>

                  <div style={{ display: 'flex', justifyContent: 'flex-end', marginTop: 12 }}>
                    <button type="submit" className="btn btn--primary btn--sm" disabled={envoi} aria-busy={envoi}>
                      {envoi ? 'Enregistrement…' : 'Appliquer le régime'}
                    </button>
                  </div>
                </form>
              ) : null}

              <h3 style={{ margin: '0 0 8px', fontSize: '0.95rem' }}>Historique des affectations</h3>
              {historique.affectations.length === 0 ? (
                <p className="muted small">
                  Aucune affectation explicite enregistrée : le régime par défaut s’applique.
                </p>
              ) : (
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Régime</th>
                        <th>Du</th>
                        <th>Au</th>
                        <th>Motif</th>
                        <th>Saisi par</th>
                        {!lectureSeule ? <th>Action</th> : null}
                      </tr>
                    </thead>
                    <tbody>
                      {historique.affectations.map((a) => (
                        <tr key={a.id}>
                          <td>{libelleResumeRegime({
                            libelle: a.regime_libelle,
                            mode_calcul: a.mode_calcul,
                            heures_hebdomadaires: a.heures_hebdomadaires,
                            forfait_jours_mensuel: a.forfait_jours_mensuel,
                          })}</td>
                          <td>{formatDate(a.date_debut)}</td>
                          <td>{a.date_fin ? formatDate(a.date_fin) : 'En cours'}</td>
                          <td>{a.motif || '—'}</td>
                          <td>
                            <span className="small">
                              {a.cree_par_nom || '—'} ({a.cree_par_role})
                            </span>
                          </td>
                          {!lectureSeule ? (
                            <td>
                              {a.modifiable_par_appelant ? (
                                <button
                                  type="button"
                                  className="btn btn--ghost btn--sm text-danger"
                                  disabled={envoi}
                                  onClick={() => void annulerAffectation(a)}
                                >
                                  Annuler
                                </button>
                              ) : (
                                <span className="muted small">—</span>
                              )}
                            </td>
                          ) : null}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </>
          ) : null}
        </div>

        <div className="modal__foot" style={{ display: 'flex', justifyContent: 'flex-end', marginTop: 14 }}>
          <button type="button" className="btn btn--secondary" onClick={onClose} disabled={envoi}>
            Fermer
          </button>
        </div>
      </DialogPanel>
    </div>
  );
}
