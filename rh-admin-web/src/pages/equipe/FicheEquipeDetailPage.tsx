import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import {
  getDemandesEquipe,
  getEvaluationsManager,
  getFicheEquipe,
  getMonCollaborateur,
  getPresenceMembreEquipe,
  messageEquipeErreur,
  statutHttp,
  validerDemandeSuperieur,
  type DemandeAdministrativeDto,
  type EvaluationMobileItem,
  type FicheEquipeDto,
  type PageContrat,
  type PresenceEquipeDto,
} from '../../api/equipePortailApi';
import {
  getHistoriqueRegimeCollaborateur,
  messageRegimeErreur,
  type HistoriqueRegimeCollaborateurResponse,
} from '../../api/regimesApi';
import AffectationRegimeModal from '../../components/AffectationRegimeModal';
import BarreFiltres, { ChampDate, ChampSelect } from '../../components/BarreFiltres';
import { useConfirm } from '../../components/ConfirmDialog';
import { EmptyState, ErrorAlert, LoadingState, PageHeader } from '../../components/ui';
import { intituleDemande, periodeDemande } from '../../utils/demandes';
import {
  formatDate,
  formatDateHeure,
  formatHeure,
  formatHeuresMinutes,
  formatNombre,
  jourIso,
  TIRET,
} from '../../utils/format';
import DemandeEquipeDetailModal, { libelleStatutDemandeM01 } from './DemandeEquipeDetailModal';

type OngletFiche = 'infos' | 'presence' | 'demandes' | 'evaluations';

function ongletDepuisUrl(raw: string | null): OngletFiche {
  if (raw === 'presence' || raw === 'demandes' || raw === 'evaluations') return raw;
  return 'infos';
}

function periode30Jours(): { du: string; au: string } {
  const fin = new Date();
  const debut = new Date(fin);
  debut.setDate(debut.getDate() - 29);
  return { du: jourIso(debut), au: jourIso(fin) };
}

function joursEntre(du: string, au: string): number {
  return Math.round((Date.parse(`${au}T00:00:00Z`) - Date.parse(`${du}T00:00:00Z`)) / 86_400_000) + 1;
}

const OPTIONS_TYPE_DEMANDE = [
  { valeur: 'CONGE', libelle: 'Congé' },
  { valeur: 'AUTORISATION_SORTIE', libelle: 'Autorisation de sortie' },
  { valeur: 'ORDRE_MISSION', libelle: 'Ordre de mission' },
];

const OPTIONS_STATUT_DEMANDE = [
  { valeur: 'EN_VALIDATION_SUPERIEUR', libelle: 'En validation responsable' },
  { valeur: 'EN_VALIDATION_RRH', libelle: 'En validation RH' },
  { valeur: 'EN_COURS', libelle: 'En cours (workflow)' },
  { valeur: 'APPROUVEE', libelle: 'Approuvée' },
  { valeur: 'REFUSEE', libelle: 'Refusée' },
  { valeur: 'ANNULEE', libelle: 'Annulée' },
];

type Props = {
  initialFiche?: FicheEquipeDto | null;
  initialHistoriqueRegime?: HistoriqueRegimeCollaborateurResponse | null;
  initialAccesRefuse?: boolean;
};

export default function FicheEquipeDetailPage({
  initialFiche = null,
  initialHistoriqueRegime = null,
  initialAccesRefuse = false,
}: Props = {}) {
  const { id = '' } = useParams<{ id: string }>();
  const [searchParams, setSearchParams] = useSearchParams();
  const onglet = ongletDepuisUrl(searchParams.get('onglet'));
  const confirm = useConfirm();

  const [fiche, setFiche] = useState<FicheEquipeDto | null>(initialFiche);
  const [loadingFiche, setLoadingFiche] = useState(!initialFiche && !initialAccesRefuse);
  const [accesRefuse, setAccesRefuse] = useState(initialAccesRefuse);
  const [erreurFiche, setErreurFiche] = useState<string | null>(null);
  const [moiCollabId, setMoiCollabId] = useState<string | null>(null);

  // Onglet 1 : Régime
  const [historiqueRegime, setHistoriqueRegime] = useState<HistoriqueRegimeCollaborateurResponse | null>(
    initialHistoriqueRegime,
  );
  const [loadingRegime, setLoadingRegime] = useState(false);
  const [erreurRegime, setErreurRegime] = useState<string | null>(null);
  const [regimeModalOuvert, setRegimeModalOuvert] = useState(false);

  // Onglet 2 : Présence (30 derniers jours, max 31 j)
  const defautPresence = useMemo(() => periode30Jours(), []);
  const [presDu, setPresDu] = useState(defautPresence.du);
  const [presAu, setPresAu] = useState(defautPresence.au);
  const [presence, setPresence] = useState<PresenceEquipeDto | null>(null);
  const [loadingPresence, setLoadingPresence] = useState(false);
  const [erreurPresence, setErreurPresence] = useState<string | null>(null);

  // Onglet 3 : Demandes M01
  const [demType, setDemType] = useState('');
  const [demStatut, setDemStatut] = useState('');
  const [demDu, setDemDu] = useState('');
  const [demAu, setDemAu] = useState('');
  const [demPage, setDemPage] = useState(0);
  const [demandesPage, setDemandesPage] = useState<PageContrat<DemandeAdministrativeDto> | null>(null);
  const [loadingDemandes, setLoadingDemandes] = useState(false);
  const [erreurDemandes, setErreurDemandes] = useState<string | null>(null);
  const [demandeModalId, setDemandeModalId] = useState<string | null>(null);
  const [messageDemande, setMessageDemande] = useState<string | null>(null);

  // Onglet 4 : Évaluations
  const [evaluations, setEvaluations] = useState<EvaluationMobileItem[] | null>(null);
  const [loadingEvals, setLoadingEvals] = useState(false);
  const [erreurEvals, setErreurEvals] = useState<string | null>(null);

  const monteRef = useRef(true);
  const prevIdRef = useRef(id);
  const ficheReqIdRef = useRef(0);
  const regimeReqIdRef = useRef(0);
  const presenceReqIdRef = useRef(0);
  const demandesReqIdRef = useRef(0);
  const evalsReqIdRef = useRef(0);

  useEffect(() => {
    monteRef.current = true;
    return () => {
      monteRef.current = false;
    };
  }, []);

  useEffect(() => {
    if (prevIdRef.current === id) return;
    prevIdRef.current = id;
    ficheReqIdRef.current += 1;
    regimeReqIdRef.current += 1;
    presenceReqIdRef.current += 1;
    demandesReqIdRef.current += 1;
    evalsReqIdRef.current += 1;
    setFiche(null);
    setAccesRefuse(false);
    setErreurFiche(null);
    setHistoriqueRegime(null);
    setErreurRegime(null);
    setRegimeModalOuvert(false);
    setPresence(null);
    setErreurPresence(null);
    setDemandesPage(null);
    setErreurDemandes(null);
    setDemPage(0);
    setDemandeModalId(null);
    setMessageDemande(null);
    setEvaluations(null);
    setErreurEvals(null);
  }, [id]);

  const chargerFiche = useCallback(async () => {
    if (!id) return;
    const reqId = ++ficheReqIdRef.current;
    setLoadingFiche(true);
    setErreurFiche(null);
    setAccesRefuse(false);
    try {
      const f = await getFicheEquipe(id);
      if (!monteRef.current || reqId !== ficheReqIdRef.current) return;
      setFiche(f);
    } catch (e) {
      if (!monteRef.current || reqId !== ficheReqIdRef.current) return;
      const st = statutHttp(e);
      if (st === 403 || st === 404) {
        setAccesRefuse(true);
      } else {
        setErreurFiche(messageEquipeErreur(e, 'Impossible de charger la fiche du collaborateur.'));
      }
    } finally {
      if (monteRef.current && reqId === ficheReqIdRef.current) setLoadingFiche(false);
    }
  }, [id]);

  useEffect(() => {
    if (initialFiche || initialAccesRefuse) return;
    void chargerFiche();
    void getMonCollaborateur()
      .then((m) => {
        if (monteRef.current && typeof m.identifiant === 'string') setMoiCollabId(m.identifiant);
      })
      .catch(() => undefined);
  }, [chargerFiche, initialAccesRefuse, initialFiche]);

  useEffect(() => {
    if (fiche?.annuaire.nom_complet) {
      document.title = `${fiche.annuaire.nom_complet} — Mon équipe — RH-Évènement`;
    }
  }, [fiche?.annuaire.nom_complet]);

  const chargerRegime = useCallback(async () => {
    if (!id) return;
    const reqId = ++regimeReqIdRef.current;
    setLoadingRegime(true);
    setErreurRegime(null);
    try {
      const h = await getHistoriqueRegimeCollaborateur(id);
      if (!monteRef.current || reqId !== regimeReqIdRef.current) return;
      setHistoriqueRegime(h);
    } catch (e) {
      if (!monteRef.current || reqId !== regimeReqIdRef.current) return;
      setErreurRegime(messageRegimeErreur(e, 'Impossible de charger le régime de travail.'));
    } finally {
      if (monteRef.current && reqId === regimeReqIdRef.current) setLoadingRegime(false);
    }
  }, [id]);

  const chargerPresence = useCallback(async () => {
    if (!id) return;
    if (!presDu || !presAu || presAu < presDu) {
      setErreurPresence('La date de fin doit être postérieure ou égale à la date de début.');
      return;
    }
    if (joursEntre(presDu, presAu) > 31) {
      setErreurPresence('La période ne peut pas dépasser 31 jours.');
      return;
    }
    const reqId = ++presenceReqIdRef.current;
    setLoadingPresence(true);
    setErreurPresence(null);
    try {
      const p = await getPresenceMembreEquipe(id, presDu, presAu);
      if (!monteRef.current || reqId !== presenceReqIdRef.current) return;
      setPresence(p);
    } catch (e) {
      if (!monteRef.current || reqId !== presenceReqIdRef.current) return;
      setErreurPresence(messageEquipeErreur(e, 'Impossible de charger la présence.'));
    } finally {
      if (monteRef.current && reqId === presenceReqIdRef.current) setLoadingPresence(false);
    }
  }, [id, presAu, presDu]);

  const chargerDemandes = useCallback(async () => {
    if (!id) return;
    if (demDu && demAu && demAu < demDu) {
      setErreurDemandes('La date de fin doit être postérieure ou égale à la date de début.');
      return;
    }
    const reqId = ++demandesReqIdRef.current;
    setLoadingDemandes(true);
    setErreurDemandes(null);
    try {
      const res = await getDemandesEquipe({
        collaborateurId: id,
        statut: demStatut || undefined,
        typeDemande: demType || undefined,
        du: demDu || undefined,
        au: demAu || undefined,
        page: demPage,
        size: 20,
      });
      if (!monteRef.current || reqId !== demandesReqIdRef.current) return;
      setDemandesPage(res);
    } catch (e) {
      if (!monteRef.current || reqId !== demandesReqIdRef.current) return;
      setErreurDemandes(messageEquipeErreur(e, 'Impossible de charger les demandes.'));
    } finally {
      if (monteRef.current && reqId === demandesReqIdRef.current) setLoadingDemandes(false);
    }
  }, [demAu, demDu, demPage, demStatut, demType, id]);

  const chargerEvaluations = useCallback(async () => {
    if (!id) return;
    const reqId = ++evalsReqIdRef.current;
    setLoadingEvals(true);
    setErreurEvals(null);
    try {
      const liste = await getEvaluationsManager();
      if (!monteRef.current || reqId !== evalsReqIdRef.current) return;
      setEvaluations(liste.filter((e) => e.collaborateurIdentifiant === id));
    } catch (e) {
      if (!monteRef.current || reqId !== evalsReqIdRef.current) return;
      setErreurEvals(messageEquipeErreur(e, 'Impossible de charger les évaluations.'));
    } finally {
      if (monteRef.current && reqId === evalsReqIdRef.current) setLoadingEvals(false);
    }
  }, [id]);

  // Lazy loading par onglet (uniquement si la fiche principale est accessible)
  useEffect(() => {
    if (!fiche || fiche.annuaire.collaborateur_id !== id || accesRefuse) return;
    if (onglet === 'infos' && !historiqueRegime && !initialHistoriqueRegime) {
      void chargerRegime();
    } else if (onglet === 'presence' && !presence) {
      void chargerPresence();
    } else if (onglet === 'demandes') {
      void chargerDemandes();
    } else if (onglet === 'evaluations' && !evaluations) {
      void chargerEvaluations();
    }
  }, [
    accesRefuse,
    chargerDemandes,
    chargerEvaluations,
    chargerPresence,
    chargerRegime,
    evaluations,
    fiche,
    historiqueRegime,
    id,
    initialHistoriqueRegime,
    onglet,
    presence,
  ]);

  function changerOnglet(next: OngletFiche) {
    const p = new URLSearchParams(searchParams);
    p.set('onglet', next);
    setSearchParams(p);
  }

  async function validerDirect(d: DemandeAdministrativeDto) {
    const ok = await confirm({
      title: 'Valider cette demande ?',
      message: `Confirmer la validation de la demande ${d.numero ?? ''} ?`,
      confirmLabel: 'Valider',
      envoyer: async () => {
        await validerDemandeSuperieur(d.identifiant);
      },
    });
    if (ok) {
      setMessageDemande(`Demande ${d.numero ?? ''} validée.`);
      void chargerDemandes();
    }
  }

  if (loadingFiche) {
    return (
      <div className="page">
        <LoadingState />
      </div>
    );
  }

  if (accesRefuse) {
    return (
      <div className="panel empty access-denied">
        <h1 className="page__title">Accès refusé</h1>
        <p className="muted">Ce collaborateur ne fait pas partie de votre équipe.</p>
        <p className="empty__action">
          <Link className="btn btn--primary" to="/app/equipe">Retour à mon équipe</Link>
        </p>
      </div>
    );
  }

  if (erreurFiche || !fiche) {
    return (
      <div className="page">
        <ErrorAlert>
          {erreurFiche ?? 'Fiche indisponible.'}{' '}
          <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerFiche()}>
            Réessayer
          </button>
        </ErrorAlert>
      </div>
    );
  }

  const ann = fiche.annuaire;
  const sousTitre = [ann.poste_libelle, ann.unite_libelle].filter(Boolean).join(' · ');

  return (
    <div className="page">
      <nav aria-label="Fil d'Ariane" className="small muted" style={{ marginBottom: 8 }}>
        <Link to="/app/equipe">Mon équipe</Link> › <span>{ann.nom_complet}</span>
      </nav>

      <PageHeader title={ann.nom_complet} lead={sousTitre || undefined} />

      <div className="tabs" role="tablist" aria-label="Rubriques du collaborateur" style={{ marginBottom: 16 }}>
        <button
          type="button"
          role="tab"
          aria-selected={onglet === 'infos'}
          className={`tab${onglet === 'infos' ? ' tab--active' : ''}`}
          onClick={() => changerOnglet('infos')}
        >
          Informations &amp; Régime
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={onglet === 'presence'}
          className={`tab${onglet === 'presence' ? ' tab--active' : ''}`}
          onClick={() => changerOnglet('presence')}
        >
          Pointages &amp; Temps
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={onglet === 'demandes'}
          className={`tab${onglet === 'demandes' ? ' tab--active' : ''}`}
          onClick={() => changerOnglet('demandes')}
        >
          Demandes
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={onglet === 'evaluations'}
          className={`tab${onglet === 'evaluations' ? ' tab--active' : ''}`}
          onClick={() => changerOnglet('evaluations')}
        >
          Évaluations
        </button>
      </div>

      {/* Onglet 1 : Informations & Régime */}
      {onglet === 'infos' ? (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="panel" style={{ padding: 16 }}>
            <h2 style={{ marginTop: 0, fontSize: '1.1rem' }}>Annuaire professionnel</h2>
            <dl style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: '10px 16px', margin: 0 }}>
              <div>
                <dt className="small muted">Nom complet</dt>
                <dd style={{ margin: 0 }}><strong>{ann.nom_complet}</strong></dd>
              </div>
              <div>
                <dt className="small muted">Poste</dt>
                <dd style={{ margin: 0 }}>{ann.poste_libelle ?? TIRET}</dd>
              </div>
              <div>
                <dt className="small muted">Intitulé de rôle</dt>
                <dd style={{ margin: 0 }}>{ann.intitule_role ?? TIRET}</dd>
              </div>
              <div>
                <dt className="small muted">Unité</dt>
                <dd style={{ margin: 0 }}>{ann.unite_libelle ?? TIRET}</dd>
              </div>
              <div>
                <dt className="small muted">Responsable</dt>
                <dd style={{ margin: 0 }}>{ann.responsable?.nom_complet ?? TIRET}</dd>
              </div>
              <div>
                <dt className="small muted">Courriel professionnel</dt>
                <dd style={{ margin: 0 }}>{ann.courriel_professionnel ?? TIRET}</dd>
              </div>
            </dl>
          </div>

          <div className="panel" style={{ padding: 16 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8, marginBottom: 12 }}>
              <h2 style={{ margin: 0, fontSize: '1.1rem' }}>Régime de travail</h2>
              <button
                type="button"
                className="btn btn--primary btn--sm"
                onClick={() => setRegimeModalOuvert(true)}
              >
                Gérer le régime
              </button>
            </div>

            {loadingRegime ? <LoadingState /> : null}
            {erreurRegime ? (
              <ErrorAlert>
                {erreurRegime}{' '}
                <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerRegime()}>
                  Réessayer
                </button>
              </ErrorAlert>
            ) : null}

            {!loadingRegime && !erreurRegime && historiqueRegime ? (
              <>
                <p style={{ marginTop: 0 }}>
                  Régime en vigueur :{' '}
                  <span className="badge badge--info">
                    {historiqueRegime.regime_actuel.libelle} (
                    {historiqueRegime.regime_actuel.mode_calcul === 'FORFAIT_JOURS'
                      ? `Forfait ${historiqueRegime.regime_actuel.forfait_jours_mensuel ?? 26} j`
                      : `${formatNombre(historiqueRegime.regime_actuel.heures_hebdomadaires, 2)} h/sem`}
                    )
                  </span>
                </p>

                {historiqueRegime.affectations.length === 0 ? (
                  <p className="small muted">Aucune affectation spécifique enregistrée (régime par défaut).</p>
                ) : (
                  <div className="table-wrap">
                    <table className="data-table">
                      <thead>
                        <tr>
                          <th scope="col">Régime</th>
                          <th scope="col">Du</th>
                          <th scope="col">Au</th>
                          <th scope="col">Motif</th>
                          <th scope="col">Défini par</th>
                        </tr>
                      </thead>
                      <tbody>
                        {historiqueRegime.affectations.map((a) => (
                          <tr key={a.id}>
                            <td>{a.regime_libelle}</td>
                            <td>{formatDate(a.date_debut)}</td>
                            <td>{a.date_fin ? formatDate(a.date_fin) : 'En cours'}</td>
                            <td>{a.motif ?? TIRET}</td>
                            <td>{a.cree_par_nom ?? a.cree_par_role}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </>
            ) : null}
          </div>
        </div>
      ) : null}

      {/* Onglet 2 : Pointages & Temps */}
      {onglet === 'presence' ? (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <div className="panel" style={{ padding: 14 }}>
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 12, alignItems: 'flex-end', justifyContent: 'space-between' }}>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 12, alignItems: 'flex-end' }}>
                <ChampDate id="pres-du" libelle="Du" valeur={presDu} onChange={setPresDu} />
                <ChampDate id="pres-au" libelle="Au (max 31 j)" valeur={presAu} onChange={setPresAu} />
                <button type="button" className="btn btn--primary" onClick={() => void chargerPresence()}>
                  Actualiser
                </button>
              </div>
              <Link
                className="btn btn--secondary btn--sm"
                to={`/app/equipe/temps-travail?eq_collab=${encodeURIComponent(id)}`}
              >
                Voir dans Temps de travail &amp; Export
              </Link>
            </div>
          </div>

          {loadingPresence ? <LoadingState /> : null}
          {erreurPresence ? (
            <ErrorAlert>
              {erreurPresence}{' '}
              <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerPresence()}>
                Réessayer
              </button>
            </ErrorAlert>
          ) : null}

          {!loadingPresence && !erreurPresence && presence ? (
            <>
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(160px, 1fr))', gap: 10 }}>
                <div className="card" style={{ padding: 12 }}>
                  <div className="small muted">Journées pointées</div>
                  <strong style={{ fontSize: '1.25rem' }}>{presence.synthese.journees_pointees}</strong>
                </div>
                <div className="card" style={{ padding: 12 }}>
                  <div className="small muted">Temps total</div>
                  <strong style={{ fontSize: '1.25rem' }}>{formatHeuresMinutes(presence.synthese.temps_total_minutes)}</strong>
                </div>
                <div className="card" style={{ padding: 12 }}>
                  <div className="small muted">Retards</div>
                  <strong style={{ fontSize: '1.25rem' }}>
                    {presence.synthese.retards_nombre} ({formatHeuresMinutes(presence.synthese.retards_cumul_minutes)})
                  </strong>
                </div>
                <div className="card" style={{ padding: 12 }}>
                  <div className="small muted">Journées incomplètes</div>
                  <strong style={{ fontSize: '1.25rem' }}>{presence.synthese.journees_incompletes}</strong>
                </div>
                <div className="card" style={{ padding: 12 }}>
                  <div className="small muted">Pointages manuels</div>
                  <strong style={{ fontSize: '1.25rem' }}>
                    {presence.synthese.pointages_manuels_valides} validés · {presence.synthese.pointages_manuels_en_attente} en attente
                  </strong>
                </div>
                <div className="card" style={{ padding: 12 }}>
                  <div className="small muted">Heures sup comptées</div>
                  <strong style={{ fontSize: '1.25rem' }}>{formatHeuresMinutes(presence.synthese.heures_sup_minutes)}</strong>
                </div>
              </div>

              <div className="panel" style={{ padding: 16 }}>
                <h2 style={{ marginTop: 0, fontSize: '1.05rem' }}>Journées de la période</h2>
                {presence.journees.length === 0 ? (
                  <EmptyState title="Aucun pointage sur la période" />
                ) : (
                  <div className="table-wrap">
                    <table className="data-table">
                      <thead>
                        <tr>
                          <th scope="col">Date</th>
                          <th scope="col">Site</th>
                          <th scope="col">Pointages</th>
                          <th scope="col">Temps travaillé</th>
                          <th scope="col">Retard</th>
                          <th scope="col">État</th>
                        </tr>
                      </thead>
                      <tbody>
                        {presence.journees.map((j) => (
                          <tr key={`${j.journee}-${j.site_id ?? 'none'}`}>
                            <td>{formatDate(j.journee)}</td>
                            <td>{j.site_libelle ?? TIRET}</td>
                            <td>
                              <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                                {j.pointages.map((pt) => (
                                  <div key={pt.id} className="small">
                                    <strong>{pt.type_libelle ?? pt.type}</strong> {formatHeure(pt.server_ts)}{' '}
                                    {pt.manuel ? <span className="badge badge--default">manuel</span> : null}{' '}
                                    {pt.statut.startsWith('REJETE') ? (
                                      <span className="badge badge--danger">
                                        Refusé{pt.motif_rejet ? ` : ${pt.motif_rejet}` : ''}
                                      </span>
                                    ) : null}
                                  </div>
                                ))}
                              </div>
                            </td>
                            <td>{formatHeuresMinutes(j.temps_minutes)}</td>
                            <td>
                              {j.retard_minutes == null
                                ? TIRET
                                : j.retard_minutes === 0
                                  ? 'À l’heure'
                                  : formatHeuresMinutes(j.retard_minutes)}
                            </td>
                            <td>
                              {j.etat ? (
                                <span
                                  className={`badge ${
                                    j.etat === 'COMPLET'
                                      ? 'badge--success'
                                      : j.etat === 'INCOMPLET'
                                        ? 'badge--warning'
                                        : 'badge--default'
                                  }`}
                                >
                                  {j.etat_libelle ?? j.etat}
                                </span>
                              ) : (
                                TIRET
                              )}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>

              {presence.pointages_manuels.length > 0 ? (
                <div className="panel" style={{ padding: 16 }}>
                  <h2 style={{ marginTop: 0, fontSize: '1.05rem' }}>Pointages manuels sur la période</h2>
                  <div className="table-wrap">
                    <table className="data-table">
                      <thead>
                        <tr>
                          <th scope="col">Numéro</th>
                          <th scope="col">Type &amp; Heure</th>
                          <th scope="col">Statut</th>
                          <th scope="col">Action</th>
                        </tr>
                      </thead>
                      <tbody>
                        {presence.pointages_manuels.map((pm) => (
                          <tr key={pm.id}>
                            <td>{pm.numero ?? TIRET}</td>
                            <td>{pm.type} · {formatDateHeure(pm.heure_declaree)}</td>
                            <td>{pm.statut_libelle ?? pm.statut}</td>
                            <td>
                              {pm.statut === 'EN_ATTENTE' ? (
                                <Link
                                  className="btn btn--primary btn--sm"
                                  to={`/app/equipe/pointages?onglet=manuels&demandeId=${encodeURIComponent(pm.id)}`}
                                >
                                  Traiter
                                </Link>
                              ) : (
                                TIRET
                              )}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </div>
              ) : null}
            </>
          ) : null}
        </div>
      ) : null}

      {/* Onglet 3 : Demandes M01 */}
      {onglet === 'demandes' ? (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          {messageDemande ? (
            <div className="alert alert--success" role="status">{messageDemande}</div>
          ) : null}

          <BarreFiltres
            id="fiche-equipe-demandes"
            nbResultats={demandesPage?.contenu.length ?? 0}
            nbTotal={demandesPage?.total_elements}
            nbActifs={[demType, demStatut, demDu, demAu].filter(Boolean).length}
            onReinitialiser={() => {
              setDemType('');
              setDemStatut('');
              setDemDu('');
              setDemAu('');
              setDemPage(0);
            }}
          >
            <ChampSelect
              id="fe-dem-type"
              libelle="Type"
              valeur={demType}
              toutesLibelle="Tous"
              options={OPTIONS_TYPE_DEMANDE}
              onChange={(v) => { setDemType(v); setDemPage(0); }}
            />
            <ChampSelect
              id="fe-dem-statut"
              libelle="Statut"
              valeur={demStatut}
              toutesLibelle="Tous"
              options={OPTIONS_STATUT_DEMANDE}
              onChange={(v) => { setDemStatut(v); setDemPage(0); }}
            />
            <ChampDate id="fe-dem-du" libelle="Du" valeur={demDu} onChange={(v) => { setDemDu(v); setDemPage(0); }} />
            <ChampDate id="fe-dem-au" libelle="Au" valeur={demAu} onChange={(v) => { setDemAu(v); setDemPage(0); }} />
          </BarreFiltres>

          {loadingDemandes ? <LoadingState /> : null}
          {erreurDemandes ? (
            <ErrorAlert>
              {erreurDemandes}{' '}
              <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerDemandes()}>
                Réessayer
              </button>
            </ErrorAlert>
          ) : null}

          {!loadingDemandes && !erreurDemandes && demandesPage ? (
            demandesPage.contenu.length === 0 ? (
              <EmptyState title="Aucune demande M01 sur ces critères" />
            ) : (
              <div className="card">
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th scope="col">Numéro</th>
                        <th scope="col">Type</th>
                        <th scope="col">Période</th>
                        <th scope="col">Jours</th>
                        <th scope="col">Statut</th>
                        <th scope="col">Actions</th>
                      </tr>
                    </thead>
                    <tbody>
                      {demandesPage.contenu.map((d) => {
                        const peutDecider =
                          d.workflow_mode !== 'MOTEUR' &&
                          d.statut === 'EN_VALIDATION_SUPERIEUR' &&
                          (!moiCollabId ||
                            !d.valideur_attendu_identifiant ||
                            d.valideur_attendu_identifiant === moiCollabId);
                        return (
                          <tr key={d.identifiant}>
                            <td>{d.numero ?? TIRET}</td>
                            <td>
                              {d.type_conge_libelle ||
                                (d.type_demande === 'CONGE'
                                  ? intituleDemande(d)
                                  : d.type_libelle ?? intituleDemande(d))}
                            </td>
                            <td>{periodeDemande(d)}</td>
                            <td>{d.jours_decomptes != null ? `${formatNombre(d.jours_decomptes, 1)} j` : TIRET}</td>
                            <td>
                              <span>{libelleStatutDemandeM01(d)}</span>
                              {d.workflow_mode === 'MOTEUR' && d.etape_courante_libelle ? (
                                <div className="small muted">{d.etape_courante_libelle}</div>
                              ) : null}
                            </td>
                            <td>
                              <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                                <button
                                  type="button"
                                  className="btn btn--secondary btn--sm"
                                  onClick={() => setDemandeModalId(d.identifiant)}
                                >
                                  Détail
                                </button>
                                {peutDecider ? (
                                  <button
                                    type="button"
                                    className="btn btn--primary btn--sm"
                                    onClick={() => void validerDirect(d)}
                                  >
                                    Valider
                                  </button>
                                ) : null}
                                {d.workflow_mode === 'MOTEUR' && d.statut === 'EN_COURS' ? (
                                  <Link
                                    className="btn btn--ghost btn--sm"
                                    to={`/app/taches?objet_type=${encodeURIComponent(d.type_demande)}&objet_id=${encodeURIComponent(d.identifiant)}`}
                                  >
                                    Traiter dans Tâches workflow
                                  </Link>
                                ) : null}
                              </div>
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>

                {demandesPage.total_pages > 1 ? (
                  <div className="pager">
                    <button
                      type="button"
                      className="btn btn--secondary btn--sm"
                      disabled={demPage <= 0}
                      onClick={() => setDemPage((p) => Math.max(0, p - 1))}
                    >
                      Précédent
                    </button>
                    <span className="small muted">Page {demPage + 1} sur {demandesPage.total_pages}</span>
                    <button
                      type="button"
                      className="btn btn--secondary btn--sm"
                      disabled={demPage + 1 >= demandesPage.total_pages}
                      onClick={() => setDemPage((p) => p + 1)}
                    >
                      Suivant
                    </button>
                  </div>
                ) : null}
              </div>
            )
          ) : null}
        </div>
      ) : null}

      {/* Onglet 4 : Évaluations */}
      {onglet === 'evaluations' ? (
        <div>
          {loadingEvals ? <LoadingState /> : null}
          {erreurEvals ? (
            <ErrorAlert>
              {erreurEvals}{' '}
              <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerEvaluations()}>
                Réessayer
              </button>
            </ErrorAlert>
          ) : null}
          {!loadingEvals && !erreurEvals && evaluations ? (
            evaluations.length === 0 ? (
              <EmptyState title="Aucune évaluation pour ce collaborateur" />
            ) : (
              <div className="card">
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th scope="col">Campagne</th>
                        <th scope="col">Famille / Niveau</th>
                        <th scope="col">Étape actuelle</th>
                        <th scope="col">Statut</th>
                        <th scope="col">Score /20</th>
                        <th scope="col">Validations</th>
                        <th scope="col">Action</th>
                      </tr>
                    </thead>
                    <tbody>
                      {evaluations.map((ev) => (
                        <tr key={ev.identifiant}>
                          <td>{ev.campaignNom}</td>
                          <td>
                            {[ev.familleMetierLibelle, ev.niveauSenioriteLibelle].filter(Boolean).join(' · ') || TIRET}
                          </td>
                          <td>{ev.etapeActuelle}</td>
                          <td>{ev.statut}</td>
                          <td>{ev.scoreSur20 != null ? `${ev.scoreSur20} / 20` : TIRET}</td>
                          <td className="small">
                            <div>Collab. : {ev.validationCollaborateurLe ? formatDate(ev.validationCollaborateurLe) : 'En attente'}</div>
                            <div>Resp. : {ev.validationSuperieurLe ? formatDate(ev.validationSuperieurLe) : 'En attente'}</div>
                          </td>
                          <td>
                            <Link
                              className="btn btn--primary btn--sm"
                              to={`/app/equipe/evaluations/${encodeURIComponent(ev.identifiant)}`}
                            >
                              Consulter / Noter
                            </Link>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            )
          ) : null}
        </div>
      ) : null}

      {regimeModalOuvert ? (
        <AffectationRegimeModal
          collaborateurId={id}
          collaborateurNom={ann.nom_complet}
          onClose={() => setRegimeModalOuvert(false)}
          onModifie={() => void chargerRegime()}
        />
      ) : null}

      {demandeModalId ? (
        <DemandeEquipeDetailModal
          demandeId={demandeModalId}
          moiCollaborateurId={moiCollabId}
          onClose={() => setDemandeModalId(null)}
          onDecision={(msg) => {
            setMessageDemande(msg);
            void chargerDemandes();
          }}
        />
      ) : null}
    </div>
  );
}
