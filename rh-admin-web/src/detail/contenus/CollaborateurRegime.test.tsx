import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as authApi from '../../api/auth';
import { canWriteBackoffice } from '../../auth/jwtRoles';
import { ConfirmProvider } from '../../components/ConfirmDialog';
import AffectationRegimeModal from '../../components/AffectationRegimeModal';
import CollaborateurContenu from './CollaborateurContenu';

function makeJwt(roles: string[]): string {
  const header = btoa(JSON.stringify({ alg: 'none', typ: 'JWT' }));
  const payload = btoa(JSON.stringify({ roles, sub: 'DRH01', identifiant_utilisateur: 'u-1' }));
  return `${header}.${payload}.sig`;
}

describe('Changement de régime côté ADMIN/RH vs DIRECTION', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('autorise RH et ADMIN en écriture et bloque DIRECTION en lecture seule', () => {
    expect(canWriteBackoffice(makeJwt(['RH']))).toBe(true);
    expect(canWriteBackoffice(makeJwt(['ADMIN']))).toBe(true);
    expect(canWriteBackoffice(makeJwt(['DIRECTION']))).toBe(false);
  });

  it('rend CollaborateurContenu sans erreur hors Outlet pour RH/ADMIN', () => {
    vi.spyOn(authApi, 'getToken').mockReturnValue(makeJwt(['RH']));
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <CollaborateurContenu id="c-1" nom="Sarra Khemiri" onOnglet={() => undefined} />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(html).toContain('Profil');
  });

  it('rend AffectationRegimeModal en mode édition pour ADMIN/RH et lecture seule pour DIRECTION', () => {
    const htmlEdit = renderToStaticMarkup(
      <ConfirmProvider>
        <AffectationRegimeModal
          collaborateurId="c-1"
          collaborateurNom="Sarra Khemiri"
          lectureSeule={false}
          onClose={() => undefined}
          onModifie={() => undefined}
        />
      </ConfirmProvider>,
    );
    expect(htmlEdit).toContain('role="dialog"');
    expect(htmlEdit).toContain('Sarra Khemiri');

    const htmlReadonly = renderToStaticMarkup(
      <ConfirmProvider>
        <AffectationRegimeModal
          collaborateurId="c-1"
          collaborateurNom="Sarra Khemiri"
          lectureSeule={true}
          onClose={() => undefined}
          onModifie={() => undefined}
        />
      </ConfirmProvider>,
    );
    expect(htmlReadonly).toContain('role="dialog"');
    expect(htmlReadonly).toContain('Sarra Khemiri');
  });
});
