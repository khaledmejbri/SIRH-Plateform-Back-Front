import { useEffect, useMemo, useRef, useState, type ComponentType } from 'react';
import { Link, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { apiFetch, getToken, signOut } from '../api/auth';
import { canWriteBackoffice, decodeJwtPayload, isDirectionOnly, isRoWeb } from '../auth/jwtRoles';
import NotificationBell from './NotificationBell';
import ChatbotWidget from '../components/ChatbotWidget';
import ErrorBoundary from '../components/ErrorBoundary';
import { DetailProvider } from '../detail/DetailProvider';
import { demarrerParametres, rafraichirParametres, useParametres } from '../utils/parametresStore';
import { getCompteurMesTaches, type CompteurTaches } from '../api/workflowApi';
import { EVENEMENT_RAFRAICHIR_TACHES } from '../workflow/evenements';
import { GardeNavigationProvider, useGardeNavigation } from '../workflow/gardeNavigation';

type Icone = ComponentType<{ className?: string }>;

type Entree = {
  id: string;
  to: string;
  label: string;
  /** Visible uniquement en écriture RH/ADMIN. */
  writeOnly?: boolean;
  /** Visible uniquement pour RH et ADMIN (plaintes, D-N01.a). */
  rhAdmin?: boolean;
  /** Visible uniquement en consultation (DIRECTION). */
  lectureOnly?: boolean;
};
type Menu =
  | ({ kind: 'lien'; icon: Icone } & Entree)
  | { kind: 'groupe'; id: string; label: string; icon: Icone; enfants: Entree[] };

/** Menu par ordre d'usage (D-N03). */
export const MENU: Menu[] = [
  { kind: 'lien', id: 'accueil', to: '/app/accueil', label: 'Accueil', icon: IconHome },
  { kind: 'lien', id: 'notes-service', to: '/app/notes-service', label: 'Notes de service', icon: IconMegaphone },
  { kind: 'lien', id: 'taches', to: '/app/taches', label: 'Mes tâches', icon: IconCheckSquare },
  {
    kind: 'groupe', id: 'workflows', label: 'Workflows', icon: IconWorkflow, enfants: [
      { id: 'workflows-instances', to: '/app/workflows/instances', label: 'Workflows en cours' },
      { id: 'workflows-delegations', to: '/app/workflows/delegations', label: 'Délégations' },
    ],
  },
  {
    kind: 'groupe', id: 'pointage', label: 'Pointage', icon: IconQr, enfants: [
      { id: 'pointages', to: '/app/pointage?onglet=pointages', label: 'Pointages' },
      { id: 'temps', to: '/app/pointage?onglet=temps', label: 'Temps de travail' },
      { id: 'heures-sup', to: '/app/heures-sup', label: 'Heures supplémentaires' },
      { id: 'manuels', to: '/app/pointage?onglet=manuels', label: 'Pointages manuels' },
      { id: 'sites', to: '/app/pointage', label: 'Sites et bornes' },
    ],
  },
  {
    kind: 'groupe', id: 'collaborateurs', label: 'Collaborateurs', icon: IconUsers, enfants: [
      { id: 'fiches', to: '/app/collaborateurs', label: 'Fiches collaborateurs' },
      { id: 'organigramme', to: '/app/organigramme', label: 'Organigramme' },
      { id: 'soldes', to: '/app/conges/soldes', label: 'Soldes de congé' },
      { id: 'import-collab', to: '/app/collaborateurs/import', label: 'Import des collaborateurs', writeOnly: true },
      { id: 'historique-imports', to: '/app/collaborateurs/historique-imports', label: 'Historique des imports', lectureOnly: true },
    ],
  },
  { kind: 'lien', id: 'demandes', to: '/app/demandes-administratives', label: 'Demandes administratives', icon: IconFile },
  { kind: 'lien', id: 'documents', to: '/app/documents-administratifs', label: 'Documents administratifs', icon: IconDoc },
  {
    kind: 'groupe', id: 'parametrage', label: 'Paramétrage', icon: IconBuilding, enfants: [
      { id: 'parametres', to: '/app/parametres', label: 'Paramètres' },
      { id: 'societe', to: '/app/parametres/societe', label: 'Société' },
      { id: 'fonctions', to: '/app/parametres/fonctions', label: 'Fonctions' },
      { id: 'workflows', to: '/app/parametres/workflows', label: 'Workflows' },
    ],
  },
  { kind: 'lien', id: 'formations', to: '/app/formations', label: 'Formations', icon: IconSchool },
  { kind: 'lien', id: 'evaluations', to: '/app/evaluations', label: 'Évaluations', icon: IconStar },
  { kind: 'lien', id: 'plaintes', to: '/app/plaintes', label: 'Plaintes', icon: IconChat, rhAdmin: true },
];

/** Menu dédié au Portail Web RO / Responsable d'équipe (D-P34). */
export const MENU_RO: Menu[] = [
  { kind: 'lien', id: 'equipe-liste', to: '/app/equipe', label: 'Mon équipe', icon: IconUsers },
  { kind: 'lien', id: 'notes-service', to: '/app/notes-service', label: 'Notes de service', icon: IconMegaphone },
  {
    kind: 'groupe', id: 'equipe-presence', label: 'Présence & Temps', icon: IconQr, enfants: [
      { id: 'equipe-pointages', to: '/app/equipe/pointages', label: 'Pointages & Heures sup' },
      { id: 'equipe-temps-travail', to: '/app/equipe/temps-travail', label: 'Temps de travail & Export' },
      { id: 'equipe-regimes', to: '/app/equipe/regimes', label: 'Régimes d’équipe' },
    ],
  },
  {
    kind: 'groupe', id: 'equipe-validations', label: 'Demandes & Workflows', icon: IconFile, enfants: [
      { id: 'equipe-demandes', to: '/app/equipe/demandes', label: 'Demandes & À valider' },
      { id: 'taches', to: '/app/taches', label: 'Tâches workflow' },
      { id: 'workflows-delegations', to: '/app/workflows/delegations', label: 'Délégations' },
    ],
  },
  { kind: 'lien', id: 'equipe-evaluations', to: '/app/equipe/evaluations', label: 'Évaluations', icon: IconStar },
];

/** Identifiant de l'entrée active d'après l'adresse (y compris sur une page de détail). */
export function entreeActive(pathname: string, search: string): string {
  const p = pathname;
  if (p.startsWith('/app/equipe/temps-travail')) return 'equipe-temps-travail';
  if (p.startsWith('/app/equipe/regimes')) return 'equipe-regimes';
  if (p.startsWith('/app/equipe/pointages')) return 'equipe-pointages';
  if (p.startsWith('/app/equipe/demandes')) return 'equipe-demandes';
  if (p.startsWith('/app/equipe/evaluations')) return 'equipe-evaluations';
  if (p === '/app/equipe' || p.startsWith('/app/equipe/')) return 'equipe-liste';
  if (p.startsWith('/app/pointage/sites')) return 'sites';
  if (p.startsWith('/app/pointage/manuels')) return 'manuels';
  if (p.startsWith('/app/pointage')) {
    const o = new URLSearchParams(search).get('onglet');
    return o === 'pointages' ? 'pointages' : o === 'temps' ? 'temps' : o === 'manuels' ? 'manuels' : 'sites';
  }
  if (p.startsWith('/app/heures-sup')) return 'heures-sup';
  if (p.startsWith('/app/collaborateurs/import')) return 'import-collab';
  if (p.startsWith('/app/collaborateurs/historique-imports')) return 'historique-imports';
  if (p.startsWith('/app/conges/soldes')) return 'soldes';
  if (p.startsWith('/app/collaborateurs')) return 'fiches';
  if (p.startsWith('/app/organigramme') || p.startsWith('/app/organisation')) return 'organigramme';
  if (p.startsWith('/app/formations')) return 'formations';
  if (p.startsWith('/app/demandes-administratives')) return 'demandes';
  if (p.startsWith('/app/documents-administratifs')) return 'documents';
  if (p.startsWith('/app/evaluations')) return 'evaluations';
  if (p.startsWith('/app/plaintes')) return 'plaintes';
  if (p.startsWith('/app/parametres/societe')) return 'societe';
  if (p.startsWith('/app/parametres/fonctions')) return 'fonctions';
  if (p.startsWith('/app/parametres/workflows')) return 'workflows';
  if (p.startsWith('/app/parametres')) return 'parametres';
  if (p.startsWith('/app/workflows/instances')) return 'workflows-instances';
  if (p.startsWith('/app/workflows/delegations')) return 'workflows-delegations';
  if (p.startsWith('/app/taches')) return 'taches';
  if (p.startsWith('/app/notes-service')) return 'notes-service';
  if (p.startsWith('/app/accueil')) return 'accueil';
  return '';
}

function libelleEntree(id: string): string | undefined {
  for (const m of [...MENU, ...MENU_RO]) {
    if (m.kind === 'lien' && m.id === id) return m.label;
    if (m.kind === 'groupe') {
      const e = m.enfants.find((x) => x.id === id);
      if (e) return e.label;
    }
  }
  return undefined;
}

const SECTIONS_MENU: Record<string, string> = {
  accueil: 'Quotidien',
  pointage: 'Gestion RH',
  parametrage: 'Administration',
};

function lireProfilUtilisateur(token: string | null, roOnly: boolean, direction: boolean): { nom: string; role: string } {
  const p = decodeJwtPayload(token);
  const nomBrut =
    (typeof p?.nom_complet === 'string' && p.nom_complet.trim()) ||
    [p?.prenom, p?.nom].filter((v): v is string => typeof v === 'string' && v.trim().length > 0).join(' ').trim() ||
    (typeof p?.name === 'string' && p.name.trim()) ||
    '';
  const role = roOnly ? 'Responsable' : direction ? 'Direction' : 'Administration RH';
  return { nom: nomBrut || role, role };
}

function initialesUtilisateur(nom: string): string {
  const parts = nom.split(/[\s._@+-]+/).filter(Boolean);
  if (parts.length === 0) return 'RH';
  return parts.map((w) => w[0]).slice(0, 2).join('').toUpperCase();
}

export default function AppShell() {
  return (
    <GardeNavigationProvider>
      <AppShellContenu />
    </GardeNavigationProvider>
  );
}

function AppShellContenu() {
  const garde = useGardeNavigation();
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [assistantOuvert, setAssistantOuvert] = useState(false);
  const [rechercheRapide, setRechercheRapide] = useState('');
  const navigate = useNavigate();
  const location = useLocation();
  const token = getToken();
  const direction = isDirectionOnly(token);
  const canWrite = canWriteBackoffice(token);
  const roOnly = isRoWeb(token);
  const menuBtn = useRef<HTMLButtonElement>(null);
  const actif = entreeActive(location.pathname, location.search);
  const parametres = useParametres();
  const profilBase = useMemo(() => lireProfilUtilisateur(token, roOnly, direction), [token, roOnly, direction]);
  const [nomResolu, setNomResolu] = useState<string | null>(null);
  useEffect(() => {
    if (!token) return undefined;
    let cancel = false;
    void apiFetch('/api/referentiel/v1/collaborateurs/moi')
      .then((res) => (res.ok ? res.json() : null))
      .then((data: { nomComplet?: string; nom_complet?: string; prenom?: string; nom?: string } | null) => {
        if (cancel || !data) return;
        const complet =
          (typeof data.nomComplet === 'string' && data.nomComplet.trim()) ||
          (typeof data.nom_complet === 'string' && data.nom_complet.trim()) ||
          [data.prenom, data.nom].filter((v): v is string => typeof v === 'string' && v.trim().length > 0).join(' ').trim();
        if (complet) setNomResolu(complet);
      })
      .catch(() => undefined);
    return () => {
      cancel = true;
    };
  }, [token]);
  const profil = useMemo(
    () => ({ nom: nomResolu || profilBase.nom, role: profilBase.role }),
    [nomResolu, profilBase],
  );
  const dateJour = useMemo(() => {
    try {
      const s = new Intl.DateTimeFormat('fr-FR', {
        timeZone: 'Africa/Tunis',
        weekday: 'long',
        day: 'numeric',
        month: 'long',
        year: 'numeric',
      }).format(new Date());
      return s.charAt(0).toUpperCase() + s.slice(1);
    } catch {
      return '';
    }
  }, []);

  // Libellés paramétrés (lot 3) : chargés à la connexion, revalidés toutes les 60 s.
  useEffect(() => demarrerParametres(), []);

  // Pastille « Mes tâches » (D-W7-02) : compteur rechargé à l'ouverture, toutes les 60 s et sur événement WF_*.
  const [compteurTaches, setCompteurTaches] = useState<CompteurTaches>({ a_traiter: 0, en_retard: 0 });
  useEffect(() => {
    const rafraichir = () => {
      getCompteurMesTaches()
        .then((c) => setCompteurTaches(c))
        .catch(() => undefined);
    };
    rafraichir();
    const timer = window.setInterval(rafraichir, 60_000);
    window.addEventListener(EVENEMENT_RAFRAICHIR_TACHES, rafraichir);
    return () => {
      window.clearInterval(timer);
      window.removeEventListener(EVENEMENT_RAFRAICHIR_TACHES, rafraichir);
    };
  }, []);
  // Les pages qui lisent le contexte du routeur se rendent de nouveau quand un libellé change.
  const contexteRoute = useMemo(
    () => ({ lectureSeule: direction, parametresVersion: parametres.version }),
    [direction, parametres.version],
  );

  // Menu filtré par rôle ; un groupe sans sous-entrée visible n'est pas affiché.
  const menu = useMemo(() => {
    if (roOnly) return MENU_RO;
    const visible = (e: Entree) => (!e.writeOnly || canWrite) && (!e.rhAdmin || canWrite) && (!e.lectureOnly || !canWrite);
    return MENU.flatMap((m): Menu[] => {
      if (m.kind === 'lien') return visible(m) ? [m] : [];
      const enfants = m.enfants.filter(visible);
      return enfants.length > 0 ? [{ ...m, enfants }] : [];
    });
  }, [canWrite, roOnly]);

  const groupeActif = menu.find((m) => m.kind === 'groupe' && m.enfants.some((e) => e.id === actif))?.id;
  const [ouverts, setOuverts] = useState<Record<string, boolean>>({});
  // À l'ouverture d'une page, son groupe est déplié.
  useEffect(() => {
    if (groupeActif) setOuverts((o) => (o[groupeActif] ? o : { ...o, [groupeActif]: true }));
  }, [groupeActif]);

  // Titre d'onglet : libellé de la sous-entrée (D-N03). Les fiches posent leur propre titre.
  useEffect(() => {
    const estFiche =
      /^\/app\/(collaborateurs(?!\/(import|historique-imports))|formations|plaintes|demandes-administratives|documents-administratifs|heures-sup|evaluations|organisation|pointage\/(sites|manuels))\/.+/.test(location.pathname)
      || /^\/app\/equipe\/evaluations\/.+/.test(location.pathname)
      || /^\/app\/equipe\/(?!temps-travail|regimes|pointages|demandes|evaluations).+/.test(location.pathname);
    if (!estFiche) document.title = `${libelleEntree(actif) ?? 'Accueil'} — RH-Connect`;
  }, [actif, location.pathname]);

  // Tiroir (petits écrans) : Échap le ferme et rend le focus au bouton.
  useEffect(() => {
    if (!sidebarOpen) return undefined;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setSidebarOpen(false);
        menuBtn.current?.focus();
      }
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [sidebarOpen]);

  async function logout() {
    if (!(await garde.confirmerSortie())) return;
    await signOut();
    navigate('/login', { replace: true });
  }

  async function naviguerAvecGarde(cible: string) {
    if (garde.estActive() && !(await garde.confirmerSortie())) return;
    setSidebarOpen(false);
    navigate(cible);
  }

  function soumettreRecherche(ev: React.FormEvent) {
    ev.preventDefault();
    const terme = rechercheRapide.trim();
    const base = roOnly ? '/app/equipe' : '/app/collaborateurs';
    const cible = terme ? `${base}?q=${encodeURIComponent(terme)}` : base;
    void naviguerAvecGarde(cible);
  }

  const lien = (e: Entree, Ic?: Icone) => {
    const estActif = actif === e.id || (actif === 'organigramme' && e.id === 'organigramme-param');
    return (
      <Link
        key={e.id}
        to={e.to}
        aria-current={actif === e.id ? 'page' : undefined}
        className={`shell__nav-item${estActif ? ' shell__nav-item--active' : ''}`}
      onClick={(ev) => {
        // Garde de sortie : modifications non enregistrées (éditeur de workflow).
        const modifie = ev.ctrlKey || ev.metaKey || ev.shiftKey || ev.button !== 0;
        if (garde.estActive() && !modifie) {
          ev.preventDefault();
          void garde.confirmerSortie().then((ok) => {
            if (ok) {
              setSidebarOpen(false);
              navigate(e.to);
            }
          });
          return;
        }
        setSidebarOpen(false);
      }}
    >
      {Ic ? <Ic className="shell__nav-icon" /> : null}
      <span className="shell__nav-label">{e.label}</span>
      {e.id === 'taches' && compteurTaches.a_traiter > 0 ? (
        <span
          className={`status ${compteurTaches.en_retard > 0 ? 'status--danger' : 'status--info'}`}
          style={{ marginLeft: 'auto', padding: '1px 7px', fontSize: '0.75rem' }}
          aria-label={`${compteurTaches.a_traiter} tâche${compteurTaches.a_traiter > 1 ? 's' : ''} à traiter${compteurTaches.en_retard > 0 ? `, dont ${compteurTaches.en_retard} en retard` : ''}`}
        >
          {compteurTaches.a_traiter > 99 ? '99+' : compteurTaches.a_traiter}
        </span>
      ) : null}
    </Link>
    );
  };

  return (
    <DetailProvider>
      <div className="shell">
        <a className="skip-link" href="#contenu">Aller au contenu</a>
        <button ref={menuBtn} type="button" className="shell__menu-btn" aria-label="Ouvrir le menu" aria-expanded={sidebarOpen}
          onClick={() => setSidebarOpen(v => !v)}>
          <span /><span /><span />
        </button>

        {sidebarOpen && (
          <button type="button" className="shell__backdrop" aria-label="Fermer"
            onClick={() => { setSidebarOpen(false); menuBtn.current?.focus(); }} />
        )}

        <aside className={`shell__sidebar ${sidebarOpen ? 'shell__sidebar--open' : ''}`}>
          <div className="shell__brand">
            <img
              src="/favicon.png"
              alt=""
              aria-hidden
              style={{ width: 34, height: 34, objectFit: 'contain', borderRadius: 8 }}
            />
            <div>
              <div className="shell__brand-title">{roOnly ? 'Espace Responsable d’équipe' : 'RH-Connect'}</div>
              <div className="shell__brand-sub">
                {roOnly ? 'Gestion d’équipe' : direction ? 'Consultation' : 'Administration'}
              </div>
            </div>
          </div>

          <nav className="shell__nav" aria-label="Navigation principale">
            {menu.map((m, idx) => {
              const titreSection = !roOnly ? SECTIONS_MENU[m.id] : undefined;
              const noeud = m.kind === 'lien' ? (
                lien(m, m.icon)
              ) : (() => {
                const ouvert = !!ouverts[m.id];
                const Ic = m.icon;
                return (
                  <div key={m.id} className={`shell__nav-groupe${ouvert ? ' shell__nav-groupe--ouvert' : ''}`}>
                    <button
                      type="button"
                      className={`shell__nav-groupe-btn${groupeActif === m.id ? ' shell__nav-groupe-btn--actif' : ''}${ouvert ? ' shell__nav-groupe-btn--ouvert' : ''}`}
                      aria-expanded={ouvert}
                      aria-controls={`nav-${m.id}`}
                      onClick={() => setOuverts((o) => ({ [m.id]: !o[m.id] }))}
                    >
                      <Ic className="shell__nav-icon" />
                      <span className="shell__nav-label">{m.label}</span>
                      <span className={`shell__nav-chevron${ouvert ? ' shell__nav-chevron--ouvert' : ''}`} aria-hidden>▸</span>
                      <span className="sr-only">{ouvert ? 'déplié' : 'replié'}</span>
                    </button>
                    <div id={`nav-${m.id}`} className="shell__nav-sous" hidden={!ouvert}>
                      {m.enfants.map((e) => lien(e))}
                    </div>
                  </div>
                );
              })();

              if (!titreSection) return noeud;
              return (
                <div key={`section-${m.id}`} className="shell__nav-section-bloc">
                  <div className={`shell__nav-section${idx === 0 ? ' shell__nav-section--first' : ''}`}>
                    {titreSection}
                  </div>
                  {noeud}
                </div>
              );
            })}
          </nav>

          <div className="shell__sidebar-footer">
            <button
              type="button"
              className={`shell__assistant-btn${assistantOuvert ? ' shell__assistant-btn--active' : ''}`}
              aria-expanded={assistantOuvert}
              aria-label={assistantOuvert ? 'Fermer l’assistant RH' : 'Ouvrir l’assistant RH'}
              onClick={() => {
                setAssistantOuvert((v) => !v);
                setSidebarOpen(false);
              }}
            >
              <span className="shell__assistant-icon" aria-hidden>
                <IconSparkle />
              </span>
              <span className="shell__assistant-label">Assistant RH</span>
              <svg className="shell__assistant-chevron" width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden>
                <path d="M9 18l6-6-6-6" strokeLinecap="round" strokeLinejoin="round" />
              </svg>
            </button>
          </div>
        </aside>

        <div className="shell__main">
          <header className="shell__header">
            <div className="shell__header-left">
              <h1 className="shell__header-title">
                {libelleEntree(actif) ?? (roOnly ? 'Mon équipe' : 'Tableau de bord')}
              </h1>
              <p className="shell__header-sub">
                <span>{roOnly ? 'Espace Responsable d’équipe' : direction ? 'Espace Direction' : 'Espace Ressources Humaines'}</span>
                {dateJour ? <span aria-hidden> · </span> : null}
                {dateJour ? <span>{dateJour}</span> : null}
              </p>
            </div>

            <form className="shell__search-form" role="search" onSubmit={soumettreRecherche}>
              <svg className="shell__search-icon" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.9" aria-hidden>
                <circle cx="11" cy="11" r="8" />
                <path d="M21 21l-4.35-4.35" strokeLinecap="round" />
              </svg>
              <input
                type="search"
                className="shell__search-input"
                placeholder="Rechercher un collaborateur…"
                aria-label="Rechercher un collaborateur"
                value={rechercheRapide}
                onChange={(e) => setRechercheRapide(e.target.value)}
              />
            </form>

            <div className="shell__header-actions">
              {!roOnly ? (
                <button
                  type="button"
                  className="btn btn--primary btn--sm shell__new-note-btn"
                  onClick={() => void naviguerAvecGarde('/app/notes-service?nouvelle=1')}
                >
                  <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" aria-hidden>
                    <path d="M12 5v14M5 12h14" strokeLinecap="round" />
                  </svg>
                  <span>Nouvelle note</span>
                </button>
              ) : null}
              <button
                type="button"
                className="btn btn--ghost btn--sm shell__assistant-topbar-btn"
                aria-label={assistantOuvert ? 'Fermer l’assistant RH' : 'Ouvrir l’assistant RH'}
                aria-expanded={assistantOuvert}
                title="Assistant RH"
                onClick={() => setAssistantOuvert((v) => !v)}
              >
                <IconSparkle />
              </button>
              <NotificationBell />
              <div className="shell__profile" title={profil.nom}>
                <span className="shell__profile-avatar" aria-hidden>{initialesUtilisateur(profil.nom)}</span>
                <span className="shell__profile-info">
                  <span className="shell__profile-name">{profil.nom}</span>
                  <span className="shell__profile-role">{profil.role}</span>
                </span>
              </div>
              <button type="button" className="btn btn--ghost btn--sm shell__logout-btn" onClick={() => void logout()}>
                Déconnexion
              </button>
            </div>
          </header>
          {direction ? (
            <div className="alert alert--info" role="status" style={{ margin: '0 1.25rem', marginTop: 12 }}>
              Consultation uniquement — vous ne pouvez pas modifier les données.
            </div>
          ) : null}
          <main id="contenu" tabIndex={-1} className="shell__content anim-fade-in">
            {parametres.pret && parametres.erreur ? (
              <div className="alert alert--warning" role="alert">
                Certains libellés paramétrés sont indisponibles : des valeurs peuvent s’afficher « Valeur non reconnue ».{' '}
                <button type="button" className="btn btn--secondary btn--sm" onClick={() => void rafraichirParametres()}>Réessayer</button>
              </div>
            ) : null}
            {parametres.pret ? (
              <ErrorBoundary resetKey={location.pathname}>
                <Outlet context={contexteRoute} />
              </ErrorBoundary>
            ) : (
              <div className="loading" role="status" aria-live="polite">
                <span className="spinner" aria-hidden />
                <span>Chargement…</span>
              </div>
            )}
          </main>
        </div>
      </div>
      <ChatbotWidget ouvert={assistantOuvert} onToggle={setAssistantOuvert} />
    </DetailProvider>
  );
}

function IconHome({ className }: { className?: string }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M3 10.5L12 3l9 7.5V21a1 1 0 01-1 1h-5v-6H9v6H4a1 1 0 01-1-1v-10.5z" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconChat({ className }: { className?: string }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M21 12a8 8 0 01-8 8H8l-5 3v-3H5a8 8 0 118-8h8z" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconFile({ className }: { className?: string }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M14 2H6a2 2 0 00-2 2v16a2 2 0 002 2h12a2 2 0 002-2V8l-6-6z" strokeLinecap="round" strokeLinejoin="round" /><path d="M14 2v6h6" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconDoc({ className }: { className?: string }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M9 12h6M9 16h6M7 4h7l5 5v11a2 2 0 01-2 2H7a2 2 0 01-2-2V6a2 2 0 012-2z" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconSchool({ className }: { className?: string }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M22 10L12 5 2 10l10 5 10-5z" strokeLinecap="round" strokeLinejoin="round" /><path d="M6 12.5V17c0 1.5 2.7 3 6 3s6-1.5 6-3v-4.5" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconUsers({ className }: { className?: string }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M17 21v-2a4 4 0 00-4-4H5a4 4 0 00-4 4v2M9 11a4 4 0 100-8 4 4 0 000 8zM23 21v-2a4 4 0 00-3-3.87M16 3.13a4 4 0 010 7.75" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconBuilding({ className }: { className?: string }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M3 21h18M5 21V7l8-4v18M19 21V11l-6-4M9 9v0M9 13v0M9 17v0" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconStar({ className }: { className?: string }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconQr({ className }: { className?: string }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M4 4h6v6H4V4zm10 0h6v6h-6V4zM4 14h6v6H4v-6zm10 2h2v2h-2v-2zm4-2h2v6h-6v-2h2v-2h2v-2zm-4 4h2v2h-2v-2z" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconCheckSquare({ className }: { className?: string }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M9 11l3 3L22 4M21 12v7a2 2 0 01-2 2H5a2 2 0 01-2-2V5a2 2 0 012-2h11" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconWorkflow({ className }: { className?: string }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M6 3v12M18 9a3 3 0 100-6 3 3 0 000 6zM6 21a3 3 0 100-6 3 3 0 000 6zM18 9a9 9 0 01-9 9" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconMegaphone({ className }: { className?: string }) {
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"><path d="M3 11v2a1 1 0 001 1h2l4 5h2l-2-5h3l7 4V6l-7 4H4a1 1 0 00-1 1z" strokeLinecap="round" strokeLinejoin="round" /></svg>;
}
function IconSparkle({ className }: { className?: string }) {
  return (
    <svg className={className} width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75">
      <path d="M12 3l1.9 5.3L19 10.2l-5.1 1.9L12 17.5l-1.9-5.4L5 10.2l5.1-1.9L12 3z" strokeLinecap="round" strokeLinejoin="round" />
      <path d="M19 3v3M20.5 4.5h-3M5 17v2.5M6.25 18.25h-2.5" strokeLinecap="round" />
    </svg>
  );
}
