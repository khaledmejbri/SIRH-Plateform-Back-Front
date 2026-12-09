import { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  getDemandeDetail,
  getDemandeHistorique,
  getDemandeSuivi,
  messageEquipeErreur,
  refuserDemandeSuperieur,
  statutHttp,
  validerDemandeSuperieur,
  type DemandeAdministrativeDto,
  type DemandeHistoriqueItemDto,
  type DemandeSuiviDto,
} from '../../api/equipePortailApi';
import { useConfirm } from '../../components/ConfirmDialog';
import { ErrorAlert, LoadingState } from '../../components/ui';
import { DialogPanel } from '../../components/useDialogA11y';
import { contenuLignes, intituleDemande, periodeDemande } from '../../utils/demandes';
import { formatDateHeure, formatNombre, TIRET } from '../../utils/format';
import { libelle } from '../../utils/libelles';

export { statutHttp };

function statutBadgeClasse(statut: string): string {
  switch (statut) {
    case 'APPROUVEE':
      return 'status status--success';
    case 'REFUSEE':
    case 'ANNULEE':
      return 'status status--danger';
    case 'EN_VALIDATION_SUPERIEUR':
    case 'EN_VALIDATION_RRH':
    case 'EN_COURS':
    case 'SOUMISE':
    case 'A_COMPLETER':
      return 'status status--info';
    default:
      return 'status status--default';
  }
}

export function libelleStatutDemandeM01(d: Pick<DemandeAdministrativeDto, 'statut' | 'statut_libelle'>): string {
  if (d.statut_libelle) return d.statut_libelle;
  switch (d.statut) {
    case 'SOUMISE':
      return 'Soumise';
    case 'EN_VALIDATION_SUPERIEUR':
      return 'En validation responsable';
    case 'EN_VALIDATION_RRH':
      return 'En validation RH';
    case 'EN_COURS':
      return 'En cours (workflow)';
    case 'A_COMPLETER':
      return 'À compléter';
    case 'APPROUVEE':
      return 'Approuvée';
    case 'REFUSEE':
      return 'Refusée';
    case 'ANNULEE':
      return 'Annulée';
    default:
      return d.statut;
  }
}

type Props = {
  demandeId: string;
  moiCollaborateurId?: string | null;
  initialDemande?: DemandeAdministrativeDto | null;
  onClose: () => void;
  onDecision?: (message: string) => void;
};

export default function DemandeEquipeDetailModal({
  demandeId,
  moiCollaborateurId,
  initialDemande = null,
  onClose,
  onDecision,
}: Props) {
  const confirm = useConfirm();
  const [loading, setLoading] = useState(!initialDemande);
  const [erreur, setErreur] = useState<string | null>(null);
  const [demande, setDemande] = useState<DemandeAdministrativeDto | null>(initialDemande);
  const [suivi, setSuivi] = useState<DemandeSuiviDto | null>(null);
  const [historique, setHistorique] = useState<DemandeHistoriqueItemDto[]>([]);

  const [refusOuvert, setRefusOuvert] = useState(false);
  const [motifRefus, setMotifRefus] = useState('');
  const [erreurAction, setErreurAction] = useState<string | null>(null);
  const [envoi, setEnvoi] = useState(false);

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
    setErreur(null);
    try {
      const [d, s, h] = await Promise.all([
        getDemandeDetail(demandeId),
        getDemandeSuivi(demandeId),
        getDemandeHistorique(demandeId),
      ]);
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      setDemande(d);
      setSuivi(s);
      setHistorique(h);
    } catch (e) {
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      const st = statutHttp(e);
      if (st === 403 || st === 404) {
        setErreur(
          st === 403
            ? 'Accès refusé : vous n’êtes pas autorisé à consulter cette demande.'
            : 'Demande introuvable.',
        );
      } else {
        setErreur(messageEquipeErreur(e, 'Impossible de charger le détail de la demande.'));
      }
    } finally {
      if (monteRef.current && reqId === reqIdRef.current) setLoading(false);
    }
  }, [demandeId]);

  useEffect(() => {
    if (initialDemande) return;
    void charger();
  }, [charger, initialDemande]);

  const peutDeciderHerite = Boolean(
    demande &&
      demande.workflow_mode !== 'MOTEUR' &&
      demande.statut === 'EN_VALIDATION_SUPERIEUR' &&
      (!moiCollaborateurId ||
        !demande.valideur_attendu_identifiant ||
        demande.valideur_attendu_identifiant === moiCollaborateurId),
  );

  const estMoteurEnCours = Boolean(
    demande && demande.workflow_mode === 'MOTEUR' && demande.statut === 'EN_COURS',
  );

  async function onValider() {
    if (!demande) return;
    setErreurAction(null);
    const ok = await confirm({
      title: 'Valider cette demande ?',
      message: `Confirmer la validation de la demande ${demande.numero ?? ''} de ${demande.demandeur_nom ?? 'ce collaborateur'} ?`,
      confirmLabel: 'Valider',
      envoyer: async () => {
        await validerDemandeSuperieur(demande.identifiant);
      },
    });
    if (ok) {
      onDecision?.(`Demande ${demande.numero ?? ''} validée.`);
      onClose();
    }
  }

  async function onRefuser() {
    if (!demande) return;
    const motif = motifRefus.trim();
    if (!motif) {
      setErreurAction('Le motif de refus est obligatoire.');
      return;
    }
    if (motif.length > 2000) {
      setErreurAction('Le motif de refus ne doit pas dépasser 2000 caractères.');
      return;
    }
    setEnvoi(true);
    setErreurAction(null);
    try {
      await refuserDemandeSuperieur(demande.identifiant, motif);
      if (!monteRef.current) return;
      onDecision?.(`Demande ${demande.numero ?? ''} refusée.`);
      onClose();
    } catch (e) {
      if (!monteRef.current) return;
      setErreurAction(messageEquipeErreur(e, 'Impossible de refuser la demande.'));
    } finally {
      if (monteRef.current) setEnvoi(false);
    }
  }

  return (
    <DialogPanel
      label={demande?.numero ? `Demande ${demande.numero}` : 'Détail de la demande'}
      onClose={onClose}
      style={{ width: 'min(760px, 94vw)', maxHeight: '88vh', overflow: 'auto' }}
    >
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 12, marginBottom: 12 }}>
        <h2 id="demande-equipe-modal-titre" style={{ margin: 0 }}>
          {demande?.numero ? `Demande ${demande.numero}` : 'Détail de la demande'}
        </h2>
        <button type="button" className="btn btn--ghost btn--sm" onClick={onClose} aria-label="Fermer">
          Fermer
        </button>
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

      {!loading && !erreur && demande ? (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="panel" style={{ padding: 14 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', flexWrap: 'wrap', gap: 8, marginBottom: 10 }}>
              <div>
                <strong>{demande.demandeur_nom ?? TIRET}</strong>
                {demande.demandeur_matricule ? (
                  <span className="muted small"> · {demande.demandeur_matricule}</span>
                ) : null}
                {demande.demandeur_unite ? (
                  <div className="small muted">{demande.demandeur_unite}</div>
                ) : null}
              </div>
              <div style={{ display: 'flex', gap: 6, alignItems: 'center', flexWrap: 'wrap' }}>
                {demande.workflow_mode === 'MOTEUR' ? (
                  <span className="badge badge--default">Circuit workflow</span>
                ) : null}
                <span className={statutBadgeClasse(demande.statut)}>
                  {libelleStatutDemandeM01(demande)}
                </span>
              </div>
            </div>

            <dl style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: '8px 14px', margin: 0 }}>
              <div>
                <dt className="small muted">Type</dt>
                <dd style={{ margin: 0 }}>
                  {demande.type_conge_libelle ||
                    (demande.type_demande === 'CONGE'
                      ? intituleDemande(demande)
                      : demande.type_libelle ?? intituleDemande(demande))}
                </dd>
              </div>
              <div>
                <dt className="small muted">Période</dt>
                <dd style={{ margin: 0 }}>
                  {periodeDemande(demande)}
                </dd>
              </div>
              <div>
                <dt className="small muted">Jours décomptés</dt>
                <dd style={{ margin: 0 }}>
                  {demande.jours_decomptes != null ? `${formatNombre(demande.jours_decomptes, 1)} j` : TIRET}
                </dd>
              </div>
              <div>
                <dt className="small muted">Déposée le</dt>
                <dd style={{ margin: 0 }}>{formatDateHeure(demande.cree_le)}</dd>
              </div>
            </dl>

            {(() => {
              const lignes = contenuLignes(demande);
              if (lignes.length === 0) return null;
              return (
                <div style={{ marginTop: 10 }}>
                  <div className="small muted">Détail de la demande</div>
                  <dl
                    className="small"
                    style={{ display: 'grid', gridTemplateColumns: 'auto 1fr', gap: '4px 12px', margin: '4px 0 0' }}
                  >
                    {lignes.map(([cle, val]) => (
                      <div key={cle} style={{ display: 'contents' }}>
                        <dt className="muted">{cle}</dt>
                        <dd style={{ margin: 0 }}>{val}</dd>
                      </div>
                    ))}
                  </dl>
                </div>
              );
            })()}

            {demande.motif_refus ? (
              <div className="alert alert--error" style={{ marginTop: 10 }}>
                <strong>Motif de refus :</strong> {demande.motif_refus}
              </div>
            ) : null}
            {demande.motif_annulation ? (
              <div className="alert alert--info" style={{ marginTop: 10 }}>
                <strong>Motif d’annulation :</strong> {demande.motif_annulation}
              </div>
            ) : null}
          </div>

          {suivi ? (
            <div className="panel" style={{ padding: 14 }}>
              <h3 style={{ marginTop: 0, marginBottom: 8, fontSize: '1rem' }}>Suivi du circuit</h3>
              {suivi.message_explication ? (
                <p className="small muted" style={{ marginTop: 0 }}>{suivi.message_explication}</p>
              ) : null}
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8 }}>
                {suivi.etapes.map((et) => (
                  <span
                    key={et.code}
                    className={`badge ${
                      et.terminee
                        ? 'badge--success'
                        : et.en_cours
                          ? 'badge--info'
                          : 'badge--default'
                    }`}
                  >
                    {et.terminee ? '✓ ' : et.en_cours ? '● ' : ''}{et.libelle}
                  </span>
                ))}
              </div>
            </div>
          ) : null}

          <div className="panel" style={{ padding: 14 }}>
            <h3 style={{ marginTop: 0, marginBottom: 8, fontSize: '1rem' }}>Historique</h3>
            {historique.length === 0 ? (
              <p className="small muted" style={{ margin: 0 }}>Aucun événement enregistré.</p>
            ) : (
              <ul style={{ listStyle: 'none', padding: 0, margin: 0, display: 'flex', flexDirection: 'column', gap: 8 }}>
                {historique.map((h) => (
                  <li key={h.identifiant} style={{ borderBottom: '1px solid var(--border)', paddingBottom: 6 }}>
                    <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8 }}>
                      <strong>{h.etape_libelle ?? libelle('actionDemande', h.action)}</strong>
                      <span className="small muted">{formatDateHeure(h.date_action)}</span>
                    </div>
                    <div className="small muted">
                      {h.acteur_nom ?? 'Système'}
                      {h.commentaire ? ` — « ${h.commentaire} »` : ''}
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>

          {erreurAction ? <ErrorAlert>{erreurAction}</ErrorAlert> : null}

          {refusOuvert ? (
            <div className="panel" style={{ padding: 14 }}>
              <label className="field-label" htmlFor="motif-refus-demande-ro">
                Motif du refus (obligatoire, 1 à 2000 caractères)
              </label>
              <textarea
                id="motif-refus-demande-ro"
                className="field-input field-input--area"
                rows={3}
                maxLength={2000}
                disabled={envoi}
                value={motifRefus}
                onChange={(e) => setMotifRefus(e.target.value)}
                placeholder="Expliquez la raison du refus…"
              />
              <div style={{ display: 'flex', gap: 8, marginTop: 10 }}>
                <button
                  type="button"
                  className="btn btn--danger"
                  disabled={envoi}
                  onClick={() => void onRefuser()}
                >
                  {envoi ? 'Envoi…' : 'Confirmer le refus'}
                </button>
                <button
                  type="button"
                  className="btn btn--ghost"
                  disabled={envoi}
                  onClick={() => { setRefusOuvert(false); setErreurAction(null); }}
                >
                  Annuler
                </button>
              </div>
            </div>
          ) : null}

          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8, flexWrap: 'wrap' }}>
            {peutDeciderHerite && !refusOuvert ? (
              <>
                <button
                  type="button"
                  className="btn btn--primary"
                  onClick={() => void onValider()}
                >
                  Valider
                </button>
                <button
                  type="button"
                  className="btn btn--danger"
                  onClick={() => setRefusOuvert(true)}
                >
                  Refuser
                </button>
              </>
            ) : null}
            {estMoteurEnCours ? (
              <Link
                className="btn btn--primary"
                to={`/app/taches?objet_type=${encodeURIComponent(demande.type_demande)}&objet_id=${encodeURIComponent(demande.identifiant)}`}
                onClick={onClose}
              >
                Traiter dans Mes tâches
              </Link>
            ) : null}
            <button type="button" className="btn btn--secondary" onClick={onClose}>
              Fermer
            </button>
          </div>
        </div>
      ) : null}
    </DialogPanel>
  );
}
