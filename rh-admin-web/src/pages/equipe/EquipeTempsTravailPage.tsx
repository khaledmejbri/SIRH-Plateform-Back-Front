import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  estMoisIsoValide,
  messagePresenceErreur,
  PresenceApiError,
  type EtatTempsTravail,
  type LigneTempsTravail,
  type PresenceSite,
  type TempsTravailReponse,
} from '../../api/presenceApi';
import {
  exporterEquipeTempsTravailExcel,
  getEquipeCollaborateurs,
  getEquipeTempsTravail,
  getSitesMobile,
  messageRegimeErreur,
  type MembreEquipeRegime,
} from '../../api/regimesApi';
import type { CollaborateurRow } from '../../api/rhClient';
import AffectationRegimeModal from '../../components/AffectationRegimeModal';
import BarreFiltres, { AucunResultat, ChampDate, ChampSelect } from '../../components/BarreFiltres';
import ChampMois, { cycleMensuelDepuisMois } from '../../components/ChampMois';
import FiltreCollaborateur from '../../components/FiltreCollaborateur';
import SelecteurCollaborateursMulti from '../../components/SelecteurCollaborateursMulti';
import { EmptyState, LoadingState, PageHeader } from '../../components/ui';
import { useFiltresUrl } from '../../utils/filtres';
import { formatDate, formatDateHeure, formatHeuresMinutes, formatPeriode, SITE_INTROUVABLE } from '../../utils/format';
import { VALEUR_NON_RECONNUE } from '../../utils/libelles';
import { validerFiltresExportTempsTravail } from '../TempsTravailPanel';

const TAILLE_PAGE = 50;
const JOURS_MAX = 31;

const ETATS: { valeur: EtatTempsTravail; libelle: string; classe: string }[] = [
  { valeur: 'COMPLET', libelle: 'Complet', classe: 'badge badge--success' },
  { valeur: 'EN_COURS', libelle: 'En cours', classe: 'badge badge--default' },
  { valeur: 'INCOMPLET', libelle: 'Incomplet', classe: 'badge badge--warning' },
];

function iso(d: Date): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

function aujourdhuiTunis(): Date {
  const [a, m, j] = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Africa/Tunis',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  })
    .format(new Date())
    .split('-')
    .map(Number);
  return new Date(a, m - 1, j);
}

function moisCourantTunis(): string {
  const d = aujourdhuiTunis();
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}`;
}

function periodeDefaut(): { du: string; au: string } {
  const fin = aujourdhuiTunis();
  const debut = new Date(fin);
  debut.setDate(debut.getDate() - 6);
  return { du: iso(debut), au: iso(fin) };
}

function joursEntre(du: string, au: string): number {
  return Math.round((Date.parse(`${au}T00:00:00Z`) - Date.parse(`${du}T00:00:00Z`)) / 86_400_000) + 1;
}

function erreurPeriode(du: string, au: string): string | null {
  if (!du || !au) return 'Renseignez le début et la fin de la période.';
  if (au < du) return 'La date de fin doit être postérieure ou égale à la date de début.';
  if (joursEntre(du, au) > JOURS_MAX) return `La période ne peut pas dépasser ${JOURS_MAX} jours.`;
  return null;
}

export function membresVersCollaborateurRows(membres: ReadonlyArray<MembreEquipeRegime>): CollaborateurRow[] {
  return membres.map((m) => ({
    identifiant: m.collaborateur_id,
    matricule: m.matricule ?? '',
    prenom: m.prenom ?? '',
    nom: m.nom ?? (m.nom_complet ?? ''),
    statut: 'ACTIF',
  }));
}

const FMT_HEURE = new Intl.DateTimeFormat('fr-FR', {
  timeZone: 'Africa/Tunis',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});
const FMT_HEURE_SEC = new Intl.DateTimeFormat('fr-FR', {
  timeZone: 'Africa/Tunis',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hourCycle: 'h23',
});
const FMT_JOUR = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Africa/Tunis',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
});

function heureAvecJour(isoTs: string | null | undefined, jour: string, secondes = false): string {
  if (!isoTs) return '—';
  const d = new Date(isoTs);
  if (Number.isNaN(d.getTime())) return '—';
  const heure = (secondes ? FMT_HEURE_SEC : FMT_HEURE).format(d);
  return FMT_JOUR.format(d) > jour ? `${heure} (J+1)` : heure;
}

function minutesAmbigues(l: LigneTempsTravail): Set<string> {
  const instants = [
    ...l.paires.flatMap((p) => [p.entree, p.sortie]),
    ...l.orphelins.map((o) => o.horodatage),
  ].filter(Boolean);
  const parMinute = new Map<string, Set<string>>();
  for (const t of instants) {
    const d = new Date(t);
    if (Number.isNaN(d.getTime())) continue;
    const cle = FMT_JOUR.format(d) + ' ' + FMT_HEURE.format(d);
    parMinute.set(cle, (parMinute.get(cle) ?? new Set()).add(t));
  }
  return new Set([...parMinute].filter(([, v]) => v.size > 1).map(([k]) => k));
}

function hms(ambigues: Set<string>, isoTs: string | null | undefined, jour: string): string {
  if (!isoTs) return '—';
  const d = new Date(isoTs);
  if (Number.isNaN(d.getTime())) return '—';
  return heureAvecJour(isoTs, jour, ambigues.has(FMT_JOUR.format(d) + ' ' + FMT_HEURE.format(d)));
}

function EtatBadge({ etat, jusqua }: { etat: EtatTempsTravail; jusqua?: string | null }) {
  const e = ETATS.find((x) => x.valeur === etat);
  const d = etat === 'EN_COURS' && jusqua ? new Date(jusqua) : null;
  const libelle = d && !Number.isNaN(d.getTime())
    ? `En cours jusqu’au ${formatDateHeure(jusqua)}`
    : (e?.libelle ?? VALEUR_NON_RECONNUE);
  return <span className={e?.classe ?? 'badge badge--default'}>{libelle}</span>;
}

const Manuel = () => <span className="muted small"> (manuel)</span>;

function Horaires({ ligne }: { ligne: LigneTempsTravail }) {
  const { paires, orphelins, jour } = ligne;
  if (paires.length === 0 && orphelins.length === 0) return <span className="muted">—</span>;
  const amb = minutesAmbigues(ligne);
  const h = (t: string | null | undefined) => hms(amb, t, jour);
  return (
    <div>
      {paires.map((p, i) => (
        <div key={`p${i}`}>
          {h(p.entree)}
          {p.entree_manuelle ? <Manuel /> : null}
          {' → '}
          {h(p.sortie)}
          {p.sortie_manuelle ? <Manuel /> : null}
        </div>
      ))}
      {orphelins.map((o, i) => (
        <div
          key={`o${i}`}
          className="muted"
          style={{ fontStyle: 'italic' }}
          title="Pointage sans entrée ou sans sortie correspondante : non compté dans le total"
        >
          {o.type === 'SORTIE' ? `— → ${h(o.horodatage)}` : `${h(o.horodatage)} → —`}
          {o.manuel ? <Manuel /> : null}
        </div>
      ))}
    </div>
  );
}

function filtresDefaut() {
  return { ...periodeDefaut(), collab: '', site: '', etat: '' };
}

/**
 * Portail Web RO — Temps de travail & Export Excel restreints à l'équipe D-H03 du responsable (D-P33).
 */
export default function EquipeTempsTravailPage({
  initialEquipe,
  initialData,
}: {
  initialEquipe?: MembreEquipeRegime[];
  initialData?: TempsTravailReponse;
} = {}) {
  const defauts = useMemo(filtresDefaut, []);
  const filtres = useFiltresUrl(defauts, 'eq_');
  const f = filtres.valeurs;
  const [page, setPage] = useState(0);
  const [membres, setMembres] = useState<MembreEquipeRegime[]>(initialEquipe ?? []);
  const [collabsLoading, setCollabsLoading] = useState(!initialEquipe);
  const [sites, setSites] = useState<Pick<PresenceSite, 'id' | 'code' | 'libelle'>[]>([]);
  const [data, setData] = useState<TempsTravailReponse | null>(initialData ?? null);
  const [loading, setLoading] = useState(!initialData);
  const [err, setErr] = useState<string | null>(null);
  const [erreurDates, setErreurDates] = useState<string | null>(null);
  const [collabRegimeModal, setCollabRegimeModal] = useState<{ id: string; nom: string | null } | null>(null);

  const [moisExport, setMoisExport] = useState<string>(moisCourantTunis);
  const [collabsExport, setCollabsExport] = useState<string[]>([]);
  const [exportTente, setExportTente] = useState(false);
  const [exportEnCours, setExportEnCours] = useState(false);
  const [exportErr, setExportErr] = useState<string | null>(null);
  const monteRef = useRef(true);
  const reqIdRef = useRef(0);

  useEffect(() => {
    monteRef.current = true;
    return () => {
      monteRef.current = false;
    };
  }, []);

  const collabsRows = useMemo(() => membresVersCollaborateurRows(membres), [membres]);
  const erreurLocale = erreurPeriode(f.du, f.au);
  const erreurAffichee = erreurLocale ?? erreurDates;

  const cycleExport = useMemo(() => cycleMensuelDepuisMois(moisExport), [moisExport]);
  const validationExport = useMemo(
    () => validerFiltresExportTempsTravail(moisExport, collabsExport),
    [moisExport, collabsExport],
  );

  useEffect(() => {
    if (initialEquipe) return;
    let annule = false;
    setCollabsLoading(true);
    void getEquipeCollaborateurs()
      .then((liste) => {
        if (!annule) setMembres(liste);
      })
      .catch(() => {
        if (!annule) setMembres([]);
      })
      .finally(() => {
        if (!annule) setCollabsLoading(false);
      });
    void getSitesMobile()
      .then((s) => {
        if (!annule) setSites(s);
      })
      .catch(() => {
        if (!annule) setSites([]);
      });
    return () => {
      annule = true;
    };
  }, [initialEquipe]);

  useEffect(() => {
    if (f.collab && collabsExport.length === 0 && !exportTente) {
      setCollabsExport([f.collab]);
    }
  }, [f.collab, collabsExport.length, exportTente]);

  const charger = useCallback(async () => {
    const reqId = ++reqIdRef.current;
    if (erreurPeriode(f.du, f.au)) {
      setData(null);
      setErr(null);
      setLoading(false);
      return;
    }
    setLoading(true);
    setErr(null);
    setErreurDates(null);
    try {
      const res = await getEquipeTempsTravail(
        { du: f.du, au: f.au, collaborateurId: f.collab, siteId: f.site, etat: f.etat },
        page,
        TAILLE_PAGE,
      );
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      setData(res);
    } catch (e) {
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      setData(null);
      if (e instanceof PresenceApiError && (e.code === 'PERIODE_TROP_LONGUE' || e.code === 'PERIODE_INVALIDE')) {
        setErreurDates(e.message);
      } else {
        setErr(messageRegimeErreur(e, messagePresenceErreur(e, 'Impossible de charger le temps de travail de votre équipe')));
      }
    } finally {
      if (monteRef.current && reqId === reqIdRef.current) {
        setLoading(false);
      }
    }
  }, [f.du, f.au, f.collab, f.site, f.etat, page]);

  useEffect(() => {
    if (initialData) return;
    void charger();
  }, [charger, initialData]);

  function changer(c: Partial<Record<keyof typeof defauts, string>>) {
    setPage(0);
    filtres.definir(c);
  }

  function selectionnerTouteEquipe() {
    setCollabsExport(membres.map((m) => m.collaborateur_id));
    setExportErr(null);
  }

  async function exporter() {
    setExportTente(true);
    setExportErr(null);
    if (!estMoisIsoValide(moisExport) || collabsExport.length === 0) {
      return;
    }
    setExportEnCours(true);
    try {
      await exporterEquipeTempsTravailExcel({
        mois: moisExport,
        collaborateurIds: collabsExport,
        siteId: f.site || undefined,
        etat: f.etat || undefined,
      });
    } catch (e) {
      setExportErr(messageRegimeErreur(e, 'Export impossible'));
    } finally {
      setExportEnCours(false);
    }
  }

  const lignes = data?.lignes.content ?? [];
  const totalPages = data?.lignes.totalPages ?? 0;
  const siteOptions = sites
    .map((s) => ({ valeur: s.id, libelle: s.libelle || s.code }))
    .sort((a, b) => a.libelle.localeCompare(b.libelle, 'fr'));

  return (
    <div>
      <PageHeader
        title="Temps de travail de mon équipe"
        lead="Consultez les pointages validés, les heures normales et supplémentaires selon les régimes en vigueur, et exportez l’Excel mensuel de votre équipe."
      />

      <div className="panel">
        <section
          aria-label="Export Excel Équipe (cycle du 27 au 26)"
          style={{
            border: '1px solid var(--color-border, #d8dee9)',
            borderRadius: 8,
            padding: 16,
            marginBottom: 16,
            background: 'var(--color-surface-subtle, #f8fafc)',
          }}
        >
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', flexWrap: 'wrap', gap: 8, marginBottom: 12 }}>
            <h2 style={{ margin: 0, fontSize: '1rem' }}>Export Excel Pointage Équipe (cycle du 27 au 26)</h2>
            {cycleExport ? (
              <span className="muted small">
                Cycle : {formatPeriode(cycleExport.du, cycleExport.au)}
              </span>
            ) : null}
          </div>

          <div style={{ display: 'grid', gridTemplateColumns: 'minmax(220px, 280px) 1fr auto', gap: 16, alignItems: 'start' }}>
            <div>
              <ChampMois
                id="eq-export-mois"
                libelle="Mois de pointage *"
                valeur={moisExport}
                required
                disabled={exportEnCours}
                invalide={exportTente && !!validationExport.erreurMois}
                onChange={(m) => {
                  setMoisExport(m);
                  setExportErr(null);
                }}
              />
              {exportTente && validationExport.erreurMois ? (
                <p className="field-error text-danger small" role="alert" style={{ margin: '4px 0 0' }}>
                  {validationExport.erreurMois}
                </p>
              ) : null}
            </div>

            <div>
              <div style={{ display: 'flex', justifyContent: 'flex-end', marginBottom: 4 }}>
                <button
                  type="button"
                  className="btn btn--ghost btn--sm"
                  disabled={exportEnCours || membres.length === 0}
                  onClick={selectionnerTouteEquipe}
                >
                  Toute mon équipe ({membres.length})
                </button>
              </div>
              <SelecteurCollaborateursMulti
                id="eq-export-collabs"
                libelle="Membres de mon équipe à exporter (min. 1) *"
                collaborateurs={collabsRows}
                valeurs={collabsExport}
                chargement={collabsLoading}
                disabled={exportEnCours}
                invalide={exportTente && !!validationExport.erreurCollaborateurs}
                onChange={(ids) => {
                  setCollabsExport(ids);
                  setExportErr(null);
                }}
              />
              {exportTente && validationExport.erreurCollaborateurs ? (
                <p className="field-error text-danger small" role="alert" style={{ margin: '4px 0 0' }}>
                  {validationExport.erreurCollaborateurs}
                </p>
              ) : null}
            </div>

            <div style={{ paddingTop: 22 }}>
              <button
                type="button"
                className="btn btn--primary"
                disabled={exportEnCours}
                onClick={() => void exporter()}
              >
                {exportEnCours ? 'Export…' : 'Exporter Excel (.xlsx)'}
              </button>
            </div>
          </div>

          {exportErr ? (
            <div className="alert alert--error" role="alert" style={{ marginTop: 12 }}>
              {exportErr}
            </div>
          ) : null}
        </section>

        <BarreFiltres
          id="equipe-temps-travail"
          nbResultats={data?.nb_lignes ?? 0}
          nbActifs={filtres.nbActifs}
          onReinitialiser={() => {
            setPage(0);
            filtres.reinitialiser();
          }}
        >
          <ChampDate id="eq-du" libelle="Du" valeur={f.du} max={f.au || undefined} onChange={(v) => changer({ du: v })} />
          <ChampDate id="eq-au" libelle="Au" valeur={f.au} min={f.du || undefined} onChange={(v) => changer({ au: v })} />
          <FiltreCollaborateur
            id="eq-collab"
            collaborateurs={collabsRows}
            valeur={f.collab}
            chargement={collabsLoading}
            onChange={(v) => changer({ collab: v })}
          />
          <ChampSelect
            id="eq-site"
            libelle="Site"
            valeur={f.site}
            options={siteOptions}
            toutesLibelle="Tous les sites"
            onChange={(v) => changer({ site: v })}
          />
          <ChampSelect
            id="eq-etat"
            libelle="État"
            valeur={f.etat}
            options={ETATS.map((e) => ({ valeur: e.valeur, libelle: e.libelle }))}
            toutesLibelle="Tous les états"
            onChange={(v) => changer({ etat: v })}
          />
        </BarreFiltres>

        {!erreurLocale ? (
          <p className="muted small" style={{ margin: '4px 0 0' }}>Période affichée : {formatPeriode(f.du, f.au)}</p>
        ) : null}
        {erreurAffichee ? (
          <div className="alert alert--error" role="alert">
            {erreurAffichee}
          </div>
        ) : null}
        {err ? (
          <div className="alert alert--error" role="alert">
            {err}{' '}
            <button type="button" className="btn btn--ghost btn--sm" onClick={() => void charger()}>
              Réessayer
            </button>
          </div>
        ) : null}

        {loading ? (
          <LoadingState label="Chargement du temps de travail…" />
        ) : data && data.nb_lignes === 0 ? (
          filtres.nbActifs > 0 ? (
            <AucunResultat
              onReinitialiser={() => {
                setPage(0);
                filtres.reinitialiser();
              }}
            />
          ) : (
            <EmptyState icon="inbox" title="Aucun pointage retenu sur cette période">
              Seuls les pointages validés (y compris manuels) de votre équipe sont comptés.
            </EmptyState>
          )
        ) : data ? (
          <>
            <div
              role="status"
              aria-label="Totaux du résultat filtré"
              style={{ display: 'flex', gap: 24, flexWrap: 'wrap', margin: '12px 0' }}
            >
              <div>
                <div className="muted small">Total travaillé</div>
                <strong>{formatHeuresMinutes(data.total_minutes)}</strong>
              </div>
              <div>
                <div className="muted small">Journées</div>
                <strong>{data.nb_lignes}</strong>
              </div>
              <div>
                <div className="muted small">Journées incomplètes</div>
                <strong>{data.nb_incompletes ?? 0}</strong>
              </div>
              <div>
                <div className="muted small">En cours</div>
                <strong>{data.nb_en_cours ?? 0}</strong>
              </div>
            </div>

            <div className="table-wrap">
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Collaborateur</th>
                    <th>Site</th>
                    <th>Jour</th>
                    <th>Entrées / sorties</th>
                    <th>Première entrée</th>
                    <th>Dernière sortie</th>
                    <th>Total</th>
                    <th>État</th>
                  </tr>
                </thead>
                <tbody>
                  {lignes.map((l) => (
                    <tr key={`${l.collaborateur_id}|${l.site_id}|${l.jour}`}>
                      <td>
                        <div><strong>{l.collaborateur_nom || 'Collaborateur'}</strong></div>
                        {l.collaborateur_matricule ? <div className="muted small">{l.collaborateur_matricule}</div> : null}
                      </td>
                      <td>{l.site_libelle || SITE_INTROUVABLE}</td>
                      <td>{formatDate(l.jour)}</td>
                      <td>
                        <Horaires ligne={l} />
                      </td>
                      <td>{hms(minutesAmbigues(l), l.premiere_entree, l.jour)}</td>
                      <td>{hms(minutesAmbigues(l), l.derniere_sortie, l.jour)}</td>
                      <td>{formatHeuresMinutes(l.minutes_travaillees)}</td>
                      <td>
                        <EtatBadge etat={l.etat} jusqua={l.en_cours_jusqu_a} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="pager">
              <button type="button" className="btn btn--ghost" disabled={page <= 0} onClick={() => setPage((p) => p - 1)}>
                Précédent
              </button>
              <span className="muted small">
                Page {page + 1} sur {Math.max(totalPages, 1)} ({data.lignes.totalElements} journées)
              </span>
              <button type="button" className="btn btn--ghost" disabled={page + 1 >= totalPages} onClick={() => setPage((p) => p + 1)}>
                Suivant
              </button>
            </div>

            {data.synthese.length > 0 ? (
              <>
                <h2 className="mt-md" style={{ fontSize: '1.05rem' }}>Synthèse par collaborateur</h2>
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Collaborateur</th>
                        <th>Régime</th>
                        <th>Jours</th>
                        <th>Incomplètes</th>
                        <th>Total</th>
                        <th>Heures normales</th>
                        <th>Heures sup</th>
                        <th>Heures 100 %</th>
                        <th>Action</th>
                      </tr>
                    </thead>
                    <tbody>
                      {data.synthese.map((s) => (
                        <tr key={s.collaborateur_id}>
                          <td>
                            <div><strong>{s.collaborateur_nom || 'Collaborateur'}</strong></div>
                            {s.collaborateur_matricule ? <div className="muted small">{s.collaborateur_matricule}</div> : null}
                          </td>
                          <td>
                            {s.regime_libelle ? (
                              <span className="badge badge--default">{s.regime_libelle}</span>
                            ) : (
                              '—'
                            )}
                          </td>
                          <td>{s.nb_jours}</td>
                          <td>{s.nb_incompletes ?? 0}</td>
                          <td>{formatHeuresMinutes(s.minutes)}</td>
                          <td>{s.minutes_normales != null ? formatHeuresMinutes(s.minutes_normales) : '—'}</td>
                          <td>{s.minutes_heures_sup != null ? formatHeuresMinutes(s.minutes_heures_sup) : '—'}</td>
                          <td>{s.minutes_heures_100 != null ? formatHeuresMinutes(s.minutes_heures_100) : '—'}</td>
                          <td>
                            <button
                              type="button"
                              className="btn btn--ghost btn--sm"
                              onClick={() =>
                                setCollabRegimeModal({ id: s.collaborateur_id, nom: s.collaborateur_nom })
                              }
                            >
                              Changer de régime
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </>
            ) : null}
          </>
        ) : null}
      </div>

      {collabRegimeModal ? (
        <AffectationRegimeModal
          collaborateurId={collabRegimeModal.id}
          collaborateurNom={collabRegimeModal.nom}
          onClose={() => setCollabRegimeModal(null)}
          onModifie={() => void charger()}
        />
      ) : null}
    </div>
  );
}
