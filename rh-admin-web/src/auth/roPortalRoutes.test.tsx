import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  canAccessBackoffice,
  canAccessPortal,
  homeRouteForToken,
  isRoWeb,
} from './jwtRoles';
import App, { HomeOrRoRedirect } from '../App';
import { ConfirmProvider } from '../components/ConfirmDialog';
import AppShell, { entreeActive, MENU_RO } from '../layout/AppShell';
import * as parametresStore from '../utils/parametresStore';

function fauxJwt(roles: string[]): string {
  const entete = Buffer.from(JSON.stringify({ alg: 'none', typ: 'JWT' })).toString('base64url');
  const charge = Buffer.from(
    JSON.stringify({ sub: 'u1', identifiant_utilisateur: 'user-1', roles }),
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

describe('jwtRoles — Portail Web RO (D-P33)', () => {
  it('identifie isRoWeb, canAccessPortal et homeRouteForToken pour RO et RESPONSABLE', () => {
    const tRo = fauxJwt(['USER', 'RO']);
    expect(isRoWeb(tRo)).toBe(true);
    expect(canAccessPortal(tRo)).toBe(true);
    expect(canAccessBackoffice(tRo)).toBe(false);
    expect(homeRouteForToken(tRo)).toBe('/app/equipe/temps-travail');

    const tResp = fauxJwt(['RESPONSABLE']);
    expect(isRoWeb(tResp)).toBe(true);
    expect(canAccessPortal(tResp)).toBe(true);
    expect(homeRouteForToken(tResp)).toBe('/app/equipe/temps-travail');
  });

  it('maintient le Back-Office complet si le compte cumule RH/DIRECTION/ADMIN et RO', () => {
    const tCumul = fauxJwt(['RO', 'RH']);
    expect(isRoWeb(tCumul)).toBe(false);
    expect(canAccessPortal(tCumul)).toBe(true);
    expect(canAccessBackoffice(tCumul)).toBe(true);
    expect(homeRouteForToken(tCumul)).toBe('/app/accueil');

    const tDir = fauxJwt(['DIRECTION', 'RO']);
    expect(isRoWeb(tDir)).toBe(false);
    expect(homeRouteForToken(tDir)).toBe('/app/accueil');
  });

  it('refuse le portail aux comptes USER seuls', () => {
    const tUser = fauxJwt(['USER']);
    expect(isRoWeb(tUser)).toBe(false);
    expect(canAccessPortal(tUser)).toBe(false);
    expect(canAccessBackoffice(tUser)).toBe(false);
  });
});

describe('AppShell & Routes Portail Web RO', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('affiche uniquement les 2 entrées RO dans AppShell pour un compte RO', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RO'])));
    vi.spyOn(parametresStore, 'useParametres').mockReturnValue({
      pret: true,
      erreur: false,
      version: 1,
      referentiels: {},
    });
    expect(MENU_RO).toHaveLength(2);
    expect(entreeActive('/app/equipe/temps-travail', '')).toBe('equipe-temps-travail');
    expect(entreeActive('/app/equipe/regimes', '')).toBe('equipe-regimes');

    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/equipe/temps-travail']}>
        <ConfirmProvider>
          <AppShell />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(html).toContain('Espace Responsable d’équipe');
    expect(html).toContain('Gestion d’équipe');
    expect(html).toContain('Temps de travail &amp; Export');
    expect(html).toContain('Régimes de mon équipe');
    expect(html).not.toContain('Paramétrage');
    expect(html).not.toContain('Fiches collaborateurs');
    expect(html).not.toContain('Plaintes');
  });

  it('bloque l’accès aux routes back-office pour un RO avec bouton Retour à mon équipe', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RO'])));
    vi.spyOn(parametresStore, 'useParametres').mockReturnValue({
      pret: true,
      erreur: false,
      version: 1,
      referentiels: {},
    });

    for (const path of ['/app/parametres', '/app/collaborateurs', '/app/plaintes']) {
      const html = renderToStaticMarkup(
        <MemoryRouter initialEntries={[path]}>
          <ConfirmProvider>
            <App />
          </ConfirmProvider>
        </MemoryRouter>,
      );
      expect(html).toContain('Accès refusé');
      expect(html).toContain('Retour à mon équipe');
      expect(html).toContain('/app/equipe/temps-travail');
    }
  });

  it('redirige /app/accueil vers /app/equipe/temps-travail pour un compte RO', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RO'])));
    vi.spyOn(parametresStore, 'useParametres').mockReturnValue({
      pret: true,
      erreur: false,
      version: 1,
      referentiels: {},
    });

    const el = HomeOrRoRedirect();
    expect((el.props as { to?: string; replace?: boolean }).to).toBe('/app/equipe/temps-travail');
    expect((el.props as { to?: string; replace?: boolean }).replace).toBe(true);

    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/accueil']}>
        <ConfirmProvider>
          <App />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(html).toContain('Espace Responsable d’équipe');
    expect(html).not.toContain('Accès refusé');
  });

  it('bloque l’accès au portail pour un compte USER seul', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['USER'])));

    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/equipe/temps-travail']}>
        <ConfirmProvider>
          <App />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(html).toContain('Accès refusé');
    expect(html).toContain('RH Connect');
    expect(html).toContain('Se déconnecter');
  });

  it('laisse les routes back-office accessibles aux comptes RH et DIRECTION', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RH'])));
    vi.spyOn(parametresStore, 'useParametres').mockReturnValue({
      pret: true,
      erreur: false,
      version: 1,
      referentiels: {},
    });
    const htmlRh = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/parametres']}>
        <ConfirmProvider>
          <App />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlRh).toContain('Espace Ressources Humaines');
    expect(htmlRh).not.toContain('Accès refusé');

    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['DIRECTION'])));
    const htmlDir = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/accueil']}>
        <ConfirmProvider>
          <App />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlDir).toContain('Espace Direction');
    expect(htmlDir).toContain('Consultation uniquement');
    expect(htmlDir).not.toContain('Accès refusé');
  });
});
