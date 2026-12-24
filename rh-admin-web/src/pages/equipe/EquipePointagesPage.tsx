import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  annulerDemandeHeuresSupRo,
  creerDemandeHeuresSupRo,
  creerUrgenceHeuresSupRo,
  getDemandeManuelleDetailRo,
  getDemandesManuellesAValider,
  getHeuresSupBeneficiairesPossibles,
  getMesDemandesHeuresSup,
  getMesHeuresSupComptees,
  getPointagesEquipe,
  messageEquipeErreur,
  refuserDemandeManuelleRo,
  validerDemandeManuelleRo,
  type BeneficiairePossibleDto,
  type DemandeManuelleDetailDto,
  type DemandeManuelleDto,
  type PointagesEquipePageDto,
} from '../../api/equipePortailApi';
import { LIBELLES_ETAT_COMPTEES, type DemandeHeuresSup, type HeuresComptees } from '../../api/heuresSupApi';
import type { PresenceSite } from '../../api/presenceApi';
import { getEquipeCollaborateurs, getSitesMobile } from '../../api/regimesApi';
import type { CollaborateurRow } from '../../api/rhClient';
import BarreFiltres, { ChampDate, ChampSelect } from '../../components/BarreFiltres';
import { useConfirm } from '../../components/ConfirmDialog';
import FiltreCollaborateur from '../../components/FiltreCollaborateur';
import SelecteurCollaborateursMulti from '../../components/SelecteurCollaborateursMulti';
import UrgenceHeuresSupModal from '../../components/UrgenceHeuresSupModal';
import { EmptyState, ErrorAlert, LoadingState, PageHeader } from '../../components/ui';
import { DialogPanel } from '../../components/useDialogA11y';
import { BandeauSignaux, libelleEcheance, PastilleVigilance } from '../../components/VigilanceManuelle';
import {
  formatDate,
  formatDateHeure,
  formatHeure,
  formatHeuresMinutes,
  formatNombre,
  formatPeriode,
  jourIso,
  TIRET,
} from '../../utils/format';
import { membresVersCollaborateurRows } from './EquipeTempsTravailPage';

type OngletPointages = 'pointages' | 'manuels' | 'heures-sup';

function ongletDepuisUrl(raw: string | null): OngletPointages {
  if (raw === 'manuels' || raw === 'heures-sup') return raw;
  return 'pointages';
}

function periode7Jours(): { du: string; au: string } {
  const fin = new Date();
  const debut = new Date(fin);
  debut.setDate(debut.getDate() - 6);
  return { du: jourIso(debut), au: jourIso(fin) };
}

function joursEntre(du: string, au: string): number {
  return Math.round((Date.parse(`${au}T00:00:00Z`) - Date.parse(`${du}T00:00:00Z`)) / 86_400_000) + 1;
}

const OPTIONS_STATUT_HS = [
  { valeur: 'EN_ATTENTE', libelle: 'En attente' },
  { valeur: 'VALIDEE', libelle: 'Validée' },
  { valeur: 'REFUSEE', libelle: 'Refusée' },
  { valeur: 'ANNULEE', libelle: 'Annulée' },
  { valeur: 'EXPIREE', libelle: 'Expirée' },
];

type Props = {
  initialPointages?: PointagesEquipePageDto | null;
  initialManuels?: DemandeManuelleDto[] | null;
  initialHeuresSup?: DemandeHeuresSup[] | null;
};

export default function EquipePointagesPage({
  initialPointages = null,
  initialManuels = null,
  initialHeuresSup = null,
}: Props = {}) {
  const [searchParams, setSearchParams] = useSearchParams();
  const onglet = ongletDepuisUrl(searchParams.get('onglet'));
  const demandeIdUrl = searchParams.get('demandeId');
  const confirm = useConfirm();

  const [equipeCollabs, setEquipeCollabs] = useState<CollaborateurRow[]>([]);
  const [sites, setSites] = useState<Pick<PresenceSite, 'id' | 'code' | 'libelle'>[]>([]);

  // Onglet 1 : Pointages bruts & refus
  const defaut7j = useMemo(() => periode7Jours(), []);
  const [ptDu, setPtDu] = useState(defaut7j.du);
  const [ptAu, setPtAu] = useState(defaut7j.au);
  const [ptQ, setPtQ] = useState('');
  const [ptCollabId, setPtCollabId] = useState('');
  const [ptSiteId, setPtSiteId] = useState('');
  const [ptPage, setPtPage] = useState(0);
  const [pointagesPage, setPointagesPage] = useState<PointagesEquipePageDto | null>(initialPointages);
  const [loadingPt, setLoadingPt] = useState(false);
  const [erreurPt, setErreurPt] = useState<string | null>(null);

  // Onglet 2 : Pointages manuels à valider
  const [manuels, setManuels] = useState<DemandeManuelleDto[]>(initialManuels ?? []);
  const [loadingManuels, setLoadingManuels] = useState(false);
  const [erreurManuels, setErreurManuels] = useState<string | null>(null);
  const [manuelDetailId, setManuelDetailId] = useState<string | null>(demandeIdUrl);
  const [manuelDetail, setManuelDetail] = useState<DemandeManuelleDetailDto | null>(null);
  const [loadingManuelDetail, setLoadingManuelDetail] = useState(false);
  const [erreurManuelDetail, setErreurManuelDetail] = useState<string | null>(null);
  const [commentaireManuel, setCommentaireManuel] = useState('');
  const [motifRefusManuel, setMotifRefusManuel] = useState('');
  const [modeRefusManuel, setModeRefusManuel] = useState(false);
  const [envoiManuel, setEnvoiManuel] = useState(false);
  const [erreurDecisionManuel, setErreurDecisionManuel] = useState<string | null>(null);

  // Onglet 3 : Heures sup
  const [hsStatut, setHsStatut] = useState('');
  const [demandesHs, setDemandesHs] = useState<DemandeHeuresSup[]>(initialHeuresSup ?? []);
  const [heuresComptees, setHeuresComptees] = useState<HeuresComptees[]>([]);
  const [beneficiaires, setBeneficiaires] = useState<BeneficiairePossibleDto[]>([]);
  const [loadingHs, setLoadingHs] = useState(false);
  const [erreurHs, setErreurHs] = useState<string | null>(null);
  const [compteesOuvert, setCompteesOuvert] = useState(false);
  const [hsModalOuvert, setHsModalOuvert] = useState(false);
  const [urgenceHsOuvert, setUrgenceHsOuvert] = useState(false);
  const [hsSelection, setHsSelection] = useState<string[]>([]);
  const [hsSiteId, setHsSiteId] = useState('');
  const [hsDateDebut, setHsDateDebut] = useState(() => jourIso());
  const [hsDateFin, setHsDateFin] = useState('');
  const [hsAvant, setHsAvant] = useState(0);
  const [hsApres, setHsApres] = useState(60);
  const [hsMotif, setHsMotif] = useState('');
  const [erreurHsForm, setErreurHsForm] = useState<string | null>(null);
  const [envoiHs, setEnvoiHs] = useState(false);

  const [message, setMessage] = useState<string | null>(null);

  const monteRef = useRef(true);
  const ptReqIdRef = useRef(0);
  const manuelsReqIdRef = useRef(0);
  const hsReqIdRef = useRef(0);
  const manuelDetailReqIdRef = useRef(0);
  useEffect(() => {
    monteRef.current = true;
    return () => {
      monteRef.current = false;
    };
  }, []);

  useEffect(() => {
    if (demandeIdUrl) setManuelDetailId(demandeIdUrl);
  }, [demandeIdUrl]);

  useEffect(() => {
    void getEquipeCollaborateurs()
      .then((m) => { if (monteRef.current) setEquipeCollabs(membresVersCollaborateurRows(m)); })
      .catch(() => undefined);
    void getSitesMobile()
      .then((s) => {
        if (!monteRef.current) return;
        setSites(s);
        if (s.length > 0) setHsSiteId((prev) => prev || s[0].id);
      })
      .catch(() => undefined);
    if (!initialManuels && onglet !== 'manuels') {
      const reqId = ++manuelsReqIdRef.current;
      void getDemandesManuellesAValider()
        .then((m) => {
          if (monteRef.current && reqId === manuelsReqIdRef.current) setManuels(m);
        })
        .catch(() => undefined);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const chargerPointages = useCallback(async () => {
    if (ptDu && ptAu && ptAu < ptDu) {
      setErreurPt('La date de fin doit être postérieure ou égale à la date de début.');
      return;
    }
    if (ptDu && ptAu && joursEntre(ptDu, ptAu) > 31) {
      setErreurPt('La période ne peut pas dépasser 31 jours.');
      return;
    }
    const reqId = ++ptReqIdRef.current;
    setLoadingPt(true);
    setErreurPt(null);
    try {
      const res = await getPointagesEquipe({
        du: ptDu || undefined,
        au: ptAu || undefined,
        q: ptQ.slice(0, 100) || undefined,
        collaborateur_id: ptCollabId || undefined,
        site_id: ptSiteId || undefined,
        page: ptPage,
        size: 20,
      });
      if (!monteRef.current || reqId !== ptReqIdRef.current) return;
      setPointagesPage(res);
    } catch (e) {
      if (!monteRef.current || reqId !== ptReqIdRef.current) return;
      setErreurPt(messageEquipeErreur(e, 'Impossible de charger les pointages de l’équipe.'));
    } finally {
      if (monteRef.current && reqId === ptReqIdRef.current) setLoadingPt(false);
    }
  }, [ptAu, ptCollabId, ptDu, ptPage, ptQ, ptSiteId]);

  const chargerManuels = useCallback(async () => {
    const reqId = ++manuelsReqIdRef.current;
    setLoadingManuels(true);
    setErreurManuels(null);
    try {
      const liste = await getDemandesManuellesAValider();
      if (!monteRef.current || reqId !== manuelsReqIdRef.current) return;
      setManuels(liste);
    } catch (e) {
      if (!monteRef.current || reqId !== manuelsReqIdRef.current) return;
      setErreurManuels(messageEquipeErreur(e, 'Impossible de charger les pointages manuels à valider.'));
    } finally {
      if (monteRef.current && reqId === manuelsReqIdRef.current) setLoadingManuels(false);
    }
  }, []);

  const chargerHeuresSup = useCallback(async () => {
    const reqId = ++hsReqIdRef.current;
    setLoadingHs(true);
    setErreurHs(null);
    try {
      const [dem, comp, ben] = await Promise.all([
        getMesDemandesHeuresSup(hsStatut || undefined),
        getMesHeuresSupComptees(),
        getHeuresSupBeneficiairesPossibles(),
      ]);
      if (!monteRef.current || reqId !== hsReqIdRef.current) return;
      setDemandesHs(dem);
      setHeuresComptees(comp);
      setBeneficiaires(ben);
    } catch (e) {
      if (!monteRef.current || reqId !== hsReqIdRef.current) return;
      setErreurHs(messageEquipeErreur(e, 'Impossible de charger vos demandes d’heures supplémentaires.'));
    } finally {
      if (monteRef.current && reqId === hsReqIdRef.current) setLoadingHs(false);
    }
  }, [hsStatut]);

  useEffect(() => {
    if (onglet === 'pointages' && !initialPointages) void chargerPointages();
    else if (onglet === 'manuels' && !initialManuels) void chargerManuels();
    else if (onglet === 'heures-sup' && !initialHeuresSup) void chargerHeuresSup();
  }, [chargerHeuresSup, chargerManuels, chargerPointages, initialHeuresSup, initialManuels, initialPointages, onglet]);

  useEffect(() => {
    const reqId = ++manuelDetailReqIdRef.current;
    if (!manuelDetailId) {
      setManuelDetail(null);
      setLoadingManuelDetail(false);
      return;
    }
    setLoadingManuelDetail(true);
    setErreurManuelDetail(null);
    setErreurDecisionManuel(null);
    setCommentaireManuel('');
    setMotifRefusManuel('');
    setModeRefusManuel(false);
    void getDemandeManuelleDetailRo(manuelDetailId)
      .then((d) => {
        if (monteRef.current && reqId === manuelDetailReqIdRef.current) setManuelDetail(d);
      })
      .catch((e) => {
        if (monteRef.current && reqId === manuelDetailReqIdRef.current) {
          setErreurManuelDetail(messageEquipeErreur(e, 'Impossible de charger le détail du pointage manuel.'));
        }
      })
      .finally(() => {
        if (monteRef.current && reqId === manuelDetailReqIdRef.current) setLoadingManuelDetail(false);
      });
  }, [manuelDetailId]);

  function changerOnglet(next: OngletPointages) {
    const p = new URLSearchParams(searchParams);
    p.set('onglet', next);
    setSearchParams(p);
  }

  function fermerManuelModal() {
    setManuelDetailId(null);
    if (searchParams.has('demandeId')) {
      const p = new URLSearchParams(searchParams);
      p.delete('demandeId');
      setSearchParams(p, { replace: true });
    }
  }

  async function validerManuel() {
    if (!manuelDetail) return;
    const comm = commentaireManuel.trim();
    if (manuelDetail.avec_signal && (comm.length < 10 || comm.length > 500)) {
      setErreurDecisionManuel(
        'Un commentaire de 10 à 500 caractères est obligatoire en présence d’un signal de vigilance.',
      );
      return;
    }
    setEnvoiManuel(true);
    setErreurDecisionManuel(null);
    try {
      await validerDemandeManuelleRo(manuelDetail.id, comm || undefined);
      if (!monteRef.current) return;
      setMessage(`Pointage manuel ${manuelDetail.numero ?? ''} validé.`);
      fermerManuelModal();
      void chargerManuels();
    } catch (e) {
      if (!monteRef.current) return;
      setErreurDecisionManuel(messageEquipeErreur(e, 'Impossible de valider ce pointage manuel.'));
    } finally {
      if (monteRef.current) setEnvoiManuel(false);
    }
  }

  async function refuserManuel() {
    if (!manuelDetail) return;
    const motif = motifRefusManuel.trim();
    if (!motif || motif.length > 500) {
      setErreurDecisionManuel('Le motif de refus est obligatoire (1 à 500 caractères).');
      return;
    }
    setEnvoiManuel(true);
    setErreurDecisionManuel(null);
    try {
      await refuserDemandeManuelleRo(manuelDetail.id, motif);
      if (!monteRef.current) return;
      setMessage(`Pointage manuel ${manuelDetail.numero ?? ''} refusé.`);
      fermerManuelModal();
      void chargerManuels();
    } catch (e) {
      if (!monteRef.current) return;
      setErreurDecisionManuel(messageEquipeErreur(e, 'Impossible de refuser ce pointage manuel.'));
    } finally {
      if (monteRef.current) setEnvoiManuel(false);
    }
  }

  async function soumettreHeuresSup(e: React.FormEvent) {
    e.preventDefault();
    setErreurHsForm(null);
    if (hsSelection.length === 0 || hsSelection.length > 50) {
      setErreurHsForm('Sélectionnez entre 1 et 50 bénéficiaires.');
      return;
    }
    if (!hsSiteId) {
      setErreurHsForm('Sélectionnez un site.');
      return;
    }
    if (!hsDateDebut) {
      setErreurHsForm('Indiquez la date de début.');
      return;
    }
    const dateFin = hsDateFin || hsDateDebut;
    if (dateFin < hsDateDebut) {
      setErreurHsForm('La date de fin doit être postérieure ou égale à la date de début.');
      return;
    }
    if ((hsAvant ?? 0) <= 0 && (hsApres ?? 0) <= 0) {
      setErreurHsForm('Indiquez une ouverture avant ou après l’horaire (> 0 min).');
      return;
    }
    if (!hsMotif.trim()) {
      setErreurHsForm('Le motif est obligatoire.');
      return;
    }
    setEnvoiHs(true);
    try {
      const cree = await creerDemandeHeuresSupRo({
        collaborateur_ids: hsSelection,
        site_id: hsSiteId,
        date_debut: hsDateDebut,
        date_fin: dateFin,
        ouverture_avant_minutes: hsAvant,
        ouverture_apres_minutes: hsApres,
        motif: hsMotif.trim(),
      });
      if (!monteRef.current) return;
      setMessage(`Demande d’heures sup ${cree.numero ?? cree.reference} enregistrée.`);
      setHsModalOuvert(false);
      setHsSelection([]);
      setHsMotif('');
      void chargerHeuresSup();
    } catch (err) {
      if (!monteRef.current) return;
      setErreurHsForm(messageEquipeErreur(err, 'Impossible de créer la demande d’heures sup.'));
    } finally {
      if (monteRef.current) setEnvoiHs(false);
    }
  }

  async function annulerHs(d: DemandeHeuresSup) {
    const ok = await confirm({
      title: 'Annuler cette demande d’heures sup ?',
      message: `Confirmer l’annulation de la demande ${d.numero ?? d.reference} ?`,
      confirmLabel: 'Annuler la demande',
      danger: true,
      envoyer: async () => {
        await annulerDemandeHeuresSupRo(d.id);
      },
    });
    if (ok) {
      setMessage(`Demande ${d.numero ?? d.reference} annulée.`);
      void chargerHeuresSup();
    }
  }

  const beneficiaireRows: CollaborateurRow[] = useMemo(
    () =>
      beneficiaires.map((b) => ({
        identifiant: b.collaborateur_id,
        matricule: b.matricule ?? '',
        prenom: '',
        nom: b.nom,
        statut: 'ACTIF',
      })),
    [beneficiaires],
  );

  return (
    <div className="page">
      <PageHeader
        title="Pointages & Heures sup"
        lead="Suivez les pointages de votre équipe, validez les demandes manuelles et gérez vos demandes d’heures supplémentaires."
      />

      <div className="tabs" role="tablist" aria-label="Rubriques pointage équipe" style={{ marginBottom: 16 }}>
        <button
          type="button"
          role="tab"
          aria-selected={onglet === 'pointages'}
          className={`tab${onglet === 'pointages' ? ' tab--active' : ''}`}
          onClick={() => changerOnglet('pointages')}
        >
          Pointages bruts &amp; refus
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={onglet === 'manuels'}
          className={`tab${onglet === 'manuels' ? ' tab--active' : ''}`}
          onClick={() => changerOnglet('manuels')}
        >
          Pointages manuels à valider
          {manuels.length > 0 ? (
            <span className="badge badge--info" style={{ marginLeft: 6 }}>{manuels.length}</span>
          ) : null}
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={onglet === 'heures-sup'}
          className={`tab${onglet === 'heures-sup' ? ' tab--active' : ''}`}
          onClick={() => changerOnglet('heures-sup')}
        >
          Mes demandes d’heures sup
        </button>
      </div>

      {message ? (
        <div className="alert alert--success" role="status" style={{ marginBottom: 12 }}>
          {message}
        </div>
      ) : null}

      {/* Onglet 1 : Pointages bruts & refus */}
      {onglet === 'pointages' ? (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <BarreFiltres
            id="equipe-pointages-filtres"
            nbResultats={pointagesPage?.elements.length ?? 0}
            nbTotal={pointagesPage?.total_elements}
            nbActifs={[ptQ, ptCollabId, ptSiteId].filter(Boolean).length}
            onReinitialiser={() => {
              setPtDu(defaut7j.du);
              setPtAu(defaut7j.au);
              setPtQ('');
              setPtCollabId('');
              setPtSiteId('');
              setPtPage(0);
            }}
          >
            <ChampDate id="pt-du" libelle="Du" valeur={ptDu} onChange={(v) => { setPtDu(v); setPtPage(0); }} />
            <ChampDate id="pt-au" libelle="Au (max 31 j)" valeur={ptAu} onChange={(v) => { setPtAu(v); setPtPage(0); }} />
            <div>
              <label className="field-label" htmlFor="pt-q">Recherche</label>
              <input
                id="pt-q"
                type="search"
                className="field-input"
                maxLength={100}
                placeholder="Nom, matricule, site…"
                value={ptQ}
                onChange={(e) => { setPtQ(e.target.value); setPtPage(0); }}
              />
            </div>
            <FiltreCollaborateur
              id="pt-collab"
              libelle="Collaborateur"
              collaborateurs={equipeCollabs}
              chargement={false}
              valeur={ptCollabId}
              onChange={(v) => { setPtCollabId(v); setPtPage(0); }}
            />
            <ChampSelect
              id="pt-site"
              libelle="Site"
              valeur={ptSiteId}
              toutesLibelle="Tous les sites"
              options={sites.map((s) => ({ valeur: s.id, libelle: s.libelle }))}
              onChange={(v) => { setPtSiteId(v); setPtPage(0); }}
            />
          </BarreFiltres>

          {loadingPt ? <LoadingState /> : null}
          {erreurPt ? (
            <ErrorAlert>
              {erreurPt}{' '}
              <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerPointages()}>
                Réessayer
              </button>
            </ErrorAlert>
          ) : null}

          {!loadingPt && !erreurPt && pointagesPage ? (
            pointagesPage.elements.length === 0 ? (
              <EmptyState title="Aucun pointage sur la période" />
            ) : (
              <div className="card">
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th scope="col">Date &amp; Heure</th>
                        <th scope="col">Collaborateur</th>
                        <th scope="col">Site</th>
                        <th scope="col">Type</th>
                        <th scope="col">Statut</th>
                        <th scope="col">Mode</th>
                      </tr>
                    </thead>
                    <tbody>
                      {pointagesPage.elements.map((pt) => {
                        const estValide = pt.statut === 'VALIDE' || pt.statut === 'VALIDE_MANUEL';
                        return (
                          <tr key={pt.id}>
                            <td>{formatDateHeure(pt.server_ts)}</td>
                            <td>
                              <Link to={`/app/equipe/${encodeURIComponent(pt.collaborateur_id)}`}>
                                <strong>{pt.collaborateur_nom}</strong>
                              </Link>
                              {pt.collaborateur_matricule ? (
                                <div className="small muted">{pt.collaborateur_matricule}</div>
                              ) : null}
                            </td>
                            <td>{pt.site_libelle ?? TIRET}</td>
                            <td>{pt.type_libelle ?? pt.type}</td>
                            <td>
                              <span className={`badge ${estValide ? 'badge--success' : 'badge--danger'}`}>
                                {pt.statut_libelle ?? pt.statut}
                              </span>
                              {pt.motif_rejet ? (
                                <div className="small muted" style={{ marginTop: 2 }}>{pt.motif_rejet}</div>
                              ) : null}
                            </td>
                            <td>
                              {pt.manuel ? <span className="badge badge--default">Manuel</span> : 'QR / Borne'}
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>

                {pointagesPage.total_pages > 1 ? (
                  <div className="pager">
                    <button
                      type="button"
                      className="btn btn--secondary btn--sm"
                      disabled={ptPage <= 0}
                      onClick={() => setPtPage((p) => Math.max(0, p - 1))}
                    >
                      Précédent
                    </button>
                    <span className="small muted">Page {ptPage + 1} sur {pointagesPage.total_pages}</span>
                    <button
                      type="button"
                      className="btn btn--secondary btn--sm"
                      disabled={ptPage + 1 >= pointagesPage.total_pages}
                      onClick={() => setPtPage((p) => p + 1)}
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

      {/* Onglet 2 : Pointages manuels à valider */}
      {onglet === 'manuels' ? (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <div className="alert alert--info" role="note" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 }}>
            <span>Les pointages manuels acheminés par un circuit workflow paramétré sont à traiter dans vos tâches.</span>
            <Link className="btn btn--secondary btn--sm" to="/app/taches">Voir mes tâches workflow</Link>
          </div>

          {loadingManuels ? <LoadingState /> : null}
          {erreurManuels ? (
            <ErrorAlert>
              {erreurManuels}{' '}
              <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerManuels()}>
                Réessayer
              </button>
            </ErrorAlert>
          ) : null}

          {!loadingManuels && !erreurManuels && manuels.length === 0 ? (
            <EmptyState title="Aucun pointage manuel à valider">
              Toutes les demandes de régularisation de votre équipe ont été traitées.
            </EmptyState>
          ) : null}

          {!loadingManuels && !erreurManuels && manuels.length > 0 ? (
            <div className="card">
              <div className="table-wrap">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th scope="col">Numéro</th>
                      <th scope="col">Collaborateur</th>
                      <th scope="col">Type &amp; Heure</th>
                      <th scope="col">Motif refus initial</th>
                      <th scope="col">Échéance</th>
                      <th scope="col">Vigilance</th>
                      <th scope="col">Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {manuels.map((m) => (
                      <tr key={m.id}>
                        <td>{m.numero ?? TIRET}</td>
                        <td>
                          <Link to={`/app/equipe/${encodeURIComponent(m.collaborateur_id)}`}>
                            <strong>{m.collaborateur_nom}</strong>
                          </Link>
                        </td>
                        <td>
                          {m.type} · {formatDateHeure(m.heure_declaree)}
                        </td>
                        <td>{m.motif_rejet_initial ?? m.refus_statut_libelle ?? TIRET}</td>
                        <td>{libelleEcheance(m.statut, m.echeance) ?? TIRET}</td>
                        <td>
                          <PastilleVigilance avecSignal={Boolean(m.avec_signal)} signaux={m.signaux ?? []} />
                        </td>
                        <td>
                          <button
                            type="button"
                            className="btn btn--primary btn--sm"
                            onClick={() => setManuelDetailId(m.id)}
                          >
                            Examiner / Décider
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          ) : null}
        </div>
      ) : null}

      {/* Onglet 3 : Mes demandes d'heures sup */}
      {onglet === 'heures-sup' ? (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 10 }}>
            <ChampSelect
              id="hs-statut-filtre"
              libelle="Filtrer par statut"
              valeur={hsStatut}
              toutesLibelle="Tous les statuts"
              options={OPTIONS_STATUT_HS}
              onChange={setHsStatut}
            />
            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              <button
                type="button"
                className="btn btn--danger"
                onClick={() => setUrgenceHsOuvert(true)}
              >
                Ouvrir une urgence HS
              </button>
              <button
                type="button"
                className="btn btn--primary"
                onClick={() => { setErreurHsForm(null); setHsModalOuvert(true); }}
              >
                Nouvelle demande d’heures sup
              </button>
            </div>
          </div>

          {loadingHs ? <LoadingState /> : null}
          {erreurHs ? (
            <ErrorAlert>
              {erreurHs}{' '}
              <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerHeuresSup()}>
                Réessayer
              </button>
            </ErrorAlert>
          ) : null}

          {!loadingHs && !erreurHs ? (
            demandesHs.length === 0 ? (
              <EmptyState title="Aucune demande d’heures supplémentaires" />
            ) : (
              <div className="card">
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th scope="col">Référence</th>
                        <th scope="col">Site</th>
                        <th scope="col">Période</th>
                        <th scope="col">Ouvertures</th>
                        <th scope="col">Bénéficiaires</th>
                        <th scope="col">Statut</th>
                        <th scope="col">Motif</th>
                        <th scope="col">Actions</th>
                      </tr>
                    </thead>
                    <tbody>
                      {demandesHs.map((d) => {
                        const annulable =
                          (d.statut === 'EN_ATTENTE' || d.statut === 'VALIDEE') &&
                          (!d.debut_plage_ts || Date.parse(d.debut_plage_ts) > Date.now());
                        return (
                          <tr key={d.id}>
                            <td>
                              {d.numero ?? d.reference}
                              {d.est_urgence ? (
                                <div>
                                  <span className="badge badge--danger" style={{ marginTop: 4 }}>Urgence</span>
                                </div>
                              ) : null}
                            </td>
                            <td>{d.site_libelle ?? TIRET}</td>
                            <td className="small">
                              {d.est_urgence && d.plage_debut_ts && d.plage_fin_ts
                                ? `${formatDateHeure(d.plage_debut_ts)} → ${formatDateHeure(d.plage_fin_ts)}`
                                : formatPeriode(d.date_debut, d.date_fin)}
                            </td>
                            <td className="small">
                              -{d.ouverture_avant_minutes} min / +{d.ouverture_apres_minutes} min
                            </td>
                            <td className="small">
                              {d.beneficiaires.map((b) => b.nom ?? b.matricule).filter(Boolean).join(', ') || TIRET}
                            </td>
                            <td>
                              <span className="badge badge--default">{d.statut}</span>
                            </td>
                            <td className="small">
                              {d.motif}
                              {d.motif_refus ? <div className="field-error">Refus : {d.motif_refus}</div> : null}
                            </td>
                            <td>
                              {annulable ? (
                                <button
                                  type="button"
                                  className="btn btn--ghost btn--sm"
                                  onClick={() => void annulerHs(d)}
                                >
                                  Annuler
                                </button>
                              ) : (
                                TIRET
                              )}
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              </div>
            )
          ) : null}

          <div className="panel" style={{ padding: 14 }}>
            <button
              type="button"
              className="btn btn--ghost btn--sm"
              aria-expanded={compteesOuvert}
              onClick={() => setCompteesOuvert((v) => !v)}
            >
              {compteesOuvert ? '▾ Masquer' : '▸ Afficher'} les heures sup comptées ({heuresComptees.length})
            </button>
            {compteesOuvert ? (
              heuresComptees.length === 0 ? (
                <p className="small muted" style={{ marginTop: 8 }}>Aucune heure supplémentaire comptée sur vos demandes.</p>
              ) : (
                <div className="table-wrap" style={{ marginTop: 10 }}>
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th scope="col">Bénéficiaire</th>
                        <th scope="col">Site</th>
                        <th scope="col">Journée</th>
                        <th scope="col">Pointage</th>
                        <th scope="col">Durée comptée</th>
                        <th scope="col">Référence</th>
                        <th scope="col">État</th>
                      </tr>
                    </thead>
                    <tbody>
                      {heuresComptees.map((hc, idx) => (
                        <tr key={`${hc.collaborateur_id}-${hc.journee}-${idx}`}>
                          <td>{hc.nom ?? hc.matricule ?? TIRET}</td>
                          <td>{hc.site_libelle ?? TIRET}</td>
                          <td>{formatDate(hc.journee)}</td>
                          <td className="small">
                            {formatHeure(hc.entree)} → {formatHeure(hc.sortie)}
                          </td>
                          <td>{hc.heures_comptees || formatHeuresMinutes(hc.minutes_comptees)}</td>
                          <td>{hc.reference_demande ?? TIRET}</td>
                          <td>{LIBELLES_ETAT_COMPTEES[hc.etat] ?? hc.etat}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )
            ) : null}
          </div>
        </div>
      ) : null}

      {/* Modale décision pointage manuel */}
      {manuelDetailId ? (
        <DialogPanel
          label={manuelDetail?.numero ? `Pointage manuel ${manuelDetail.numero}` : 'Examen du pointage manuel'}
          onClose={fermerManuelModal}
          style={{ width: 'min(680px, 94vw)', maxHeight: '88vh', overflow: 'auto' }}
        >
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, marginBottom: 12 }}>
            <h2 id="manuel-detail-ro-titre" style={{ margin: 0 }}>
              {manuelDetail?.numero ? `Pointage manuel ${manuelDetail.numero}` : 'Examen du pointage manuel'}
            </h2>
            <button type="button" className="btn btn--ghost btn--sm" onClick={fermerManuelModal}>Fermer</button>
          </div>

          {loadingManuelDetail ? <LoadingState /> : null}
          {erreurManuelDetail ? <ErrorAlert>{erreurManuelDetail}</ErrorAlert> : null}

          {!loadingManuelDetail && !erreurManuelDetail && manuelDetail ? (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
              {manuelDetail.signaux && manuelDetail.signaux.length > 0 ? (
                <BandeauSignaux signaux={manuelDetail.signaux} />
              ) : null}

              <div className="panel" style={{ padding: 14 }}>
                <dl style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: '8px 14px', margin: 0 }}>
                  <div>
                    <dt className="small muted">Collaborateur</dt>
                    <dd style={{ margin: 0 }}><strong>{manuelDetail.collaborateur_nom}</strong></dd>
                  </div>
                  <div>
                    <dt className="small muted">Site / Unité</dt>
                    <dd style={{ margin: 0 }}>{manuelDetail.site_libelle ?? TIRET}</dd>
                  </div>
                  <div>
                    <dt className="small muted">Type &amp; Heure déclarée</dt>
                    <dd style={{ margin: 0 }}>{manuelDetail.type} · {formatDateHeure(manuelDetail.heure_declaree)}</dd>
                  </div>
                  <div>
                    <dt className="small muted">Mode QR</dt>
                    <dd style={{ margin: 0 }}>{manuelDetail.mode_qr_libelle ?? manuelDetail.mode_qr ?? TIRET}</dd>
                  </div>
                  <div>
                    <dt className="small muted">Distance / Rayon / Précision</dt>
                    <dd style={{ margin: 0 }}>
                      {manuelDetail.distance_metres != null ? `${formatNombre(manuelDetail.distance_metres, 1)} m` : TIRET}
                      {manuelDetail.rayon_metres != null ? ` / ${manuelDetail.rayon_metres} m` : ''}
                      {manuelDetail.precision_metres != null ? ` (±${formatNombre(manuelDetail.precision_metres, 1)} m)` : ''}
                    </dd>
                  </div>
                  <div>
                    <dt className="small muted">Compteurs vigilance</dt>
                    <dd style={{ margin: 0 }}>
                      {manuelDetail.manuels_du_mois ?? 0}
                      {manuelDetail.seuil_mois != null ? ` / ${manuelDetail.seuil_mois}` : ''} ce mois ·{' '}
                      {manuelDetail.refus_du_jour ?? 0} refus ce jour
                    </dd>
                  </div>
                </dl>
                <div style={{ marginTop: 10 }}>
                  <div className="small muted">Justification</div>
                  <p style={{ margin: '4px 0 0' }}>{manuelDetail.justification}</p>
                </div>
                {manuelDetail.pointage_rejete?.motif_rejet ? (
                  <div style={{ marginTop: 8 }} className="small muted">
                    Refus d’origine : {manuelDetail.pointage_rejete.motif_rejet}
                  </div>
                ) : null}
              </div>

              {erreurDecisionManuel ? <ErrorAlert>{erreurDecisionManuel}</ErrorAlert> : null}

              {!modeRefusManuel ? (
                <div>
                  <label className="field-label" htmlFor="commentaire-manuel-ro">
                    Commentaire de validation{' '}
                    {manuelDetail.avec_signal ? '(obligatoire : 10 à 500 caractères — signal détecté)' : '(facultatif)'}
                  </label>
                  <textarea
                    id="commentaire-manuel-ro"
                    className="field-input field-input--area"
                    rows={2}
                    maxLength={500}
                    disabled={envoiManuel}
                    value={commentaireManuel}
                    onChange={(e) => setCommentaireManuel(e.target.value)}
                  />
                  <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8, marginTop: 10 }}>
                    <button
                      type="button"
                      className="btn btn--danger"
                      disabled={envoiManuel}
                      onClick={() => { setErreurDecisionManuel(null); setModeRefusManuel(true); }}
                    >
                      Refuser
                    </button>
                    <button
                      type="button"
                      className="btn btn--primary"
                      disabled={envoiManuel}
                      onClick={() => void validerManuel()}
                    >
                      {envoiManuel ? 'Validation…' : 'Valider le pointage'}
                    </button>
                  </div>
                </div>
              ) : (
                <div>
                  <label className="field-label" htmlFor="motif-refus-manuel-ro">
                    Motif de refus (obligatoire, 1 à 500 caractères)
                  </label>
                  <textarea
                    id="motif-refus-manuel-ro"
                    className="field-input field-input--area"
                    rows={2}
                    maxLength={500}
                    disabled={envoiManuel}
                    value={motifRefusManuel}
                    onChange={(e) => setMotifRefusManuel(e.target.value)}
                  />
                  <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8, marginTop: 10 }}>
                    <button
                      type="button"
                      className="btn btn--ghost"
                      disabled={envoiManuel}
                      onClick={() => { setModeRefusManuel(false); setErreurDecisionManuel(null); }}
                    >
                      Retour
                    </button>
                    <button
                      type="button"
                      className="btn btn--danger"
                      disabled={envoiManuel}
                      onClick={() => void refuserManuel()}
                    >
                      {envoiManuel ? 'Refus…' : 'Confirmer le refus'}
                    </button>
                  </div>
                </div>
              )}
            </div>
          ) : null}
        </DialogPanel>
      ) : null}

      {/* Modale création demande heures sup */}
      {hsModalOuvert ? (
        <DialogPanel
          label="Nouvelle demande d’heures supplémentaires"
          onClose={() => { if (!envoiHs) setHsModalOuvert(false); }}
          style={{ width: 'min(680px, 94vw)', maxHeight: '88vh', overflow: 'auto' }}
        >
          <form onSubmit={(e) => void soumettreHeuresSup(e)}>
            <h2 id="hs-creation-ro-titre" style={{ marginTop: 0 }}>Nouvelle demande d’heures supplémentaires</h2>
            {erreurHsForm ? <ErrorAlert>{erreurHsForm}</ErrorAlert> : null}

            <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <SelecteurCollaborateursMulti
                id="hs-beneficiaires"
                libelle="Bénéficiaires (1 à 50) *"
                collaborateurs={beneficiaireRows}
                valeurs={hsSelection}
                onChange={setHsSelection}
                maxSelection={50}
              />

              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: 10 }}>
                <div>
                  <label className="field-label" htmlFor="hs-site">Site *</label>
                  <select
                    id="hs-site"
                    className="field-input"
                    value={hsSiteId}
                    onChange={(e) => setHsSiteId(e.target.value)}
                  >
                    <option value="">Sélectionner…</option>
                    {sites.map((s) => (
                      <option key={s.id} value={s.id}>{s.libelle}</option>
                    ))}
                  </select>
                </div>
                <ChampDate id="hs-debut" libelle="Date début *" valeur={hsDateDebut} onChange={setHsDateDebut} />
                <ChampDate id="hs-fin" libelle="Date fin" valeur={hsDateFin} onChange={setHsDateFin} />
              </div>

              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10 }}>
                <div>
                  <label className="field-label" htmlFor="hs-avant">Ouverture avant (min)</label>
                  <input
                    id="hs-avant"
                    type="number"
                    min={0}
                    max={480}
                    className="field-input"
                    value={hsAvant}
                    onChange={(e) => setHsAvant(Number(e.target.value) || 0)}
                  />
                </div>
                <div>
                  <label className="field-label" htmlFor="hs-apres">Ouverture après (min)</label>
                  <input
                    id="hs-apres"
                    type="number"
                    min={0}
                    max={480}
                    className="field-input"
                    value={hsApres}
                    onChange={(e) => setHsApres(Number(e.target.value) || 0)}
                  />
                </div>
              </div>

              <div>
                <label className="field-label" htmlFor="hs-motif">Motif *</label>
                <textarea
                  id="hs-motif"
                  className="field-input field-input--area"
                  rows={2}
                  maxLength={500}
                  value={hsMotif}
                  onChange={(e) => setHsMotif(e.target.value)}
                  placeholder="Raison opérationnelle des heures supplémentaires…"
                />
              </div>

              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
                <button
                  type="button"
                  className="btn btn--ghost"
                  disabled={envoiHs}
                  onClick={() => setHsModalOuvert(false)}
                >
                  Annuler
                </button>
                <button type="submit" className="btn btn--primary" disabled={envoiHs}>
                  {envoiHs ? 'Envoi…' : 'Créer la demande'}
                </button>
              </div>
            </div>
          </form>
        </DialogPanel>
      ) : null}
      {urgenceHsOuvert ? (
        <UrgenceHeuresSupModal
          sites={sites}
          collaborateurs={beneficiaireRows}
          onClose={() => setUrgenceHsOuvert(false)}
          onSubmit={async (payload) => {
            try {
              const cree = await creerUrgenceHeuresSupRo(payload);
              if (!monteRef.current) return;
              setUrgenceHsOuvert(false);
              setMessage(`Urgence HS ${cree.numero ?? cree.reference} ouverte.`);
              void chargerHeuresSup();
            } catch (err) {
              throw new Error(messageEquipeErreur(err, 'Impossible d’ouvrir l’urgence HS.'));
            }
          }}
        />
      ) : null}
    </div>
  );
}
