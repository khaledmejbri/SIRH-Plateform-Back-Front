import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  getDemandesEnAttenteRo,
  getDemandesEquipe,
  getMonCollaborateur,
  messageEquipeErreur,
  refuserDemandeSuperieur,
  validerDemandeSuperieur,
  type DemandeAdministrativeDto,
  type PageContrat,
} from '../../api/equipePortailApi';
import { getEquipeCollaborateurs } from '../../api/regimesApi';
import type { CollaborateurRow } from '../../api/rhClient';
import { getCompteurMesTaches, type CompteurTaches } from '../../api/workflowApi';
import BarreFiltres, { ChampDate, ChampSelect } from '../../components/BarreFiltres';
import { useConfirm } from '../../components/ConfirmDialog';
import FiltreCollaborateur from '../../components/FiltreCollaborateur';
import { EmptyState, ErrorAlert, LoadingState, PageHeader } from '../../components/ui';
import { DialogPanel } from '../../components/useDialogA11y';
import { intituleDemande, periodeDemande } from '../../utils/demandes';
import { formatDateHeure, formatNombre, TIRET } from '../../utils/format';
import DemandeEquipeDetailModal, { libelleStatutDemandeM01 } from './DemandeEquipeDetailModal';
import { membresVersCollaborateurRows } from './EquipeTempsTravailPage';

type OngletDemandes = 'a-valider' | 'historique';

const OPTIONS_TYPE = [
  { valeur: 'CONGE', libelle: 'Congé' },
  { valeur: 'AUTORISATION_SORTIE', libelle: 'Autorisation de sortie' },
  { valeur: 'ORDRE_MISSION', libelle: 'Ordre de mission' },
];

const OPTIONS_STATUT = [
  { valeur: 'EN_VALIDATION_SUPERIEUR', libelle: 'En validation responsable' },
  { valeur: 'EN_VALIDATION_RRH', libelle: 'En validation RH' },
  { valeur: 'EN_COURS', libelle: 'En cours (workflow)' },
  { valeur: 'APPROUVEE', libelle: 'Approuvée' },
  { valeur: 'REFUSEE', libelle: 'Refusée' },
  { valeur: 'ANNULEE', libelle: 'Annulée' },
];

type Props = {
  initialEnAttente?: DemandeAdministrativeDto[];
  initialHistorique?: PageContrat<DemandeAdministrativeDto>;
  initialCompteurTaches?: CompteurTaches;
};

export default function EquipeDemandesPage({
  initialEnAttente,
  initialHistorique,
  initialCompteurTaches,
}: Props = {}) {
  const [searchParams, setSearchParams] = useSearchParams();
  const onglet: OngletDemandes = searchParams.get('onglet') === 'historique' ? 'historique' : 'a-valider';
  const demandeIdUrl = searchParams.get('demandeId');
  const confirm = useConfirm();

  const [compteurTaches, setCompteurTaches] = useState<CompteurTaches | null>(initialCompteurTaches ?? null);
  const [enAttente, setEnAttente] = useState<DemandeAdministrativeDto[]>(initialEnAttente ?? []);
  const [loadingAttente, setLoadingAttente] = useState(!initialEnAttente);
  const [erreurAttente, setErreurAttente] = useState<string | null>(null);

  const [equipeCollabs, setEquipeCollabs] = useState<CollaborateurRow[]>([]);
  const [collabChargement, setCollabChargement] = useState(false);
  const [moiCollabId, setMoiCollabId] = useState<string | null>(null);

  // Historique équipe
  const [collabId, setCollabId] = useState('');
  const [typeDemande, setTypeDemande] = useState('');
  const [statut, setStatut] = useState('');
  const [du, setDu] = useState('');
  const [au, setAu] = useState('');
  const [page, setPage] = useState(0);
  const [historique, setHistorique] = useState<PageContrat<DemandeAdministrativeDto> | null>(
    initialHistorique ?? null,
  );
  const [loadingHist, setLoadingHist] = useState(false);
  const [erreurHist, setErreurHist] = useState<string | null>(null);

  const [message, setMessage] = useState<string | null>(null);
  const [erreurAction, setErreurAction] = useState<string | null>(null);
  const [modalId, setModalId] = useState<string | null>(demandeIdUrl);
  const [refusCible, setRefusCible] = useState<DemandeAdministrativeDto | null>(null);
  const [motifRefus, setMotifRefus] = useState('');
  const [envoiRefus, setEnvoiRefus] = useState(false);

  const monteRef = useRef(true);
  const attenteReqIdRef = useRef(0);
  const histReqIdRef = useRef(0);
  useEffect(() => {
    monteRef.current = true;
    return () => {
      monteRef.current = false;
    };
  }, []);

  useEffect(() => {
    if (demandeIdUrl) setModalId(demandeIdUrl);
  }, [demandeIdUrl]);

  const chargerAttente = useCallback(async () => {
    const reqId = ++attenteReqIdRef.current;
    setLoadingAttente(true);
    setErreurAttente(null);
    try {
      const liste = await getDemandesEnAttenteRo();
      if (!monteRef.current || reqId !== attenteReqIdRef.current) return;
      setEnAttente(liste);
    } catch (e) {
      if (!monteRef.current || reqId !== attenteReqIdRef.current) return;
      setErreurAttente(messageEquipeErreur(e, 'Impossible de charger les demandes à valider.'));
    } finally {
      if (monteRef.current && reqId === attenteReqIdRef.current) setLoadingAttente(false);
    }
  }, []);

  const chargerHistorique = useCallback(async () => {
    if (du && au && au < du) {
      setErreurHist('La date de fin doit être postérieure ou égale à la date de début.');
      return;
    }
    const reqId = ++histReqIdRef.current;
    setLoadingHist(true);
    setErreurHist(null);
    try {
      const res = await getDemandesEquipe({
        collaborateurId: collabId || undefined,
        typeDemande: typeDemande || undefined,
        statut: statut || undefined,
        du: du || undefined,
        au: au || undefined,
        page,
        size: 20,
      });
      if (!monteRef.current || reqId !== histReqIdRef.current) return;
      setHistorique(res);
    } catch (e) {
      if (!monteRef.current || reqId !== histReqIdRef.current) return;
      setErreurHist(messageEquipeErreur(e, 'Impossible de charger l’historique de l’équipe.'));
    } finally {
      if (monteRef.current && reqId === histReqIdRef.current) setLoadingHist(false);
    }
  }, [au, collabId, du, page, statut, typeDemande]);

  useEffect(() => {
    if (!initialCompteurTaches) {
      void getCompteurMesTaches()
        .then((c) => { if (monteRef.current) setCompteurTaches(c); })
        .catch(() => undefined);
    }
    if (!initialEnAttente) {
      void chargerAttente();
    }
    void getMonCollaborateur()
      .then((m) => { if (monteRef.current && typeof m.identifiant === 'string') setMoiCollabId(m.identifiant); })
      .catch(() => undefined);
  }, [chargerAttente, initialCompteurTaches, initialEnAttente]);

  useEffect(() => {
    if (onglet !== 'historique') return;
    if (!initialHistorique) void chargerHistorique();
    if (equipeCollabs.length === 0) {
      setCollabChargement(true);
      void getEquipeCollaborateurs()
        .then((m) => { if (monteRef.current) setEquipeCollabs(membresVersCollaborateurRows(m)); })
        .catch(() => undefined)
        .finally(() => { if (monteRef.current) setCollabChargement(false); });
    }
  }, [chargerHistorique, equipeCollabs.length, initialHistorique, onglet]);

  function changerOnglet(next: OngletDemandes) {
    const p = new URLSearchParams(searchParams);
    p.set('onglet', next);
    setSearchParams(p);
  }

  function fermerModal() {
    setModalId(null);
    if (searchParams.has('demandeId')) {
      const p = new URLSearchParams(searchParams);
      p.delete('demandeId');
      setSearchParams(p, { replace: true });
    }
  }

  async function validerDemande(d: DemandeAdministrativeDto) {
    setErreurAction(null);
    setMessage(null);
    const ok = await confirm({
      title: 'Valider cette demande ?',
      message: `Confirmer la validation de la demande ${d.numero ?? ''} de ${d.demandeur_nom ?? 'ce collaborateur'} ?`,
      confirmLabel: 'Valider',
      envoyer: async () => {
        await validerDemandeSuperieur(d.identifiant);
      },
    });
    if (ok) {
      setMessage(`Demande ${d.numero ?? ''} validée.`);
      void chargerAttente();
      if (onglet === 'historique') void chargerHistorique();
    }
  }

  async function confirmerRefus(e: React.FormEvent) {
    e.preventDefault();
    if (!refusCible) return;
    const motif = motifRefus.trim();
    if (!motif) {
      setErreurAction('Le motif de refus est obligatoire.');
      return;
    }
    if (motif.length > 2000) {
      setErreurAction('Le motif de refus ne doit pas dépasser 2000 caractères.');
      return;
    }
    setEnvoiRefus(true);
    setErreurAction(null);
    try {
      await refuserDemandeSuperieur(refusCible.identifiant, motif);
      if (!monteRef.current) return;
      setMessage(`Demande ${refusCible.numero ?? ''} refusée.`);
      setRefusCible(null);
      setMotifRefus('');
      void chargerAttente();
      if (onglet === 'historique') void chargerHistorique();
    } catch (err) {
      if (!monteRef.current) return;
      setErreurAction(messageEquipeErreur(err, 'Impossible de refuser cette demande.'));
    } finally {
      if (monteRef.current) setEnvoiRefus(false);
    }
  }

  const nbActifsHist = useMemo(
    () => [collabId, typeDemande, statut, du, au].filter(Boolean).length,
    [au, collabId, du, statut, typeDemande],
  );

  return (
    <div className="page">
      <PageHeader
        title="Demandes & À valider"
        lead="Validez les demandes M01 de votre équipe, accédez à vos tâches workflow et consultez l’historique."
      />

      <div className="tabs" role="tablist" aria-label="Vues des demandes" style={{ marginBottom: 16 }}>
        <button
          type="button"
          role="tab"
          aria-selected={onglet === 'a-valider'}
          className={`tab${onglet === 'a-valider' ? ' tab--active' : ''}`}
          onClick={() => changerOnglet('a-valider')}
        >
          À valider (M01) &amp; Tâches{enAttente.length > 0 ? ` (${enAttente.length})` : ''}
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={onglet === 'historique'}
          className={`tab${onglet === 'historique' ? ' tab--active' : ''}`}
          onClick={() => changerOnglet('historique')}
        >
          Historique de l’équipe
        </button>
      </div>

      {message ? (
        <div className="alert alert--success" role="status" style={{ marginBottom: 12 }}>
          {message}
        </div>
      ) : null}

      {onglet === 'a-valider' ? (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          {compteurTaches && compteurTaches.a_traiter > 0 ? (
            <div
              className="alert alert--info"
              role="status"
              style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 10 }}
            >
              <div>
                <strong>
                  {compteurTaches.a_traiter} tâche{compteurTaches.a_traiter > 1 ? 's' : ''} workflow à traiter
                </strong>
                {compteurTaches.en_retard > 0 ? (
                  <span> (dont {compteurTaches.en_retard} en retard)</span>
                ) : null}
              </div>
              <Link className="btn btn--primary btn--sm" to="/app/taches">
                Ouvrir mes tâches workflow
              </Link>
            </div>
          ) : null}

          {loadingAttente ? <LoadingState /> : null}
          {erreurAttente ? (
            <ErrorAlert>
              {erreurAttente}{' '}
              <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerAttente()}>
                Réessayer
              </button>
            </ErrorAlert>
          ) : null}

          {!loadingAttente && !erreurAttente && enAttente.length === 0 ? (
            <EmptyState title="Aucune demande M01 en attente de votre validation">
              Les nouvelles demandes de congé, sortie ou mission de votre équipe apparaîtront ici.
            </EmptyState>
          ) : null}

          {!loadingAttente && !erreurAttente && enAttente.length > 0 ? (
            <div className="card">
              <div className="table-wrap">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th scope="col">Numéro</th>
                      <th scope="col">Demandeur</th>
                      <th scope="col">Unité</th>
                      <th scope="col">Type</th>
                      <th scope="col">Période</th>
                      <th scope="col">Jours</th>
                      <th scope="col">Déposée le</th>
                      <th scope="col">Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {enAttente.map((d) => (
                      <tr key={d.identifiant}>
                        <td>{d.numero ?? TIRET}</td>
                        <td>
                          <Link to={`/app/equipe/${encodeURIComponent(d.demandeur_identifiant)}`}>
                            <strong>{d.demandeur_nom ?? TIRET}</strong>
                          </Link>
                        </td>
                        <td>{d.demandeur_unite ?? TIRET}</td>
                        <td>
                          {d.type_conge_libelle ||
                            (d.type_demande === 'CONGE'
                              ? intituleDemande(d)
                              : d.type_libelle ?? intituleDemande(d))}
                        </td>
                        <td>{periodeDemande(d)}</td>
                        <td>{d.jours_decomptes != null ? `${formatNombre(d.jours_decomptes, 1)} j` : TIRET}</td>
                        <td>{formatDateHeure(d.cree_le)}</td>
                        <td>
                          <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                            <button
                              type="button"
                              className="btn btn--secondary btn--sm"
                              onClick={() => setModalId(d.identifiant)}
                            >
                              Détail
                            </button>
                            <button
                              type="button"
                              className="btn btn--primary btn--sm"
                              onClick={() => void validerDemande(d)}
                            >
                              Valider
                            </button>
                            <button
                              type="button"
                              className="btn btn--danger btn--sm"
                              onClick={() => {
                                setErreurAction(null);
                                setMotifRefus('');
                                setRefusCible(d);
                              }}
                            >
                              Refuser
                            </button>
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          ) : null}
        </div>
      ) : (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <BarreFiltres
            id="equipe-demandes-historique"
            nbResultats={historique?.contenu.length ?? 0}
            nbTotal={historique?.total_elements}
            nbActifs={nbActifsHist}
            onReinitialiser={() => {
              setCollabId('');
              setTypeDemande('');
              setStatut('');
              setDu('');
              setAu('');
              setPage(0);
            }}
          >
            <FiltreCollaborateur
              id="ed-collab"
              libelle="Collaborateur"
              collaborateurs={equipeCollabs}
              chargement={collabChargement}
              valeur={collabId}
              onChange={(v) => { setCollabId(v); setPage(0); }}
            />
            <ChampSelect
              id="ed-type"
              libelle="Type"
              valeur={typeDemande}
              toutesLibelle="Tous"
              options={OPTIONS_TYPE}
              onChange={(v) => { setTypeDemande(v); setPage(0); }}
            />
            <ChampSelect
              id="ed-statut"
              libelle="Statut"
              valeur={statut}
              toutesLibelle="Tous"
              options={OPTIONS_STATUT}
              onChange={(v) => { setStatut(v); setPage(0); }}
            />
            <ChampDate id="ed-du" libelle="Du" valeur={du} onChange={(v) => { setDu(v); setPage(0); }} />
            <ChampDate id="ed-au" libelle="Au" valeur={au} onChange={(v) => { setAu(v); setPage(0); }} />
          </BarreFiltres>

          {loadingHist ? <LoadingState /> : null}
          {erreurHist ? (
            <ErrorAlert>
              {erreurHist}{' '}
              <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerHistorique()}>
                Réessayer
              </button>
            </ErrorAlert>
          ) : null}

          {!loadingHist && !erreurHist && historique ? (
            historique.contenu.length === 0 ? (
              <EmptyState title="Aucune demande trouvée" />
            ) : (
              <div className="card">
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th scope="col">Numéro</th>
                        <th scope="col">Demandeur</th>
                        <th scope="col">Type</th>
                        <th scope="col">Période</th>
                        <th scope="col">Jours</th>
                        <th scope="col">Statut</th>
                        <th scope="col">Actions</th>
                      </tr>
                    </thead>
                    <tbody>
                      {historique.contenu.map((d) => (
                        <tr key={d.identifiant}>
                          <td>{d.numero ?? TIRET}</td>
                          <td>
                            <Link to={`/app/equipe/${encodeURIComponent(d.demandeur_identifiant)}`}>
                              <strong>{d.demandeur_nom ?? TIRET}</strong>
                            </Link>
                          </td>
                          <td>
                            {d.type_conge_libelle ||
                              (d.type_demande === 'CONGE'
                                ? intituleDemande(d)
                                : d.type_libelle ?? intituleDemande(d))}
                          </td>
                          <td>{periodeDemande(d)}</td>
                          <td>{d.jours_decomptes != null ? `${formatNombre(d.jours_decomptes, 1)} j` : TIRET}</td>
                          <td>
                            <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap', alignItems: 'center' }}>
                              <span>{libelleStatutDemandeM01(d)}</span>
                              {d.workflow_mode === 'MOTEUR' ? (
                                <span className="badge badge--default">Circuit workflow</span>
                              ) : null}
                            </div>
                            {d.workflow_mode === 'MOTEUR' && d.etape_courante_libelle ? (
                              <div className="small muted">{d.etape_courante_libelle}</div>
                            ) : null}
                          </td>
                          <td>
                            <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                              <button
                                type="button"
                                className="btn btn--secondary btn--sm"
                                onClick={() => setModalId(d.identifiant)}
                              >
                                Détail
                              </button>
                              {d.workflow_mode === 'MOTEUR' && d.statut === 'EN_COURS' ? (
                                <Link
                                  className="btn btn--ghost btn--sm"
                                  to={`/app/taches?objet_type=${encodeURIComponent(d.type_demande)}&objet_id=${encodeURIComponent(d.identifiant)}`}
                                >
                                  Mes tâches
                                </Link>
                              ) : null}
                            </div>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>

                {historique.total_pages > 1 ? (
                  <div className="pager">
                    <button
                      type="button"
                      className="btn btn--secondary btn--sm"
                      disabled={page <= 0}
                      onClick={() => setPage((p) => Math.max(0, p - 1))}
                    >
                      Précédent
                    </button>
                    <span className="small muted">Page {page + 1} sur {historique.total_pages}</span>
                    <button
                      type="button"
                      className="btn btn--secondary btn--sm"
                      disabled={page + 1 >= historique.total_pages}
                      onClick={() => setPage((p) => p + 1)}
                    >
                      Suivant
                    </button>
                  </div>
                ) : null}
              </div>
            )
          ) : null}
        </div>
      )}

      {refusCible ? (
        <DialogPanel
          label={`Refuser la demande ${refusCible.numero ?? ''}`}
          onClose={() => { if (!envoiRefus) setRefusCible(null); }}
          style={{ width: 'min(520px, 94vw)' }}
        >
          <form onSubmit={(e) => void confirmerRefus(e)}>
            <h2 id="refus-demande-ro-titre" style={{ marginTop: 0 }}>
              Refuser la demande {refusCible.numero ?? ''}
            </h2>
            <p className="small muted">
              Demandeur : <strong>{refusCible.demandeur_nom ?? TIRET}</strong>
            </p>
            {erreurAction ? <ErrorAlert>{erreurAction}</ErrorAlert> : null}
            <label className="field-label" htmlFor="motif-refus-modal-ro">
              Motif de refus (obligatoire, 1 à 2000 caractères)
            </label>
            <textarea
              id="motif-refus-modal-ro"
              className="field-input field-input--area"
              rows={3}
              maxLength={2000}
              required
              disabled={envoiRefus}
              value={motifRefus}
              onChange={(e) => setMotifRefus(e.target.value)}
            />
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8, marginTop: 12 }}>
              <button
                type="button"
                className="btn btn--ghost"
                disabled={envoiRefus}
                onClick={() => setRefusCible(null)}
              >
                Annuler
              </button>
              <button type="submit" className="btn btn--danger" disabled={envoiRefus}>
                {envoiRefus ? 'Refus en cours…' : 'Confirmer le refus'}
              </button>
            </div>
          </form>
        </DialogPanel>
      ) : null}

      {modalId ? (
        <DemandeEquipeDetailModal
          demandeId={modalId}
          moiCollaborateurId={moiCollabId}
          onClose={fermerModal}
          onDecision={(msg) => {
            setMessage(msg);
            void chargerAttente();
            if (onglet === 'historique') void chargerHistorique();
          }}
        />
      ) : null}
    </div>
  );
}
