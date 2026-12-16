import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import ChatbotWidget, { estRouteWebInterne } from '../components/ChatbotWidget';
import { ConfirmProvider } from '../components/ConfirmDialog';
import { routeNotificationEngagement, routeNotificationRo } from '../layout/NotificationBell';
import NotesServicePage, { peutGererNote, peutSupprimerCommentaire } from './NotesServicePage';

function fauxJwt(roles: string[], identifiant_utilisateur = 'user-1'): string {
  const entete = Buffer.from(JSON.stringify({ alg: 'none', typ: 'JWT' })).toString('base64url');
  const charge = Buffer.from(
    JSON.stringify({ sub: identifiant_utilisateur, identifiant_utilisateur, roles }),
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

describe('Notes de service (M03) & Chatbot (M11) — RBAC, routage et rendu', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('RBAC A4 : RH et ADMIN gèrent toutes les notes ; DIRECTION uniquement les siennes', () => {
    const tokenRh = fauxJwt(['RH'], 'rh-1');
    const tokenAdmin = fauxJwt(['ADMIN'], 'adm-1');
    const tokenDir = fauxJwt(['DIRECTION'], 'dir-1');
    const tokenRo = fauxJwt(['RO'], 'ro-1');

    expect(peutGererNote({ auteurCompteId: 'autre' }, 'rh-1', tokenRh)).toBe(true);
    expect(peutGererNote({ auteurCompteId: 'autre' }, 'adm-1', tokenAdmin)).toBe(true);

    // DIRECTION : oui sur ses propres notes, non sur celles des autres
    expect(peutGererNote({ auteurCompteId: 'dir-1' }, 'dir-1', tokenDir)).toBe(true);
    expect(peutGererNote({ auteurCompteId: 'rh-1' }, 'dir-1', tokenDir)).toBe(false);

    // RO : jamais
    expect(peutGererNote({ auteurCompteId: 'ro-1' }, 'ro-1', tokenRo)).toBe(false);
  });

  it('modération commentaires : auteur ou RH/ADMIN uniquement', () => {
    const tokenRh = fauxJwt(['RH'], 'rh-1');
    const tokenDir = fauxJwt(['DIRECTION'], 'dir-1');

    expect(peutSupprimerCommentaire({ auteurCompteId: 'collab-1' }, 'rh-1', tokenRh)).toBe(true);
    expect(peutSupprimerCommentaire({ auteurCompteId: 'dir-1' }, 'dir-1', tokenDir)).toBe(true);
    expect(peutSupprimerCommentaire({ auteurCompteId: 'collab-1' }, 'dir-1', tokenDir)).toBe(false);
  });

  it('notifications NOTE_SERVICE_PUBLIEE et NOTE_SERVICE_COMMENTAIRE redirigent vers /app/notes-service', () => {
    expect(
      routeNotificationEngagement({
        evenement: 'NOTE_SERVICE_PUBLIEE',
        objet_type: 'NOTE_SERVICE',
        objet_id: 'note-42',
        contenu: null,
      }),
    ).toBe('/app/notes-service?noteId=note-42');

    expect(
      routeNotificationRo({
        evenement: 'NOTE_SERVICE_COMMENTAIRE',
        objet_type: null,
        objet_id: null,
        contenu: null,
      }),
    ).toBe('/app/notes-service');
  });

  it('NotesServicePage se rend avec onglet Gestion pour RH et DIRECTION, sans Gestion pour RO', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['DIRECTION'], 'dir-1')));
    const htmlDir = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <NotesServicePage />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlDir).toContain('Notes de service');
    expect(htmlDir).toContain('Nouvelle note');
    expect(htmlDir).toContain('Mes notes &amp; brouillons');

    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RO'], 'ro-1')));
    const htmlRo = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <NotesServicePage />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlRo).toContain('Notes de service');
    expect(htmlRo).not.toContain('Nouvelle note');
  });

  it('ChatbotWidget rend le bouton flottant et valide les routes internes /app/*', () => {
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <ChatbotWidget />
      </MemoryRouter>,
    );
    expect(html).toContain('Assistant RH');
    expect(estRouteWebInterne('/app/conges/soldes')).toBe(true);
    expect(estRouteWebInterne('https://evil.example.com')).toBe(false);
    expect(estRouteWebInterne(null)).toBe(false);
  });
});
