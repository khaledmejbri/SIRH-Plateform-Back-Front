import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  getDemandesEnAttenteRo,
  getDemandesManuellesAValider,
  getEvaluationsManager,
  getMonEquipe,
  messageEquipeErreur,
  type PersonneResumeDto,
} from '../../api/equipePortailApi';
import {
  getEquipeCollaborateurs,
  messageRegimeErreur,
  type MembreEquipeRegime,
} from '../../api/regimesApi';
import { getCompteurMesTaches, type CompteurTaches } from '../../api/workflowApi';
import AffectationRegimeModal from '../../components/AffectationRegimeModal';
import { EmptyState, ErrorAlert, LoadingState, PageHeader } from '../../components/ui';
import { formatNombre, TIRET } from '../../utils/format';

export type MembreEquipeFusionne = {
  collaborateur_id: string;
  matricule: string | null;
  nom_complet: string;
  poste_ou_role: string | null;
  unite_id: string | null;
  unite_libelle: string | null;
  regime_actuel: MembreEquipeRegime['regime_actuel'] | null;
};

type CompteursRapides = {
  demandesM01: number | null;
  taches: CompteurTaches | null;
  pointagesManuels: number | null;
  evaluations: number | null;
};

function sansAccents(s: string): string {
  return s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();
}

function libelleRegime(r: MembreEquipeRegime['regime_actuel'] | null): string {
  if (!r) return TIRET;
  if (r.mode_calcul === 'FORFAIT_JOURS') {
    return `${r.libelle} (Forfait ${r.forfait_jours_mensuel ?? 26} j)`;
  }
  return `${r.libelle} (${formatNombre(r.heures_hebdomadaires, 2)} h)`;
}

function fusionnerMembres(
  regimes: MembreEquipeRegime[],
  equipeRef: PersonneResumeDto[],
): MembreEquipeFusionne[] {
  const refParId = new Map(equipeRef.map((p) => [p.collaborateur_id, p]));
  const vus = new Set<string>();
  const resultat: MembreEquipeFusionne[] = [];

  for (const m of regimes) {
    vus.add(m.collaborateur_id);
    const p = refParId.get(m.collaborateur_id);
    const nom =
      p?.nom_complet ||
      m.nom_complet ||
      [m.prenom, m.nom].filter(Boolean).join(' ').trim() ||
      'Collaborateur';
    resultat.push({
      collaborateur_id: m.collaborateur_id,
      matricule: m.matricule ?? p?.matricule ?? null,
      nom_complet: nom,
      poste_ou_role: p?.poste_libelle ?? p?.intitule_role ?? m.qualification ?? null,
      unite_id: p?.unite_id ?? null,
      unite_libelle: p?.unite_libelle ?? m.affectation ?? null,
      regime_actuel: m.regime_actuel ?? null,
    });
  }

  for (const p of equipeRef) {
    if (vus.has(p.collaborateur_id)) continue;
    resultat.push({
      collaborateur_id: p.collaborateur_id,
      matricule: p.matricule ?? null,
      nom_complet: p.nom_complet,
      poste_ou_role: p.poste_libelle ?? p.intitule_role ?? null,
      unite_id: p.unite_id ?? null,
      unite_libelle: p.unite_libelle ?? null,
      regime_actuel: null,
    });
  }

  return resultat.sort((a, b) => a.nom_complet.localeCompare(b.nom_complet, 'fr'));
}

type Props = {
  initialMembres?: MembreEquipeFusionne[];
  initialCompteurs?: CompteursRapides;
};

export default function MonEquipePage({ initialMembres, initialCompteurs }: Props = {}) {
  const [membres, setMembres] = useState<MembreEquipeFusionne[]>(initialMembres ?? []);
  const [loading, setLoading] = useState(!initialMembres);
  const [erreur, setErreur] = useState<string | null>(null);
  const [compteurs, setCompteurs] = useState<CompteursRapides>(
    initialCompteurs ?? {
      demandesM01: null,
      taches: null,
      pointagesManuels: null,
      evaluations: null,
    },
  );

  const [recherche, setRecherche] = useState('');
  const [uniteFiltre, setUniteFiltre] = useState('');
  const [collabModal, setCollabModal] = useState<{ id: string; nom: string } | null>(null);

  const monteRef = useRef(true);
  const reqIdRef = useRef(0);

  useEffect(() => {
    monteRef.current = true;
    return () => {
      monteRef.current = false;
    };
  }, []);

  const chargerListe = useCallback(async () => {
    const reqId = ++reqIdRef.current;
    setLoading(true);
    setErreur(null);

    const [resRegimes, resEquipe] = await Promise.allSettled([
      getEquipeCollaborateurs(),
      getMonEquipe(),
    ]);
    if (!monteRef.current || reqId !== reqIdRef.current) return;

    if (resRegimes.status === 'rejected' && resEquipe.status === 'rejected') {
      setErreur(
        messageRegimeErreur(
          resRegimes.reason,
          messageEquipeErreur(resEquipe.reason, 'Impossible de charger votre équipe.'),
        ),
      );
      setLoading(false);
      return;
    }

    const regimes = resRegimes.status === 'fulfilled' ? resRegimes.value : [];
    const equipeRef = resEquipe.status === 'fulfilled' ? resEquipe.value : [];
    setMembres(fusionnerMembres(regimes, equipeRef));
    setLoading(false);
  }, []);

  const chargerCompteurs = useCallback(async () => {
    const [rDem, rTaches, rManuels, rEvals] = await Promise.allSettled([
      getDemandesEnAttenteRo(),
      getCompteurMesTaches(),
      getDemandesManuellesAValider(),
      getEvaluationsManager(),
    ]);
    if (!monteRef.current) return;
    setCompteurs({
      demandesM01: rDem.status === 'fulfilled' ? rDem.value.length : null,
      taches: rTaches.status === 'fulfilled' ? rTaches.value : null,
      pointagesManuels: rManuels.status === 'fulfilled' ? rManuels.value.length : null,
      evaluations:
        rEvals.status === 'fulfilled'
          ? rEvals.value.filter((e) => !e.validationSuperieurLe).length
          : null,
    });
  }, []);

  useEffect(() => {
    if (!initialMembres) {
      void chargerListe();
    }
    if (!initialCompteurs) {
      void chargerCompteurs();
    }
  }, [chargerCompteurs, chargerListe, initialCompteurs, initialMembres]);

  const unites = useMemo(() => {
    const set = new Set<string>();
    for (const m of membres) {
      if (m.unite_libelle) set.add(m.unite_libelle);
    }
    return [...set].sort((a, b) => a.localeCompare(b, 'fr'));
  }, [membres]);

  const filtres = useMemo(() => {
    const q = sansAccents(recherche.trim());
    return membres.filter((m) => {
      if (uniteFiltre && m.unite_libelle !== uniteFiltre) return false;
      if (!q) return true;
      const cible = sansAccents(
        [
          m.matricule,
          m.nom_complet,
          m.poste_ou_role,
          m.unite_libelle,
          m.regime_actuel?.libelle,
        ]
          .filter(Boolean)
          .join(' '),
      );
      return cible.includes(q);
    });
  }, [membres, recherche, uniteFiltre]);

  return (
    <div className="page">
      <PageHeader
        title="Mon équipe"
        lead="Consultez les collaborateurs de votre périmètre, leurs régimes de travail et vos actions en attente."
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
          <div className="small muted">Effectif équipe</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, marginTop: 4 }}>
            {loading ? TIRET : membres.length}
          </div>
        </div>

        <Link to="/app/equipe/demandes" className="card" style={{ padding: 14, textDecoration: 'none', color: 'inherit' }}>
          <div className="small muted">Demandes M01 à valider</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, marginTop: 4 }}>
            {compteurs.demandesM01 !== null ? compteurs.demandesM01 : TIRET}
          </div>
        </Link>

        <Link to="/app/taches" className="card" style={{ padding: 14, textDecoration: 'none', color: 'inherit' }}>
          <div className="small muted">Tâches workflow</div>
          <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginTop: 4 }}>
            <span style={{ fontSize: '1.5rem', fontWeight: 700 }}>
              {compteurs.taches ? compteurs.taches.a_traiter : TIRET}
            </span>
            {compteurs.taches && compteurs.taches.en_retard > 0 ? (
              <span className="badge badge--danger">{compteurs.taches.en_retard} en retard</span>
            ) : null}
          </div>
        </Link>

        <Link
          to="/app/equipe/pointages?onglet=manuels"
          className="card"
          style={{ padding: 14, textDecoration: 'none', color: 'inherit' }}
        >
          <div className="small muted">Pointages manuels à valider</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, marginTop: 4 }}>
            {compteurs.pointagesManuels !== null ? compteurs.pointagesManuels : TIRET}
          </div>
        </Link>

        <Link to="/app/equipe/evaluations" className="card" style={{ padding: 14, textDecoration: 'none', color: 'inherit' }}>
          <div className="small muted">Évaluations à traiter</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, marginTop: 4 }}>
            {compteurs.evaluations !== null ? compteurs.evaluations : TIRET}
          </div>
        </Link>
      </div>

      {loading ? <LoadingState /> : null}

      {erreur ? (
        <ErrorAlert>
          {erreur}{' '}
          <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerListe()}>
            Réessayer
          </button>
        </ErrorAlert>
      ) : null}

      {!loading && !erreur && membres.length === 0 ? (
        <EmptyState title="Aucun collaborateur dans votre périmètre d'équipe">
          Aucun membre actif ne vous est actuellement rattaché pour la validation.
        </EmptyState>
      ) : null}

      {!loading && !erreur && membres.length > 0 ? (
        <div className="panel" style={{ padding: 16 }}>
          <div style={{ display: 'flex', flexWrap: 'wrap', gap: 12, marginBottom: 14, alignItems: 'flex-end' }}>
            <div style={{ flex: '1 1 260px' }}>
              <label className="field-label" htmlFor="equipe-recherche">
                Rechercher un collaborateur
              </label>
              <input
                id="equipe-recherche"
                type="search"
                className="field-input"
                placeholder="Matricule, nom, prénom, poste, unité, régime…"
                value={recherche}
                onChange={(e) => setRecherche(e.target.value)}
              />
            </div>

            {unites.length > 1 ? (
              <div style={{ minWidth: 220 }}>
                <label className="field-label" htmlFor="equipe-unite">
                  Unité
                </label>
                <select
                  id="equipe-unite"
                  className="field-input"
                  value={uniteFiltre}
                  onChange={(e) => setUniteFiltre(e.target.value)}
                >
                  <option value="">Toutes les unités</option>
                  {unites.map((u) => (
                    <option key={u} value={u}>{u}</option>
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
                  onClick={() => { setRecherche(''); setUniteFiltre(''); }}
                >
                  Réinitialiser
                </button>
              }
            >
              Aucun membre de votre équipe ne correspond à ces critères.
            </EmptyState>
          ) : (
            <div className="table-wrap">
              <table className="data-table">
                <thead>
                  <tr>
                    <th scope="col">Matricule</th>
                    <th scope="col">Nom &amp; Prénom</th>
                    <th scope="col">Poste / Rôle</th>
                    <th scope="col">Unité / Affectation</th>
                    <th scope="col">Régime actuel</th>
                    <th scope="col">Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {filtres.map((m) => (
                    <tr key={m.collaborateur_id}>
                      <td>{m.matricule ?? TIRET}</td>
                      <td>
                        <Link to={`/app/equipe/${encodeURIComponent(m.collaborateur_id)}`}>
                          <strong>{m.nom_complet}</strong>
                        </Link>
                      </td>
                      <td>{m.poste_ou_role ?? TIRET}</td>
                      <td>{m.unite_libelle ?? TIRET}</td>
                      <td>
                        {m.regime_actuel ? (
                          <span className="badge badge--default">{libelleRegime(m.regime_actuel)}</span>
                        ) : (
                          TIRET
                        )}
                      </td>
                      <td>
                        <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                          <Link
                            className="btn btn--secondary btn--sm"
                            to={`/app/equipe/${encodeURIComponent(m.collaborateur_id)}`}
                          >
                            Voir la fiche
                          </Link>
                          <button
                            type="button"
                            className="btn btn--ghost btn--sm"
                            onClick={() => setCollabModal({ id: m.collaborateur_id, nom: m.nom_complet })}
                          >
                            Régime
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      ) : null}

      {collabModal ? (
        <AffectationRegimeModal
          collaborateurId={collabModal.id}
          collaborateurNom={collabModal.nom}
          onClose={() => setCollabModal(null)}
          onModifie={() => void chargerListe()}
        />
      ) : null}
    </div>
  );
}
