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

describe('jwtRoles — Portail Web RO (D-P34)', () => {
  it('identifie isRoWeb, canAccessPortal et homeRouteForToken pour RO et RESPONSABLE', () => {
    const tRo = fauxJwt(['USER', 'RO']);
    expect(isRoWeb(tRo)).toBe(true);
    expect(canAccessPortal(tRo)).toBe(true);
    expect(canAccessBackoffice(tRo)).toBe(false);
    expect(homeRouteForToken(tRo)).toBe('/app/equipe');

    const tResp = fauxJwt(['RESPONSABLE']);
    expect(isRoWeb(tResp)).toBe(true);
    expect(canAccessPortal(tResp)).toBe(true);
    expect(homeRouteForToken(tResp)).toBe('/app/equipe');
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

describe('AppShell & Routes Portail Web RO (D-P34)', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('affiche les 8 entrées RO regroupées dans AppShell et aucune entrée back-office', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RO'])));
    vi.spyOn(parametresStore, 'useParametres').mockReturnValue({
      pret: true,
      erreur: false,
      version: 1,
      referentiels: {},
    });

    expect(MENU_RO).toHaveLength(5);
    expect(entreeActive('/app/notes-service', '')).toBe('notes-service');
    expect(entreeActive('/app/equipe', '')).toBe('equipe-liste');
    expect(entreeActive('/app/equipe/123', '')).toBe('equipe-liste');
    expect(entreeActive('/app/equipe/pointages', '')).toBe('equipe-pointages');
    expect(entreeActive('/app/equipe/temps-travail', '')).toBe('equipe-temps-travail');
    expect(entreeActive('/app/equipe/regimes', '')).toBe('equipe-regimes');
    expect(entreeActive('/app/equipe/demandes', '')).toBe('equipe-demandes');
    expect(entreeActive('/app/equipe/evaluations', '')).toBe('equipe-evaluations');
    expect(entreeActive('/app/equipe/evaluations/456', '')).toBe('equipe-evaluations');
    expect(entreeActive('/app/taches', '')).toBe('taches');
    expect(entreeActive('/app/workflows/delegations', '')).toBe('workflows-delegations');

    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/equipe']}>
        <ConfirmProvider>
          <AppShell />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(html).toContain('Espace Responsable d’équipe');
    expect(html).toContain('Mon équipe');
    expect(html).toContain('Pointages &amp; Heures sup');
    expect(html).toContain('Temps de travail &amp; Export');
    expect(html).toContain('Régimes d’équipe');
    expect(html).toContain('Demandes &amp; À valider');
    expect(html).toContain('Tâches workflow');
    expect(html).toContain('Délégations');
    expect(html).toContain('Évaluations');

    expect(html).not.toContain('Paramétrage');
    expect(html).not.toContain('Fiches collaborateurs');
    expect(html).not.toContain('Plaintes');
    expect(html).not.toContain('Documents administratifs');
    expect(html).not.toContain('Workflows en cours');
  });

  it('ouvre /app/taches et /app/workflows/delegations aux comptes RO et RESPONSABLE', () => {
    for (const role of ['RO', 'RESPONSABLE']) {
      vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt([role])));
      vi.spyOn(parametresStore, 'useParametres').mockReturnValue({
        pret: true,
        erreur: false,
        version: 1,
        referentiels: {},
      });

      for (const path of ['/app/taches', '/app/workflows/delegations']) {
        const html = renderToStaticMarkup(
          <MemoryRouter initialEntries={[path]}>
            <ConfirmProvider>
              <App />
            </ConfirmProvider>
          </MemoryRouter>,
        );
        expect(html).not.toContain('Accès refusé');
      }
    }
  });

  it('bloque l’accès aux routes back-office pour un RO avec lien /app/equipe', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RO'])));
    vi.spyOn(parametresStore, 'useParametres').mockReturnValue({
      pret: true,
      erreur: false,
      version: 1,
      referentiels: {},
    });

    for (const path of [
      '/app/parametres',
      '/app/collaborateurs',
      '/app/plaintes',
      '/app/documents-administratifs',
      '/app/workflows/instances',
      '/app/evaluations/alertes-ecart/1',
    ]) {
      const html = renderToStaticMarkup(
        <MemoryRouter initialEntries={[path]}>
          <ConfirmProvider>
            <App />
          </ConfirmProvider>
        </MemoryRouter>,
      );
      expect(html).toContain('Accès refusé');
      expect(html).toContain('Retour à mon équipe');
      expect(html).toContain('/app/equipe');
    }
  });

  it('redirige /app/accueil vers /app/equipe pour un compte RO', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RO'])));
    vi.spyOn(parametresStore, 'useParametres').mockReturnValue({
      pret: true,
      erreur: false,
      version: 1,
      referentiels: {},
    });

    const el = HomeOrRoRedirect();
    expect((el.props as { to?: string; replace?: boolean }).to).toBe('/app/equipe');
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

  it('bloque l’accès à /app/equipe et /app/taches pour un compte USER seul', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['USER'])));

    for (const path of ['/app/equipe', '/app/taches']) {
      const html = renderToStaticMarkup(
        <MemoryRouter initialEntries={[path]}>
          <ConfirmProvider>
            <App />
          </ConfirmProvider>
        </MemoryRouter>,
      );
      expect(html).toContain('Accès refusé');
      expect(html).toContain('RH Connect');
      expect(html).toContain('Se déconnecter');
    }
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
