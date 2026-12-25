import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  getDemandesAdministrativesListe,
  getDocumentsFileAttente,
  getPlaintesRh,
  getTousCollaborateurs,
  type DemandeAdministrative,
} from '../api/rhClient';
import { getDemandesManuelles, getPresencePointages, type PresencePointage } from '../api/presenceApi';
import { getDemandesHeuresSup } from '../api/heuresSupApi';
import { getCompteurAlertesEcart } from '../api/alertesEcartApi';
import { getToken } from '../api/auth';
import { canWriteBackoffice } from '../auth/jwtRoles';
import { useLectureSeule } from '../auth/useLectureSeule';
import { Avatar, statusInfo } from '../components/ui';
import { intituleDemande, periodeDemande } from '../utils/demandes';
import { jourIso } from '../utils/format';
import { libelle } from '../utils/libelles';

type FiltreDemande = 'TOUTES' | 'CONGE' | 'AUTORISATION_SORTIE' | 'ORDRE_MISSION';

type JourPointageStat = {
  iso: string;
  labelJour: string;
  labelDate: string;
  entrees: number;
  sorties: number;
};

type BarreFallback = {
  label: string;
  valeur: number;
  couleur: string;
};

function construire7DerniersJours(): JourPointageStat[] {
  const jours: JourPointageStat[] = [];
  const fmtJour = new Intl.DateTimeFormat('fr-FR', { timeZone: 'Africa/Tunis', weekday: 'short' });
  const fmtDate = new Intl.DateTimeFormat('fr-FR', { timeZone: 'Africa/Tunis', day: '2-digit', month: '2-digit' });
  const maintenant = Date.now();
  for (let i = 6; i >= 0; i -= 1) {
    const d = new Date(maintenant - i * 86_400_000);
    const labelRaw = fmtJour.format(d).replace('.', '');
    jours.push({
      iso: jourIso(d),
      labelJour: labelRaw.charAt(0).toUpperCase() + labelRaw.slice(1),
      labelDate: fmtDate.format(d),
      entrees: 0,
      sorties: 0,
    });
  }
  return jours;
}

function agregerPointages(pointages: PresencePointage[]): JourPointageStat[] {
  const jours = construire7DerniersJours();
  const parIso = new Map(jours.map((j) => [j.iso, j]));
  for (const pt of pointages) {
    if (!pt.serverTs || pt.statut !== 'VALIDE') continue;
    const d = new Date(pt.serverTs);
    if (Number.isNaN(d.getTime())) continue;
    const bucket = parIso.get(jourIso(d));
    if (!bucket) continue;
    const t = String(pt.type ?? '').toUpperCase();
    if (t === 'ENTREE') bucket.entrees += 1;
    else if (t === 'SORTIE') bucket.sorties += 1;
  }
  return jours;
}

function badgeTypeDemande(type: string): { lib: string; classe: string } {
  const t = type.toUpperCase();
  if (t === 'CONGE') return { lib: 'Congé', classe: 'status--warning' };
  if (t === 'AUTORISATION_SORTIE') return { lib: 'Sortie', classe: 'status--info' };
  if (t === 'ORDRE_MISSION') return { lib: 'Mission', classe: 'status--success' };
  return { lib: libelle('typeDemande', type), classe: 'status--neutral' };
}

export default function HomePage() {
  const lectureSeule = useLectureSeule();
  // Plaintes : RH et ADMIN seulement (D-N01.a) ; pas d'appel ni de carte pour DIRECTION.
  const voitPlaintes = canWriteBackoffice(getToken());

  const [plaintes, setPlaintes] = useState<number | null>(null);
  const [docs, setDocs] = useState<number | null>(null);
  const [demandes, setDemandes] = useState<number | null>(null);
  const [collabs, setCollabs] = useState<number | null>(null);
  const [listeDemandes, setListeDemandes] = useState<DemandeAdministrative[]>([]);
  const [loadingDemandes, setLoadingDemandes] = useState(true);

  const [pointages7j, setPointages7j] = useState<JourPointageStat[] | null>(null);
  const [aDesPointages, setADesPointages] = useState(false);

  const [nbManuels, setNbManuels] = useState<number | null>(null);
  const [nbHeuresSup, setNbHeuresSup] = useState<number | null>(null);
  const [nbAlertes, setNbAlertes] = useState<number | null>(null);

  const [filtreDemande, setFiltreDemande] = useState<FiltreDemande>('TOUTES');
  const [err, setErr] = useState<string | null>(null);

  useEffect(() => {
    let cancel = false;
    const jours = construire7DerniersJours();
    const du = jours[0].iso;
    const au = jours[6].iso;

    void (async () => {
      // D-T01 : chaque carte compte exactement ce que l'écran ouvert affiche avec le même filtre.
      const [rPlaintes, rDocs, rDemandes, rCollabs, rPointages, rManuels, rHeuresSup, rAlertes] = await Promise.allSettled([
        voitPlaintes ? getPlaintesRh() : Promise.resolve([]),
        getDocumentsFileAttente(),
        getDemandesAdministrativesListe({ statut: 'EN_VALIDATION_RRH' }),
        getTousCollaborateurs(),
        getPresencePointages({ du, au, size: 200 }),
        getDemandesManuelles('EN_ATTENTE'),
        getDemandesHeuresSup({ statut: 'EN_ATTENTE' }, 0, 1),
        getCompteurAlertesEcart(),
      ]);
      if (cancel) return;

      const erreurs: string[] = [];

      if (rPlaintes.status === 'fulfilled') {
        if (voitPlaintes) setPlaintes(rPlaintes.value.filter((x) => x.statut !== 'FERME').length);
      } else if (voitPlaintes) {
        erreurs.push('plaintes');
      }

      if (rDocs.status === 'fulfilled') {
        setDocs(rDocs.value.filter((x) => x.statut === 'EN_ATTENTE_FILE' || x.statut === 'EN_TRAITEMENT_RH').length);
      } else {
        erreurs.push('documents');
      }

      if (rDemandes.status === 'fulfilled') {
        const enAttente = rDemandes.value.filter((x) => x.statut === 'EN_VALIDATION_RRH');
        setListeDemandes(enAttente);
        setDemandes(enAttente.length);
      } else {
        erreurs.push('demandes');
      }
      setLoadingDemandes(false);

      if (rCollabs.status === 'fulfilled') {
        setCollabs(rCollabs.value.filter((x) => x.statut.toUpperCase() === 'ACTIF').length);
      } else {
        erreurs.push('collaborateurs');
      }

      if (rPointages.status === 'fulfilled') {
        const stats = agregerPointages(rPointages.value.contenu);
        const totalPts = stats.reduce((acc, j) => acc + j.entrees + j.sorties, 0);
        setPointages7j(stats);
        setADesPointages(totalPts > 0);
      } else {
        setPointages7j(null);
        setADesPointages(false);
      }

      if (rManuels.status === 'fulfilled') {
        setNbManuels(rManuels.value.length);
      }
      if (rHeuresSup.status === 'fulfilled') {
        setNbHeuresSup(rHeuresSup.value.totalElements);
      }
      if (rAlertes.status === 'fulfilled') {
        setNbAlertes(rAlertes.value.nonCloses);
      }

      if (erreurs.length > 0 && erreurs.length === (voitPlaintes ? 4 : 3)) {
        setErr('Impossible de charger les indicateurs du tableau de bord pour le moment.');
      }
    })();

    return () => {
      cancel = true;
    };
  }, [voitPlaintes]);

  const n = (v: number | null) => (v === null ? '…' : String(v));

  const stats = [
    ...(!voitPlaintes
      ? []
      : [
          {
            to: '/app/plaintes?statut=OUVERTES',
            value: n(plaintes),
            label: 'Plaintes ouvertes',
            pill: 'Non fermées',
            icon: <IconChat />,
            accent: '#1d4ed8',
            bg: '#eff6ff',
            pillClass: 'status--info',
          },
        ]),
    {
      to: '/app/demandes-administratives?statut=EN_VALIDATION_RRH',
      value: n(demandes),
      label: 'Demandes à décider',
      pill: 'Congés & sorties',
      icon: <IconFile />,
      accent: '#0f766e',
      bg: '#ecfdf5',
      pillClass: 'status--success',
    },
    {
      to: '/app/documents-administratifs?statut=A_TRAITER',
      value: n(docs),
      label: 'Documents en file',
      pill: 'En attente',
      icon: <IconDoc />,
      accent: '#b45309',
      bg: '#fffbeb',
      pillClass: 'status--warning',
    },
    {
      to: '/app/collaborateurs?statut=ACTIF',
      value: n(collabs),
      label: 'Collaborateurs actifs',
      pill: 'Fiches & comptes',
      icon: <IconUsers />,
      accent: '#4338ca',
      bg: '#eef2ff',
      pillClass: 'status--progress',
    },
  ];

  const filePriorite: Array<{
    to: string;
    label: string;
    sub: string;
    count: number | null;
    tone: string;
    bg: string;
    color: string;
    icon: JSX.Element;
  }> = [
    {
      to: '/app/demandes-administratives?statut=EN_VALIDATION_RRH',
      label: lectureSeule ? 'Demandes en attente de décision' : 'Demandes à traiter',
      sub: 'Congés, sorties et missions',
      count: demandes,
      tone: 'status--warning',
      bg: '#fffbeb',
      color: '#b45309',
      icon: <IconFile />,
    },
    {
      to: '/app/documents-administratifs?statut=A_TRAITER',
      label: lectureSeule ? 'File des documents' : 'Documents à traiter',
      sub: 'Attestations et certificats',
      count: docs,
      tone: 'status--info',
      bg: '#eff6ff',
      color: '#1d4ed8',
      icon: <IconDoc />,
    },
    {
      to: '/app/pointage?onglet=manuels',
      label: lectureSeule ? 'Pointages manuels' : 'Pointages manuels à valider',
      sub: 'Régularisations déclarées',
      count: nbManuels,
      tone: 'status--progress',
      bg: '#eef2ff',
      color: '#4338ca',
      icon: <IconClock />,
    },
    {
      to: '/app/heures-sup',
      label: lectureSeule ? 'Heures supplémentaires' : 'Heures sup à valider',
      sub: 'Plages en attente d’accord',
      count: nbHeuresSup,
      tone: 'status--success',
      bg: '#ecfdf5',
      color: '#047857',
      icon: <IconClock />,
    },
    {
      to: '/app/evaluations?onglet=alertes',
      label: 'Alertes d’écart',
      sub: 'Évaluations à clarifier',
      count: nbAlertes,
      tone: 'status--danger',
      bg: '#fef2f2',
      color: '#b91c1c',
      icon: <IconAlert />,
    },
  ];

  const barresFallback: BarreFallback[] = useMemo(() => {
    const nbConges = listeDemandes.filter((d) => d.type_demande === 'CONGE').length;
    const nbSorties = listeDemandes.filter((d) => d.type_demande === 'AUTORISATION_SORTIE').length;
    const nbMissions = listeDemandes.filter((d) => d.type_demande === 'ORDRE_MISSION').length;
    return [
      { label: 'Congés', valeur: nbConges, couleur: '#2563EB' },
      { label: 'Sorties', valeur: nbSorties, couleur: '#10B981' },
      { label: 'Missions', valeur: nbMissions, couleur: '#2563EB' },
      { label: 'Documents', valeur: docs ?? 0, couleur: '#10B981' },
    ];
  }, [listeDemandes, docs]);

  const demandesFiltrees = useMemo(() => {
    const base =
      filtreDemande === 'TOUTES'
        ? listeDemandes
        : listeDemandes.filter((d) => d.type_demande.toUpperCase() === filtreDemande);
    return base.slice(0, 5);
  }, [listeDemandes, filtreDemande]);

  const filtresPills: Array<{ id: FiltreDemande; label: string }> = [
    { id: 'TOUTES', label: 'Toutes' },
    { id: 'CONGE', label: 'Congés' },
    { id: 'AUTORISATION_SORTIE', label: 'Sorties' },
    { id: 'ORDRE_MISSION', label: 'Missions' },
  ];

  return (
    <div className="page dash">
      <header className="dash-hero">
        <h2>Tableau de bord</h2>
        <p>
          {lectureSeule
            ? 'Vue d’ensemble en consultation (compteurs et listes).'
            : 'Pilotage quotidien de l’activité RH en temps réel.'}
        </p>
      </header>

      {err ? <div className="alert alert--error" role="alert">{err}</div> : null}

      {/* Row 1 : 4 KPI cards pleine largeur */}
      <section className="dash-stats" aria-label="Indicateurs">
        {stats.map((s) => (
          <Link key={s.to} to={s.to} className="dash-stat card anim-lift">
            <div className="dash-stat__top">
              <span className="dash-stat__label">{s.label}</span>
              <span className="dash-stat__icon" style={{ background: s.bg, color: s.accent }} aria-hidden>
                {s.icon}
              </span>
            </div>
            <div className="dash-stat__value" aria-busy={s.value === '…'}>{s.value}</div>
            <div className="dash-stat__foot">
              <span className={`status ${s.pillClass}`}>{s.pill}</span>
            </div>
          </Link>
        ))}
      </section>

      {/* Row 2 : Grille Bento 2 colonnes (7fr / 5fr) */}
      <section className="dash-bento" aria-label="Activité et priorités">
        <div className="panel dash-card">
          <div className="dash-card__head">
            <div>
              <h3 className="panel__title" style={{ marginBottom: 2 }}>
                {aDesPointages ? 'Pointages — 7 derniers jours' : 'Activité des dossiers en attente'}
              </h3>
              <p className="muted small" style={{ margin: 0 }}>
                {aDesPointages
                  ? 'Pointages validés (entrées et sorties) sur la semaine glissante.'
                  : 'Répartition actuelle des demandes administratives et documents à traiter.'}
              </p>
            </div>
            {aDesPointages ? (
              <div className="dash-legend" aria-hidden>
                <span className="dash-legend__item">
                  <span className="dash-legend__dot" style={{ background: '#2563EB' }} />
                  Entrées
                </span>
                <span className="dash-legend__item">
                  <span className="dash-legend__dot" style={{ background: '#10B981' }} />
                  Sorties
                </span>
              </div>
            ) : null}
          </div>

          {aDesPointages && pointages7j ? (
            <GraphiquePointages donnees={pointages7j} />
          ) : (
            <GraphiqueRepartition barres={barresFallback} />
          )}
        </div>

        <div className="panel dash-card">
          <div className="dash-card__head">
            <h3 className="panel__title" style={{ marginBottom: 0 }}>À traiter en priorité</h3>
            <span className="muted small">File en cours</span>
          </div>
          <div className="dash-priority-list">
            {filePriorite.map((item) => (
              <Link key={item.to} to={item.to} className="dash-priority-item">
                <span
                  className="dash-priority-item__icon"
                  style={{ background: item.bg, color: item.color }}
                  aria-hidden
                >
                  {item.icon}
                </span>
                <span className="dash-priority-item__body">
                  <span className="dash-priority-item__title">{item.label}</span>
                  <span className="dash-priority-item__sub">{item.sub}</span>
                </span>
                <span className="dash-priority-item__right">
                  {item.count !== null ? (
                    <span className={`status dash-priority-item__count ${item.count > 0 ? item.tone : 'status--neutral'}`}>
                      {item.count}
                    </span>
                  ) : null}
                  <svg className="dash-priority-item__chevron" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden>
                    <path d="M9 18l6-6-6-6" strokeLinecap="round" strokeLinejoin="round" />
                  </svg>
                </span>
              </Link>
            ))}
          </div>
        </div>
      </section>

      {/* Row 3 : Dernières demandes en attente */}
      <section className="panel panel--flush dash-card" aria-labelledby="dash-demandes-title">
        <div className="dash-table-head">
          <div>
            <h3 id="dash-demandes-title" className="panel__title" style={{ marginBottom: 2 }}>
              Dernières demandes en attente
            </h3>
            <p className="muted small" style={{ margin: 0 }}>
              {listeDemandes.length === 0 && !loadingDemandes
                ? 'Aucune demande à arbitrer.'
                : `${Math.min(5, demandesFiltrees.length)} sur ${listeDemandes.length} en attente de validation RH`}
            </p>
          </div>
          <div className="dash-table-head__actions">
            <div className="dash-pills" role="group" aria-label="Filtrer par type de demande">
              {filtresPills.map((p) => (
                <button
                  key={p.id}
                  type="button"
                  className={`dash-pill${filtreDemande === p.id ? ' dash-pill--active' : ''}`}
                  aria-pressed={filtreDemande === p.id}
                  onClick={() => setFiltreDemande(p.id)}
                >
                  {p.label}
                </button>
              ))}
            </div>
            <Link to="/app/demandes-administratives?statut=EN_VALIDATION_RRH" className="dash-see-all">
              Voir tout →
            </Link>
          </div>
        </div>

        {loadingDemandes ? (
          <div className="loading" role="status" aria-live="polite">
            <span className="spinner" aria-hidden />
            <span>Chargement des demandes…</span>
          </div>
        ) : demandesFiltrees.length === 0 ? (
          <div className="dash-empty">
            <span className="dash-empty__icon" aria-hidden>
              <IconCheck />
            </span>
            <p className="dash-empty__title">Tout est à jour — aucune demande en attente de validation</p>
            <p className="muted small" style={{ margin: 0 }}>
              {filtreDemande === 'TOUTES'
                ? 'Les nouvelles demandes soumises par les responsables apparaîtront ici.'
                : 'Aucune demande de ce type n’est en attente actuellement.'}
            </p>
          </div>
        ) : (
          <div className="table-wrap">
            <table className="data-table dash-table">
              <caption className="sr-only">Dernières demandes administratives en attente</caption>
              <thead>
                <tr>
                  <th scope="col">Collaborateur</th>
                  <th scope="col">Type</th>
                  <th scope="col">Période</th>
                  <th scope="col">Statut</th>
                  <th scope="col" style={{ textAlign: 'right' }}>Action</th>
                </tr>
              </thead>
              <tbody>
                {demandesFiltrees.map((d) => {
                  const nom = (d.demandeur_nom ?? '').trim() || 'Collaborateur';
                  const typeInfo = badgeTypeDemande(d.type_demande);
                  const intitule = d.type_demande === 'CONGE' ? intituleDemande(d) : typeInfo.lib;
                  return (
                    <tr key={d.identifiant}>
                      <td>
                        <div className="cell-user">
                          <Avatar name={nom} size={32} />
                          <div className="dash-user-meta">
                            <span className="dash-user-name">{nom}</span>
                            {d.demandeur_unite ? (
                              <span className="cell-meta">{d.demandeur_unite}</span>
                            ) : null}
                          </div>
                        </div>
                      </td>
                      <td>
                        <span className={`status ${typeInfo.classe}`}>{intitule}</span>
                      </td>
                      <td className="cell-meta">{periodeDemande(d)}</td>
                      <td>
                        <span className="status status--warning">
                          <span className="dash-status-dot dash-status-dot--amber" aria-hidden />
                          {statusInfo('STATUT_DEMANDE', d.statut).label}
                        </span>
                      </td>
                      <td style={{ textAlign: 'right' }}>
                        <Link
                          to={`/app/demandes-administratives/${encodeURIComponent(d.identifiant)}`}
                          className="btn btn--secondary btn--sm"
                        >
                          Examiner
                        </Link>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}

function GraphiquePointages({ donnees }: { donnees: JourPointageStat[] }) {
  const maxVal = Math.max(4, ...donnees.flatMap((d) => [d.entrees, d.sorties]));
  const paliers = [maxVal, Math.round(maxVal * 0.66), Math.round(maxVal * 0.33), 0];

  return (
    <div className="dash-chart" role="img" aria-label="Graphique des pointages validés sur les 7 derniers jours">
      <div className="dash-chart__y">
        {paliers.map((p, idx) => (
          <span key={idx}>{p}</span>
        ))}
      </div>
      <div className="dash-chart__plot">
        <div className="dash-chart__grid" aria-hidden>
          <span />
          <span />
          <span />
          <span />
        </div>
        <div className="dash-chart__bars">
          {donnees.map((j) => {
            const hEntrees = `${Math.max(j.entrees > 0 ? 4 : 0, Math.round((j.entrees / maxVal) * 100))}%`;
            const hSorties = `${Math.max(j.sorties > 0 ? 4 : 0, Math.round((j.sorties / maxVal) * 100))}%`;
            return (
              <div key={j.iso} className="dash-chart__group" title={`${j.labelJour} ${j.labelDate} : ${j.entrees} entrées, ${j.sorties} sorties`}>
                <div className="dash-chart__bar-pair">
                  <span className="dash-chart__bar dash-chart__bar--blue" style={{ height: hEntrees }} />
                  <span className="dash-chart__bar dash-chart__bar--emerald" style={{ height: hSorties }} />
                </div>
                <span className="dash-chart__label">
                  <strong>{j.labelJour}</strong>
                  <span>{j.labelDate}</span>
                </span>
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
}

function GraphiqueRepartition({ barres }: { barres: BarreFallback[] }) {
  const maxVal = Math.max(4, ...barres.map((b) => b.valeur));
  const paliers = [maxVal, Math.round(maxVal * 0.66), Math.round(maxVal * 0.33), 0];

  return (
    <div className="dash-chart" role="img" aria-label="Répartition des dossiers en attente par catégorie">
      <div className="dash-chart__y">
        {paliers.map((p, idx) => (
          <span key={idx}>{p}</span>
        ))}
      </div>
      <div className="dash-chart__plot">
        <div className="dash-chart__grid" aria-hidden>
          <span />
          <span />
          <span />
          <span />
        </div>
        <div className="dash-chart__bars">
          {barres.map((b) => {
            const h = `${Math.max(b.valeur > 0 ? 5 : 2, Math.round((b.valeur / maxVal) * 100))}%`;
            return (
              <div key={b.label} className="dash-chart__group" title={`${b.label} : ${b.valeur}`}>
                <div className="dash-chart__bar-single">
                  <span
                    className="dash-chart__bar-val"
                    aria-hidden
                  >
                    {b.valeur}
                  </span>
                  <span
                    className="dash-chart__bar dash-chart__bar--wide"
                    style={{ height: h, background: b.couleur, opacity: b.valeur > 0 ? 1 : 0.25 }}
                  />
                </div>
                <span className="dash-chart__label">
                  <strong>{b.label}</strong>
                </span>
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
}

function IconClock() {
  return <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M12 7v5l3 2M21 12a9 9 0 11-18 0 9 9 0 0118 0z" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconAlert() {
  return <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M12 9v4M12 17h.01M10.3 3.9L1.8 18a2 2 0 001.7 3h17a2 2 0 001.7-3L13.7 3.9a2 2 0 00-3.4 0z" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconChat() {
  return <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M21 12a8 8 0 01-8 8H8l-5 3v-3H5a8 8 0 118-8h8z" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconFile() {
  return <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M14 2H6a2 2 0 00-2 2v16a2 2 0 002 2h12a2 2 0 002-2V8l-6-6z" strokeLinecap="round" strokeLinejoin="round" /><path d="M14 2v6h6" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconDoc() {
  return <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M9 12h6M9 16h6M7 4h7l5 5v11a2 2 0 01-2 2H7a2 2 0 01-2-2V6a2 2 0 012-2z" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconUsers() {
  return <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M17 21v-2a4 4 0 00-4-4H5a4 4 0 00-4 4v2M9 11a4 4 0 100-8 4 4 0 000 8zM23 21v-2a4 4 0 00-3-3.87M16 3.13a4 4 0 010 7.75" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconCheck() {
  return <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2"><path d="M20 6L9 17l-5-5" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
