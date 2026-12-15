import { FormEvent, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { clearToken, getToken, signIn } from '../api/auth';
import { canAccessPortal, homeRouteForToken } from '../auth/jwtRoles';

/** Coordonnée du support RH : valeur de configuration (VITE_SUPPORT_RH_EMAIL), jamais en dur. */
const SUPPORT_RH_EMAIL = (import.meta.env.VITE_SUPPORT_RH_EMAIL as string | undefined)?.trim() || '';

export default function LoginPage() {
  const nav = useNavigate();
  const [user, setUser] = useState('');
  const [pass, setPass] = useState('');
  const [err, setErr] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    document.title = 'Connexion — RH-Évènement';
  }, []);

  useEffect(() => {
    const t = getToken();
    if (t && canAccessPortal(t)) nav(homeRouteForToken(t), { replace: true });
  }, [nav]);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setErr(null);
    setLoading(true);
    try {
      await signIn(user, pass);
      const t = getToken();
      if (!canAccessPortal(t)) {
        clearToken();
        setErr('Accès réservé aux comptes RH, Direction, Admin ou Responsable d’équipe. Utilisez l’application mobile RH Connect.');
        return;
      }
      nav(homeRouteForToken(t), { replace: true });
    } catch (x) {
      setErr(x instanceof Error ? x.message : 'Connexion impossible');
    } finally {
      setLoading(false);
    }
  }

  return (
    <div className="login-page">
      <main className="login-card">
        <div className="login-brand">
          <img
            src="/logo-hrc.png"
            alt="HRConnect"
            style={{ width: 44, height: 44, objectFit: 'contain', borderRadius: 10 }}
          />
          <div>
            <div className="login-brand__name">RH-Évènement</div>
            <div className="login-brand__sub">Espace d’administration</div>
          </div>
        </div>
        <h1>Connexion</h1>
        <p className="lead">Réservé aux comptes RH, Direction, Admin et Responsables d’équipe.</p>
        <form onSubmit={onSubmit}>
          <label htmlFor="login-f1" className="field-label">Identifiant ou courriel</label>
          <input id="login-f1"
            className="field-input"
            value={user}
            onChange={(e) => setUser(e.target.value)}
            autoComplete="username"
            required
          />
          <label htmlFor="login-f2" className="field-label">Mot de passe</label>
          <input id="login-f2"
            className="field-input"
            type="password"
            value={pass}
            onChange={(e) => setPass(e.target.value)}
            autoComplete="current-password"
            required
          />
          {err ? (
            <p className="alert alert--error" role="alert">
              {err}
            </p>
          ) : null}
          <button type="submit" className="btn btn--primary btn--lg" style={{ width: '100%', marginTop: 8 }} disabled={loading} aria-busy={loading}>
            {loading ? 'Connexion…' : 'Se connecter'}
          </button>
        </form>
        <details className="login-forgot" style={{ marginTop: 12 }}>
          <summary>Mot de passe oublié ?</summary>
          <p className="small" style={{ margin: '8px 0 0' }}>
            {SUPPORT_RH_EMAIL ? (
              <>Contactez votre service RH : <a href={`mailto:${SUPPORT_RH_EMAIL}`}>{SUPPORT_RH_EMAIL}</a></>
            ) : (
              'Contactez votre service RH pour réinitialiser votre mot de passe.'
            )}
          </p>
        </details>
        <p className="login-foot">Collaborateurs : utilisez l’application mobile RH Connect.</p>
      </main>
    </div>
  );
}
