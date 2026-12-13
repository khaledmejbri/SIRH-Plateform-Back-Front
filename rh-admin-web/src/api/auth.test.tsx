import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import App from '../App';
import ActiverComptePage from '../pages/ActiverComptePage';
import {
  apiFetch,
  clearToken,
  getRefreshToken,
  getToken,
  setRefreshToken,
  setToken,
  signIn,
  signOut,
} from './auth';

function creerSessionStorageMock() {
  const store = new Map<string, string>();
  return {
    getItem: (k: string) => store.get(k) ?? null,
    setItem: (k: string, v: string) => {
      store.set(k, v);
    },
    removeItem: (k: string) => {
      store.delete(k);
    },
    clear: () => {
      store.clear();
    },
  };
}

class HeadersMock {
  private map = new Map<string, string>();

  constructor(init?: HeadersInit) {
    if (!init) return;
    if (init instanceof HeadersMock) {
      init.map.forEach((v, k) => this.map.set(k, v));
    } else if (Array.isArray(init)) {
      init.forEach(([k, v]) => this.map.set(k.toLowerCase(), v));
    } else {
      Object.entries(init).forEach(([k, v]) => this.map.set(k.toLowerCase(), v));
    }
  }

  has(name: string): boolean {
    return this.map.has(name.toLowerCase());
  }

  get(name: string): string | null {
    return this.map.get(name.toLowerCase()) ?? null;
  }

  set(name: string, value: string): void {
    this.map.set(name.toLowerCase(), value);
  }
}

function mockResponse(status: number, body: unknown = null): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    statusText: status === 401 ? 'Unauthorized' : 'OK',
    json: async () => body,
  } as unknown as Response;
}

describe('auth.ts — SIRH-SEC-008 (refresh token)', () => {
  beforeEach(() => {
    vi.stubGlobal('sessionStorage', creerSessionStorageMock());
    vi.stubGlobal('Headers', HeadersMock);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('signIn stocke access_token et refresh_token dans sessionStorage', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(
      mockResponse(200, {
        access_token: 'acc-1',
        refresh_token: 'ref-1',
      }),
    );
    vi.stubGlobal('fetch', fetchMock);

    await signIn('rh01', 'secret123');

    expect(getToken()).toBe('acc-1');
    expect(getRefreshToken()).toBe('ref-1');
    expect(sessionStorage.getItem('rh_admin_access_token')).toBe('acc-1');
    expect(sessionStorage.getItem('rh_admin_refresh_token')).toBe('ref-1');
  });

  it('clearToken supprime les deux jetons et signOut révoque le refresh_token', async () => {
    setToken('acc-1');
    setRefreshToken('ref-1');
    clearToken();
    expect(getToken()).toBeNull();
    expect(getRefreshToken()).toBeNull();

    setToken('acc-2');
    setRefreshToken('ref-2');
    const fetchMock = vi.fn().mockResolvedValueOnce(mockResponse(204));
    vi.stubGlobal('fetch', fetchMock);

    await signOut();

    expect(getToken()).toBeNull();
    expect(getRefreshToken()).toBeNull();
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/auth/logout',
      expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({ refresh_token: 'ref-2' }),
      }),
    );
  });

  it('apiFetch rafraîchit le jeton sur 401 et rejoue la requête une fois', async () => {
    setToken('expired-acc');
    setRefreshToken('valid-ref');

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(mockResponse(401))
      .mockResolvedValueOnce(
        mockResponse(200, {
          access_token: 'new-acc',
          refresh_token: 'new-ref',
        }),
      )
      .mockResolvedValueOnce(mockResponse(200, { ok: true }));
    vi.stubGlobal('fetch', fetchMock);

    const res = await apiFetch('/api/referentiel/v1/collaborateurs');

    expect(res.status).toBe(200);
    expect(getToken()).toBe('new-acc');
    expect(getRefreshToken()).toBe('new-ref');
    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(fetchMock.mock.calls[1][0]).toBe('/api/auth/refresh');
    const retryInit = fetchMock.mock.calls[2][1] as RequestInit;
    const retryHeaders = retryInit.headers as unknown as HeadersMock;
    expect(retryHeaders.get('Authorization')).toBe('Bearer new-acc');
  });

  it('apiFetch déduplique les appels simultanés à /api/auth/refresh', async () => {
    setToken('expired-acc');
    setRefreshToken('valid-ref');

    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url === '/api/auth/refresh') {
        return mockResponse(200, { access_token: 'fresh-acc', refresh_token: 'fresh-ref' });
      }
      if (getToken() === 'expired-acc') {
        return mockResponse(401);
      }
      return mockResponse(200, { ok: true });
    });
    vi.stubGlobal('fetch', fetchMock);

    const [r1, r2] = await Promise.all([
      apiFetch('/api/referentiel/v1/a'),
      apiFetch('/api/referentiel/v1/b'),
    ]);

    expect(r1.status).toBe(200);
    expect(r2.status).toBe(200);
    const refreshCalls = fetchMock.mock.calls.filter(([u]) => u === '/api/auth/refresh');
    expect(refreshCalls).toHaveLength(1);
  });

  it('apiFetch efface les jetons si /api/auth/refresh échoue', async () => {
    setToken('expired-acc');
    setRefreshToken('bad-ref');

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(mockResponse(401))
      .mockResolvedValueOnce(mockResponse(401));
    vi.stubGlobal('fetch', fetchMock);

    const res = await apiFetch('/api/referentiel/v1/collaborateurs');

    expect(res.status).toBe(401);
    expect(getToken()).toBeNull();
    expect(getRefreshToken()).toBeNull();
  });

  it('apiFetch ne tente pas de refresh sur /api/auth/*', async () => {
    setToken('expired-acc');
    setRefreshToken('valid-ref');

    const fetchMock = vi.fn().mockResolvedValueOnce(mockResponse(401));
    vi.stubGlobal('fetch', fetchMock);

    const res = await apiFetch('/api/auth/signin', { method: 'POST' });

    expect(res.status).toBe(401);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(getToken()).toBe('expired-acc');
  });
});

describe('ActiverComptePage — SIRH-SEC-003', () => {
  beforeEach(() => {
    vi.stubGlobal('sessionStorage', creerSessionStorageMock());
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('affiche le formulaire français quand un token est présent dans l’URL', () => {
    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/activer-compte?token=tok-123']}>
        <ActiverComptePage />
      </MemoryRouter>,
    );
    expect(html).toContain('Activation du compte');
    expect(html).toContain('Nouveau mot de passe');
    expect(html).toContain('Confirmation');
    expect(html).toContain('Activer mon compte');
  });

  it('affiche un message d’erreur clair quand le token est absent', () => {
    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/activer-compte']}>
        <ActiverComptePage />
      </MemoryRouter>,
    );
    expect(html).toContain('Lien d’activation invalide ou manquant');
    expect(html).toContain('Retour à la connexion');
  });

  it('enregistre /activer-compte comme route publique dans App', () => {
    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/activer-compte?token=tok-pub']}>
        <App />
      </MemoryRouter>,
    );
    expect(html).toContain('Activation du compte');
    expect(html).toContain('Activer mon compte');
  });
});
