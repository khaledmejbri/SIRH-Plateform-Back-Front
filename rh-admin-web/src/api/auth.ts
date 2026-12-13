const TOKEN_KEY = 'rh_admin_access_token';
const REFRESH_TOKEN_KEY = 'rh_admin_refresh_token';

interface AuthTokenResponse {
  jeton_acces?: string;
  access_token?: string;
  accessToken?: string;
  refresh_token?: string;
  refreshToken?: string;
  jeton_rafraichissement?: string;
}

function extraireJetons(data: AuthTokenResponse): { access: string | null; refresh: string | null } {
  return {
    access: data.jeton_acces ?? data.access_token ?? data.accessToken ?? null,
    refresh: data.refresh_token ?? data.refreshToken ?? data.jeton_rafraichissement ?? null,
  };
}

export function getToken(): string | null {
  return sessionStorage.getItem(TOKEN_KEY);
}

export function setToken(token: string): void {
  sessionStorage.setItem(TOKEN_KEY, token);
}

export function getRefreshToken(): string | null {
  return sessionStorage.getItem(REFRESH_TOKEN_KEY);
}

export function setRefreshToken(token: string): void {
  sessionStorage.setItem(REFRESH_TOKEN_KEY, token);
}

export function clearToken(): void {
  sessionStorage.removeItem(TOKEN_KEY);
  sessionStorage.removeItem(REFRESH_TOKEN_KEY);
}

export async function signOut(): Promise<void> {
  const refreshToken = getRefreshToken();
  clearToken();
  if (!refreshToken) return;
  await fetch('/api/auth/logout', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify({ refresh_token: refreshToken }),
  }).catch(() => undefined);
}

export async function signIn(nomUtilisateur: string, motDePasse: string): Promise<void> {
  const res = await fetch('/api/auth/signin', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify({
      nom_utilisateur: nomUtilisateur.trim(),
      mot_de_passe: motDePasse,
    }),
  });
  if (!res.ok) {
    const err = (await res.json().catch(() => ({}))) as { erreur?: string; message?: string };
    throw new Error(err.erreur ?? err.message ?? res.statusText);
  }
  const data = (await res.json()) as AuthTokenResponse;
  const { access, refresh } = extraireJetons(data);
  if (!access) throw new Error('Réponse sans jeton');
  setToken(access);
  if (refresh) setRefreshToken(refresh);
}

let refreshInFlight: Promise<string | null> | null = null;

async function refreshAccessToken(): Promise<string | null> {
  if (refreshInFlight) return refreshInFlight;
  const refreshToken = getRefreshToken();
  if (!refreshToken) return null;

  refreshInFlight = (async () => {
    try {
      const res = await fetch('/api/auth/refresh', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify({ refresh_token: refreshToken }),
      });
      if (!res.ok) {
        clearToken();
        return null;
      }
      const data = (await res.json()) as AuthTokenResponse;
      const { access, refresh } = extraireJetons(data);
      if (!access) {
        clearToken();
        return null;
      }
      setToken(access);
      if (refresh) setRefreshToken(refresh);
      return access;
    } catch {
      clearToken();
      return null;
    } finally {
      refreshInFlight = null;
    }
  })();

  return refreshInFlight;
}

export async function apiFetch(path: string, init: RequestInit = {}): Promise<Response> {
  const token = getToken();
  const headers = new Headers(init.headers);
  if (!headers.has('Accept')) headers.set('Accept', 'application/json');
  if (token) headers.set('Authorization', `Bearer ${token}`);
  const res = await fetch(path, { ...init, headers });

  if (res.status !== 401 || path.startsWith('/api/auth/') || !getRefreshToken()) {
    return res;
  }

  const newToken = await refreshAccessToken();
  if (!newToken) {
    return res;
  }

  const retryHeaders = new Headers(init.headers);
  if (!retryHeaders.has('Accept')) retryHeaders.set('Accept', 'application/json');
  retryHeaders.set('Authorization', `Bearer ${newToken}`);
  return fetch(path, { ...init, headers: retryHeaders });
}
