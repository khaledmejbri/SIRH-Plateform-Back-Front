import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ConfirmProvider } from '../components/ConfirmDialog';
import BarreFiltres from '../components/BarreFiltres';
import HomePage from '../pages/HomePage';
import AppShell, { entreeActive, MENU, MENU_RO } from './AppShell';
import * as parametresStore from '../utils/parametresStore';

function fauxJwt(roles: string[], extra: Record<string, unknown> = {}): string {
  const entete = Buffer.from(JSON.stringify({ alg: 'none', typ: 'JWT' })).toString('base64url');
  const charge = Buffer.from(
    JSON.stringify({ sub: 'admin.rh', identifiant_utilisateur: 'user-1', roles, ...extra }),
  ).toString('base64url');
  return `${entete}.${charge}.sig`;
}

function storeAvecToken(token: string) {
  return {
    getItem: (k: string) => (k === 'rh_admin_access_token' ? token : null),
    setItem: () => undefined,
    removeItem: () => undefined,
  };
}

describe('Refonte UI/UX RH-Connect — Shell, Tableau de bord & Filtres', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('AppShell RH affiche les sections visuelles, la recherche, + Nouvelle note, le profil et Assistant RH dans le footer sans FAB', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RH'], { nom_complet: 'Amira Ben Ali' })));
    vi.spyOn(parametresStore, 'useParametres').mockReturnValue({
      pret: true,
      erreur: false,
      version: 1,
      referentiels: {},
    });

    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/accueil']}>
        <ConfirmProvider>
          <AppShell />
        </ConfirmProvider>
      </MemoryRouter>,
    );

    expect(html).toContain('Quotidien');
    expect(html).toContain('Gestion RH');
    expect(html).toContain('Administration');
    expect(html).toContain('shell__sidebar-footer');
    expect(html).toContain('shell__assistant-btn');
    expect(html).toContain('Assistant RH');
    expect(html).not.toContain('chatbot-fab');
    expect(html).toContain('Rechercher un collaborateur…');
    expect(html).toContain('Nouvelle note');
    expect(html).toContain('Amira Ben Ali');
    expect(html).toContain('Administration RH');
    expect(html).toContain('Déconnexion');

    expect(MENU.length).toBeGreaterThan(5);
    expect(MENU_RO).toHaveLength(5);
    expect(entreeActive('/app/accueil', '')).toBe('accueil');
  });

  it('AppShell RO masque les sections back-office et le bouton Nouvelle note, et garde Assistant RH dans le footer', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RO'])));
    vi.spyOn(parametresStore, 'useParametres').mockReturnValue({
      pret: true,
      erreur: false,
      version: 1,
      referentiels: {},
    });

    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/equipe']}>
        <ConfirmProvider>
          <AppShell />
        </ConfirmProvider>
      </MemoryRouter>,
    );

    expect(html).not.toContain('shell__nav-section');
    expect(html).not.toContain('Nouvelle note');
    expect(html).toContain('shell__assistant-btn');
    expect(html).not.toContain('chatbot-fab');
  });

  it('HomePage respecte D-N01.a (Plaintes visibles pour RH, masquées pour DIRECTION) et affiche les 3 rangées Bento', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RH'])));
    const htmlRh = renderToStaticMarkup(
      <MemoryRouter>
        <HomePage />
      </MemoryRouter>,
    );
    expect(htmlRh).toContain('Plaintes ouvertes');
    expect(htmlRh).toContain('Demandes à décider');
    expect(htmlRh).toContain('Documents en file');
    expect(htmlRh).toContain('Collaborateurs actifs');
    expect(htmlRh).toContain('À traiter en priorité');
    expect(htmlRh).toContain('Dernières demandes en attente');
    expect(htmlRh).toContain('Toutes');
    expect(htmlRh).toContain('Congés');
    expect(htmlRh).toContain('Sorties');
    expect(htmlRh).toContain('Missions');
    expect(htmlRh).toContain('Voir tout →');

    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['DIRECTION'])));
    const htmlDir = renderToStaticMarkup(
      <MemoryRouter>
        <HomePage />
      </MemoryRouter>,
    );
    expect(htmlDir).not.toContain('Plaintes ouvertes');
    expect(htmlDir).toContain('Demandes à décider');
  });

  it('BarreFiltres rend la barre moderne avec compteur et bouton Réinitialiser dans le pied', () => {
    const html = renderToStaticMarkup(
      <BarreFiltres
        id="test"
        recherche="wael"
        onRecherche={() => undefined}
        nbResultats={3}
        nbTotal={10}
        nbActifs={1}
        onReinitialiser={() => undefined}
      />,
    );
    expect(html).toContain('barre-filtres__pied');
    expect(html).toContain('3 résultats sur 10');
    expect(html).toContain('Réinitialiser');
  });
});
