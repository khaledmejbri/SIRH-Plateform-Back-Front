import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as authModule from '../../api/auth';
import type { TempsTravailReponse } from '../../api/presenceApi';
import {
  exporterEquipeTempsTravailExcel,
  type MembreEquipeRegime,
} from '../../api/regimesApi';
import { ConfirmProvider } from '../../components/ConfirmDialog';
import EquipeRegimesPage from './EquipeRegimesPage';
import EquipeTempsTravailPage, { membresVersCollaborateurRows } from './EquipeTempsTravailPage';

const EQUIPE_EXEMPLE: MembreEquipeRegime[] = [
  {
    collaborateur_id: 'col-web-1',
    matricule: '1424',
    prenom: 'Taoufik',
    nom: 'HASSINE',
    qualification: 'Ouvrier',
    affectation: 'Chantier Nord',
    regime_actuel: {
      id: 'reg-48',
      code: 'REGIME_48H',
      libelle: 'Régime 48 h / semaine',
      mode_calcul: 'HEBDOMADAIRE',
      heures_hebdomadaires: 48,
      forfait_jours_mensuel: null,
    },
    est_regime_defaut: true,
    prochaine_affectation: {
      id: 'aff-futur',
      regime_id: 'reg-55',
      regime_code: 'REGIME_55H',
      regime_libelle: 'Régime 55 h / semaine',
      date_debut: '2026-12-14',
      date_fin: '2026-12-20',
    },
  },
  {
    collaborateur_id: 'col-web-2',
    matricule: '1508',
    prenom: 'Sarra',
    nom: 'KHEMIRI',
    qualification: 'Chef d’équipe',
    affectation: 'Siège',
    regime_actuel: {
      id: 'reg-cadre',
      code: 'CADRE_26J',
      libelle: 'Cadre Forfait 26 jours',
      mode_calcul: 'FORFAIT_JOURS',
      heures_hebdomadaires: null,
      forfait_jours_mensuel: 26,
    },
    est_regime_defaut: false,
    prochaine_affectation: null,
  },
];

const TEMPS_EQUIPE_EXEMPLE: TempsTravailReponse = {
  lignes: {
    content: [
      {
        collaborateur_id: 'col-web-1',
        collaborateur_nom: 'Taoufik HASSINE',
        collaborateur_matricule: '1424',
        site_id: 'site-1',
        site_code: 'S1',
        site_libelle: 'Chantier Nord',
        jour: '2026-11-10',
        premiere_entree: '2026-11-10T08:00:00Z',
        derniere_sortie: '2026-11-10T18:00:00Z',
        paires: [
          {
            entree: '2026-11-10T08:00:00Z',
            sortie: '2026-11-10T18:00:00Z',
            entree_manuelle: false,
            sortie_manuelle: false,
            minutes: 600,
          },
        ],
        orphelins: [],
        minutes_travaillees: 600,
        etat: 'COMPLET',
      },
    ],
    totalElements: 1,
    totalPages: 1,
    number: 0,
    size: 50,
  },
  total_minutes: 600,
  nb_lignes: 1,
  nb_incompletes: 0,
  nb_en_cours: 0,
  synthese: [
    {
      collaborateur_id: 'col-web-1',
      collaborateur_nom: 'Taoufik HASSINE',
      collaborateur_matricule: '1424',
      nb_jours: 1,
      nb_incompletes: 0,
      minutes: 600,
      regime_code: 'REGIME_48H',
      regime_libelle: 'Régime 48 h / semaine',
      minutes_normales: 480,
      minutes_heures_sup: 120,
      minutes_heures_100: 0,
    },
  ],
};

describe('EquipeTempsTravailPage & EquipeRegimesPage (Portail RO)', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('convertit uniquement les membres de l’équipe en CollaborateurRow', () => {
    const rows = membresVersCollaborateurRows(EQUIPE_EXEMPLE);
    expect(rows).toHaveLength(2);
    expect(rows[0]).toMatchObject({ identifiant: 'col-web-1', matricule: '1424', nom: 'HASSINE' });
  });

  it('affiche l’export Excel restreint à l’équipe, le raccourci Toute mon équipe et la synthèse HN/HS', () => {
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <EquipeTempsTravailPage initialEquipe={EQUIPE_EXEMPLE} initialData={TEMPS_EQUIPE_EXEMPLE} />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(html).toContain('Temps de travail de mon équipe');
    expect(html).toContain('Toute mon équipe (2)');
    expect(html).toContain('Taoufik HASSINE');
    expect(html).toContain('Sarra KHEMIRI');
    expect(html).toContain('Régime 48 h / semaine');
    expect(html).toContain('Heures normales');
    expect(html).toContain('Heures sup');
    expect(html).toContain('Changer de régime');
    expect(html).toContain('Exporter Excel (.xlsx)');
  });

  it('affiche la page Régimes de mon équipe avec régime actuel et prochain changement', () => {
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <EquipeRegimesPage initialMembres={EQUIPE_EXEMPLE} />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(html).toContain('Régimes de mon équipe');
    expect(html).toContain('1424');
    expect(html).toContain('Chantier Nord');
    expect(html).toContain('Régime 55 h / semaine');
    expect(html).toContain('14/12/2026');
    expect(html).toContain('Gérer le régime');
  });

  it('rejette l’export Excel équipe sans appel réseau si mois invalide ou équipe vide', async () => {
    const spyFetch = vi.spyOn(authModule, 'apiFetch');
    await expect(
      exporterEquipeTempsTravailExcel({ mois: '', collaborateurIds: ['col-web-1'] }),
    ).rejects.toMatchObject({ status: 400, code: 'MOIS_INVALIDE' });
    await expect(
      exporterEquipeTempsTravailExcel({ mois: '2026-11', collaborateurIds: [] }),
    ).rejects.toMatchObject({ status: 400, code: 'COLLABORATEURS_REQUIS' });
    expect(spyFetch).not.toHaveBeenCalled();
  });

  it('appelle GET /api/rh/v1/presence/equipe/temps-travail/export et déclenche le téléchargement .xlsx', async () => {
    const fakeBlob = { size: 128 } as unknown as Blob;
    const spyFetch = vi.spyOn(authModule, 'apiFetch').mockResolvedValue({
      ok: true,
      status: 200,
      headers: {
        get: (k: string) =>
          k.toLowerCase() === 'content-disposition'
            ? 'attachment; filename="pointage-equipe-11-2026.xlsx"'
            : null,
      },
      blob: () => Promise.resolve(fakeBlob),
    } as unknown as Response);

    const clic = vi.fn();
    const remove = vi.fn();
    const anchor = { href: '', download: '', click: clic, remove };
    vi.stubGlobal('document', {
      createElement: vi.fn(() => anchor),
      body: { appendChild: vi.fn() },
    });
    vi.stubGlobal('URL', {
      createObjectURL: vi.fn(() => 'blob:equipe-test'),
      revokeObjectURL: vi.fn(),
    });

    await exporterEquipeTempsTravailExcel({
      mois: '2026-11',
      collaborateurIds: ['col-web-1', 'col-web-2', 'col-web-1'],
    });

    expect(spyFetch).toHaveBeenCalledTimes(1);
    const url = spyFetch.mock.calls[0][0];
    expect(url).toContain('/api/rh/v1/presence/equipe/temps-travail/export?');
    expect(url).toContain('mois=2026-11');
    expect(url).toContain('collaborateurIds=col-web-1');
    expect(url).toContain('collaborateurIds=col-web-2');
    expect(anchor.download).toBe('pointage-equipe-11-2026.xlsx');
    expect(clic).toHaveBeenCalledTimes(1);
  });
});
