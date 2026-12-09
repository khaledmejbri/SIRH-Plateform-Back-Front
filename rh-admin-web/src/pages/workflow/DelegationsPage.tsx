import { useCallback, useEffect, useRef, useState } from 'react';
import { apiFetch, getToken } from '../../api/auth';
import {
  getOrganigramme,
  getTousCollaborateurs,
  parseJson,
  type CollaborateurRow,
  type OrganigrammeNoeud,
} from '../../api/rhClient';
import {
  annulerMaDelegation,
  getCatalogueWorkflow,
  getDelegationsAdmin,
  getMesDelegations,
  getTypesOuvertsWorkflow,
  messageErreurWorkflow,
  type CatalogueWorkflow,
  type DelegationAdmin,
  type PageWorkflow,
} from '../../api/workflowApi';
import { canWriteBackoffice, isRoWeb } from '../../auth/jwtRoles';
import BarreFiltres, { AucunResultat, ChampSelect } from '../../components/BarreFiltres';
import { useConfirm } from '../../components/ConfirmDialog';
import FiltreCollaborateur from '../../components/FiltreCollaborateur';
import { EmptyState, ErrorAlert, LoadingState, PageHeader } from '../../components/ui';
import { useFiltresUrl } from '../../utils/filtres';
import DelegationFormCard from './DelegationFormCard';
import DelegationsTableau, { confirmerAnnulationDelegation } from './DelegationsTableau';

const TAILLE_PAGE = 20;

const FILTRES_DEFAUT = {
  actives: '',
  delegant_id: '',
  delegue_id: '',
  role: 'DELEGANT',
  page: '0',
};

const OPTIONS_ACTIVES = [
  { valeur: 'true', libelle: 'Actives et planifiées' },
  { valeur: 'false', libelle: 'Expirées et annulées' },
];

type CatalogueMinimal = Pick<CatalogueWorkflow, 'types'>;

function aplatirOrganigramme(racines: OrganigrammeNoeud[], moiId?: string): CollaborateurRow[] {
  const map = new Map<string, CollaborateurRow>();
  const visiter = (n: OrganigrammeNoeud) => {
    if (n.manager && n.manager.identifiant !== moiId && !map.has(n.manager.identifiant)) {
      map.set(n.manager.identifiant, {
        identifiant: n.manager.identifiant,
        matricule: n.manager.matricule,
        prenom: n.manager.prenom,
        nom: n.manager.nom,
        statut: 'ACTIF',
      });
    }
    for (const m of n.membres ?? []) {
      if (m.identifiant !== moiId && !map.has(m.identifiant)) {
        map.set(m.identifiant, {
          identifiant: m.identifiant,
          matricule: m.matricule,
          prenom: m.prenom,
          nom: m.nom,
          statut: 'ACTIF',
        });
      }
    }
    for (const e of n.enfants ?? []) {
      visiter(e);
    }
  };
  for (const r of racines) visiter(r);
  return [...map.values()].sort((a, b) =>
    `${a.nom} ${a.prenom}`.localeCompare(`${b.nom} ${b.prenom}`, 'fr'),
  );
}

async function chargerDeleguesEligiblesRo(): Promise<CollaborateurRow[]> {
  let moiId: string | undefined;
  try {
    const resMoi = await apiFetch('/api/referentiel/v1/collaborateurs/moi');
    if (resMoi.ok) {
      const moi = await parseJson<{ identifiant?: string }>(resMoi);
      moiId = moi.identifiant;
    }
  } catch {
    // non bloquant
  }
  try {
    const org = await getOrganigramme(false);
    const liste = aplatirOrganigramme(org.racines ?? [], moiId);
    if (liste.length > 0) return liste;
  } catch {
    // repli gracieux sur l'équipe
  }
  const resEq = await apiFetch('/api/referentiel/v1/collaborateurs/moi/equipe');
  if (!resEq.ok) return [];
  const equipe = await parseJson<Array<{
    collaborateur_id: string;
    nom_complet: string;
    matricule?: string | null;
    actif?: boolean;
  }>>(resEq);
  return equipe
    .filter((m) => m.collaborateur_id !== moiId && m.actif !== false)
    .map((m) => ({
      identifiant: m.collaborateur_id,
      matricule: m.matricule ?? '',
      prenom: '',
      nom: m.nom_complet,
      statut: 'ACTIF',
    }));
}

type Props = {
  initialDonnees?: PageWorkflow<DelegationAdmin> | null;
  initialCatalogue?: CatalogueMinimal | null;
};

export default function DelegationsPage({
  initialDonnees = null,
  initialCatalogue = null,
}: Props = {}) {
  const token = getToken();
  const modeRo = isRoWeb(token);
  const lectureSeule = modeRo ? false : !canWriteBackoffice(token);
  const confirm = useConfirm();
  const filtres = useFiltresUrl(FILTRES_DEFAUT);
  const f = filtres.valeurs;
  const page = Math.max(0, Number(f.page) || 0);
  const rolePersonnel: 'DELEGANT' | 'DELEGUE' = f.role === 'DELEGUE' ? 'DELEGUE' : 'DELEGANT';

  const monteRef = useRef(true);
  const catReqIdRef = useRef(0);
  const reqIdRef = useRef(0);

  useEffect(() => {
    monteRef.current = true;
    return () => {
      monteRef.current = false;
    };
  }, []);

  const [catalogue, setCatalogue] = useState<CatalogueMinimal | null>(initialCatalogue);
  const [catalogueErreur, setCatalogueErreur] = useState<string | null>(null);
  const [collaborateurs, setCollaborateurs] = useState<CollaborateurRow[]>([]);
  const [collabChargement, setCollabChargement] = useState(true);

  const [donnees, setDonnees] = useState<PageWorkflow<DelegationAdmin> | null>(initialDonnees);
  const [donneesRo, setDonneesRo] = useState<DelegationAdmin[] | null>(
    initialDonnees ? initialDonnees.elements : null,
  );
  const [chargement, setChargement] = useState(initialDonnees === null);
  const [erreur, setErreur] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [formOuvert, setFormOuvert] = useState(false);

  const chargerCatalogue = useCallback(async () => {
    const reqId = ++catReqIdRef.current;
    setCatalogueErreur(null);
    try {
      if (modeRo) {
        const types = await getTypesOuvertsWorkflow();
        if (!monteRef.current || reqId !== catReqIdRef.current) return;
        setCatalogue({
          types: types.map((t) => ({
            objet_type: t.objet_type,
            libelle: t.libelle,
          })) as CatalogueWorkflow['types'],
        });
      } else {
        const c = await getCatalogueWorkflow();
        if (!monteRef.current || reqId !== catReqIdRef.current) return;
        setCatalogue(c);
      }
    } catch {
      if (!monteRef.current || reqId !== catReqIdRef.current) return;
      setCatalogueErreur('Le catalogue des types d’objet est momentanément indisponible.');
    }
  }, [modeRo]);

  useEffect(() => {
    let annule = false;
    void chargerCatalogue();
    setCollabChargement(true);
    const prom = modeRo ? chargerDeleguesEligiblesRo() : getTousCollaborateurs();
    void prom
      .then((list) => { if (!annule) setCollaborateurs(list); })
      .catch(() => { if (!annule) setCollaborateurs([]); })
      .finally(() => { if (!annule) setCollabChargement(false); });
    return () => {
      annule = true;
    };
  }, [chargerCatalogue, modeRo]);

  const charger = useCallback(async () => {
    const reqId = ++reqIdRef.current;
    setChargement(true);
    setErreur(null);
    try {
      const activesParam = f.actives === 'true' ? true : f.actives === 'false' ? false : undefined;
      if (modeRo) {
        const list = await getMesDelegations({
          role: rolePersonnel,
          actives: activesParam,
        });
        if (!monteRef.current || reqId !== reqIdRef.current) return;
        setDonneesRo(list);
      } else {
        const res = await getDelegationsAdmin({
          actives: activesParam,
          delegant_id: f.delegant_id || undefined,
          delegue_id: f.delegue_id || undefined,
          page,
          taille: TAILLE_PAGE,
        });
        if (!monteRef.current || reqId !== reqIdRef.current) return;
        setDonnees(res);
      }
    } catch (e) {
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      setDonnees(null);
      setDonneesRo(null);
      setErreur(messageErreurWorkflow(e));
    } finally {
      if (monteRef.current && reqId === reqIdRef.current) setChargement(false);
    }
  }, [f.actives, f.delegant_id, f.delegue_id, modeRo, page, rolePersonnel]);

  useEffect(() => {
    void charger();
  }, [charger]);

  async function demanderAnnulation(d: DelegationAdmin) {
    if (lectureSeule || (modeRo && rolePersonnel === 'DELEGUE')) return;
    setMessage(null);
    const ok = await confirmerAnnulationDelegation(
      confirm,
      d,
      modeRo ? annulerMaDelegation : undefined,
    );
    if (!monteRef.current) return;
    if (ok) {
      setMessage('Délégation annulée.');
      await charger();
    }
  }

  const elements = modeRo ? (donneesRo ?? []) : (donnees?.elements ?? []);
  const totalPages = modeRo ? 1 : donnees ? Math.max(1, Math.ceil(donnees.total / donnees.taille)) : 1;
  const nbActifs = modeRo
    ? [f.actives].filter(Boolean).length
    : [f.actives, f.delegant_id, f.delegue_id].filter(Boolean).length;

  return (
    <div className="page">
      <PageHeader
        title={modeRo ? 'Mes délégations' : 'Délégations'}
        lead={
          modeRo
            ? 'Déléguez vos validations pendant une absence ou consultez les délégations qui vous sont confiées.'
            : 'Consultation et gestion des délégations de validation (manuelles et automatiques sur congé).'
        }
        actions={
          !lectureSeule ? (
            <button
              type="button"
              className="btn btn--primary"
              onClick={() => {
                setMessage(null);
                setFormOuvert((v) => !v);
              }}
            >
              {formOuvert ? 'Fermer le formulaire' : 'Nouvelle délégation'}
            </button>
          ) : null
        }
      />

      {modeRo ? (
        <div className="tabs" role="tablist" aria-label="Type de délégations" style={{ marginBottom: 14 }}>
          <button
            type="button"
            role="tab"
            aria-selected={rolePersonnel === 'DELEGANT'}
            className={`tab${rolePersonnel === 'DELEGANT' ? ' tab--active' : ''}`}
            onClick={() => filtres.definir({ role: 'DELEGANT', page: '0' })}
          >
            Délégations données
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={rolePersonnel === 'DELEGUE'}
            className={`tab${rolePersonnel === 'DELEGUE' ? ' tab--active' : ''}`}
            onClick={() => filtres.definir({ role: 'DELEGUE', page: '0' })}
          >
            Délégations reçues
          </button>
        </div>
      ) : null}

      {catalogueErreur ? (
        <div className="alert alert--warning" role="status" style={{ marginBottom: 12 }}>
          <span>{catalogueErreur}</span>
          <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerCatalogue()}>
            Réessayer
          </button>
        </div>
      ) : null}

      {message ? (
        <div className="alert alert--success" role="status" style={{ marginBottom: 12 }}>
          {message}
        </div>
      ) : null}

      {formOuvert && !lectureSeule ? (
        <DelegationFormCard
          idPrefixe={modeRo ? 'delegation-perso' : 'delegation-admin'}
          collaborateurs={collaborateurs}
          collabChargement={collabChargement}
          catalogue={catalogue}
          modePersonnel={modeRo}
          onCree={() => {
            setFormOuvert(false);
            setMessage('Délégation enregistrée.');
            if (modeRo) {
              if (rolePersonnel !== 'DELEGANT') filtres.definir({ role: 'DELEGANT', page: '0' });
              else void charger();
            } else if (page !== 0) {
              filtres.definir({ page: '0' });
            } else {
              void charger();
            }
          }}
          onAnnulerForm={() => setFormOuvert(false)}
        />
      ) : null}

      <BarreFiltres
        id={modeRo ? 'wf-mes-delegations' : 'wf-delegations'}
        nbResultats={elements.length}
        nbTotal={modeRo ? elements.length : donnees?.total}
        nbActifs={nbActifs}
        onReinitialiser={filtres.reinitialiser}
      >
        <ChampSelect
          id="del-actives"
          libelle="État"
          valeur={f.actives}
          toutesLibelle="Toutes"
          options={OPTIONS_ACTIVES}
          onChange={(v) => filtres.definir({ actives: v, page: '0' })}
        />
        {!modeRo ? (
          <>
            <FiltreCollaborateur
              id="del-delegant"
              libelle="Délégant"
              collaborateurs={collaborateurs}
              chargement={collabChargement}
              valeur={f.delegant_id}
              onChange={(v) => filtres.definir({ delegant_id: v, page: '0' })}
            />
            <FiltreCollaborateur
              id="del-delegue"
              libelle="Délégué"
              collaborateurs={collaborateurs}
              chargement={collabChargement}
              valeur={f.delegue_id}
              onChange={(v) => filtres.definir({ delegue_id: v, page: '0' })}
            />
          </>
        ) : null}
      </BarreFiltres>

      {erreur ? (
        <ErrorAlert>
          {erreur}{' '}
          <button type="button" className="btn btn--secondary btn--sm" onClick={() => void charger()}>
            Réessayer
          </button>
        </ErrorAlert>
      ) : null}

      {chargement ? <LoadingState /> : null}

      {!chargement && !erreur && elements.length === 0 ? (
        nbActifs > 0 ? (
          <AucunResultat onReinitialiser={filtres.reinitialiser} />
        ) : (
          <EmptyState title="Aucune délégation enregistrée">
            Les délégations créées manuellement ou automatiquement lors d’un congé approuvé apparaîtront ici.
          </EmptyState>
        )
      ) : null}

      {!chargement && !erreur && elements.length > 0 ? (
        <div className="card">
          <DelegationsTableau
            elements={elements}
            catalogue={catalogue}
            lectureSeule={modeRo ? rolePersonnel === 'DELEGUE' : lectureSeule}
            mode={modeRo ? (rolePersonnel === 'DELEGANT' ? 'DONNEES' : 'RECUES') : 'ADMIN'}
            liensBackoffice={!modeRo}
            onAnnuler={(d) => void demanderAnnulation(d)}
          />

          {!modeRo && totalPages > 1 ? (
            <div className="pager">
              <button
                type="button"
                className="btn btn--secondary btn--sm"
                disabled={page <= 0}
                onClick={() => filtres.definir({ page: String(page - 1) })}
              >
                Précédent
              </button>
              <span className="small muted">Page {page + 1} sur {totalPages}</span>
              <button
                type="button"
                className="btn btn--secondary btn--sm"
                disabled={page + 1 >= totalPages}
                onClick={() => filtres.definir({ page: String(page + 1) })}
              >
                Suivant
              </button>
            </div>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}
