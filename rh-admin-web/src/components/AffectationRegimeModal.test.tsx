import { renderToStaticMarkup } from 'react-dom/server';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as authModule from '../api/auth';
import {
  getHistoriqueRegimeCollaborateur,
  type AffectationRegimeItem,
  type HistoriqueRegimeCollaborateurResponse,
} from '../api/regimesApi';
import AffectationRegimeModal, { enregistrerEtRechargerAffectation } from './AffectationRegimeModal';
import { ConfirmProvider } from './ConfirmDialog';

const AFFECTATION_CREEE: AffectationRegimeItem = {
  id: 'aff-1',
  collaborateur_id: 'col-1',
  regime_id: 'reg-55',
  regime_code: 'REGIME_55H',
  regime_libelle: 'Régime 55 h / semaine',
  mode_calcul: 'HEBDOMADAIRE',
  heures_hebdomadaires: 55,
  forfait_jours_mensuel: null,
  date_debut: '2026-12-10',
  date_fin: '2026-12-16',
  motif: 'Remplacement gardien',
  cree_le: '2026-12-08T15:00:00Z',
  cree_par_nom: 'Responsable Équipe 1',
  cree_par_role: 'RO',
  modifiable_par_appelant: true,
};

const HISTORIQUE_RECHARGE: HistoriqueRegimeCollaborateurResponse = {
  collaborateur_id: 'col-1',
  collaborateur_nom: 'Taoufik HASSINE',
  collaborateur_matricule: '1424',
  regime_actuel: {
    id: 'reg-55',
    code: 'REGIME_55H',
    libelle: 'Régime 55 h / semaine',
    mode_calcul: 'HEBDOMADAIRE',
    heures_hebdomadaires: 55,
    forfait_jours_mensuel: null,
  },
  est_regime_defaut: false,
  affectations: [AFFECTATION_CREEE],
};

describe('AffectationRegimeModal — soumission & contrat API (ANO-01)', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('rend la modale accessible sans erreur', () => {
    const html = renderToStaticMarkup(
      <ConfirmProvider>
        <AffectationRegimeModal
          collaborateurId="col-1"
          collaborateurNom="Taoufik HASSINE"
          onClose={() => undefined}
          onModifie={() => undefined}
        />
      </ConfirmProvider>,
    );
    expect(html).toContain('role="dialog"');
    expect(html).toContain('Taoufik HASSINE');
  });

  it('gère le retour AffectationRegimeItem du POST puis recharge GET historique sans écraser l’état', async () => {
    const spyFetch = vi
      .spyOn(authModule, 'apiFetch')
      .mockResolvedValueOnce({
        ok: true,
        status: 201,
        text: () => Promise.resolve(JSON.stringify(AFFECTATION_CREEE)),
      } as unknown as Response)
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        text: () => Promise.resolve(JSON.stringify(HISTORIQUE_RECHARGE)),
      } as unknown as Response);

    let etatHistorique: HistoriqueRegimeCollaborateurResponse | null = null;
    const onModifie = vi.fn();

    const creee = await enregistrerEtRechargerAffectation(
      'col-1',
      {
        regime_id: 'reg-55',
        date_debut: '2026-12-10',
        date_fin: '2026-12-16',
        retour_regime_precedent: true,
        motif: 'Remplacement gardien',
      },
      async () => {
        etatHistorique = await getHistoriqueRegimeCollaborateur('col-1');
      },
      onModifie,
    );

    expect(creee.id).toBe('aff-1');
    expect(spyFetch).toHaveBeenCalledTimes(2);
    expect(spyFetch.mock.calls[0][0]).toBe('/api/rh/v1/presence/collaborateurs/col-1/regimes');
    expect(spyFetch.mock.calls[1][0]).toBe('/api/rh/v1/presence/collaborateurs/col-1/regimes');
    expect(etatHistorique).not.toBeNull();
    expect(etatHistorique!.regime_actuel.code).toBe('REGIME_55H');
    expect(etatHistorique!.affectations).toHaveLength(1);
    expect(onModifie).toHaveBeenCalledTimes(1);
  });
});
