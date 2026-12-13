import { FormEvent, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';

export default function ActiverComptePage() {
  const [searchParams] = useSearchParams();
  const token = searchParams.get('token')?.trim() ?? '';

  const [nouveauMotDePasse, setNouveauMotDePasse] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [err, setErr] = useState<string | null>(null);
  const [active, setActive] = useState(false);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    document.title = 'Activation du compte — RH-Évènement';
  }, []);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setErr(null);

    if (!token) {
      setErr('Lien d’activation invalide ou manquant. Contactez votre service RH.');
      return;
    }
    if (nouveauMotDePasse.length < 8) {
      setErr('Le mot de passe doit contenir au moins 8 caractères.');
      return;
    }
    if (nouveauMotDePasse !== confirmation) {
      setErr('Les deux mots de passe ne correspondent pas.');
      return;
    }

    setLoading(true);
    try {
      const res = await fetch('/api/auth/activer-compte', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify({
          token,
          nouveau_mot_de_passe: nouveauMotDePasse,
        }),
      });
      if (!res.ok) {
        const body = (await res.json().catch(() => ({}))) as { erreur?: string; message?: string };
        throw new Error(
          body.erreur ?? body.message ?? 'Le lien d’activation est invalide ou expiré.',
        );
      }
      setActive(true);
    } catch (x) {
      setErr(x instanceof Error ? x.message : 'Activation impossible pour le moment.');
    } finally {
      setLoading(false);
    }
  }

  return (
    <div className="login-page">
      <main className="login-card">
        <div className="login-brand">
          <div className="shell__logo" aria-hidden />
          <div>
            <div className="login-brand__name">RH-Évènement</div>
            <div className="login-brand__sub">Activation de compte</div>
          </div>
        </div>

        <h1>Activation du compte</h1>

        {active ? (
          <div>
            <p className="alert alert--success" role="status">
              Votre compte est désormais actif. Vous pouvez vous connecter avec votre nouveau mot de
              passe.
            </p>
            <Link
              to="/login"
              className="btn btn--primary btn--lg"
              style={{ width: '100%', marginTop: 12, textAlign: 'center', display: 'block' }}
            >
              Se connecter
            </Link>
          </div>
        ) : !token ? (
          <div>
            <p className="alert alert--error" role="alert">
              Lien d’activation invalide ou manquant. Contactez votre service RH pour recevoir une
              nouvelle invitation.
            </p>
            <p className="login-foot">
              <Link to="/login">Retour à la connexion</Link>
            </p>
          </div>
        ) : (
          <>
            <p className="lead">
              Choisissez un mot de passe (8 caractères minimum) pour activer votre accès.
            </p>
            <form onSubmit={onSubmit}>
              <label htmlFor="activer-mdp" className="field-label">
                Nouveau mot de passe
              </label>
              <input
                id="activer-mdp"
                className="field-input"
                type="password"
                value={nouveauMotDePasse}
                onChange={(e) => setNouveauMotDePasse(e.target.value)}
                autoComplete="new-password"
                minLength={8}
                required
              />

              <label htmlFor="activer-confirmation" className="field-label">
                Confirmation
              </label>
              <input
                id="activer-confirmation"
                className="field-input"
                type="password"
                value={confirmation}
                onChange={(e) => setConfirmation(e.target.value)}
                autoComplete="new-password"
                minLength={8}
                required
              />

              {err ? (
                <p className="alert alert--error" role="alert">
                  {err}
                </p>
              ) : null}

              <button
                type="submit"
                className="btn btn--primary btn--lg"
                style={{ width: '100%', marginTop: 8 }}
                disabled={loading}
                aria-busy={loading}
              >
                {loading ? 'Activation…' : 'Activer mon compte'}
              </button>
            </form>
            <p className="login-foot">
              <Link to="/login">Retour à la connexion</Link>
            </p>
          </>
        )}
      </main>
    </div>
  );
}
