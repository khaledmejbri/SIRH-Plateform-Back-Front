import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as authModule from '../api/auth';
import { creerUrgenceHeuresSupRo } from '../api/equipePortailApi';
import { postCreerUrgenceHeuresSup, type DemandeHeuresSup } from '../api/heuresSupApi';
import {
  deleteHoraireCollaborateur,
  getHorairesCollaborateurs,
  libellePointageType,
  LIBELLES_POINTAGE_TYPE,
  postHoraireCollaborateur,
  putHoraireCollaborateur,
  type LigneTempsTravail,
} from '../api/presenceApi';
import { ConfirmProvider } from '../components/ConfirmDialog';
import { validerUrgenceHeuresSup } from '../components/UrgenceHeuresSupModal';
import { DetailProvider } from '../detail/DetailProvider';
import EquipePointagesPage from './equipe/EquipePointagesPage';
import HorairesCollaborateursPanel, { GARDIEN_NUIT_PRESET } from './HorairesCollaborateursPanel';
import { AideZoneGps, QualiteAncrageBadge } from './PointageSitesPage';
import { PausesCell } from './TempsTravailPanel';

function ligneBase(overrides: Partial<LigneTempsTravail> = {}): LigneTempsTravail {
  return {
    collaborateur_id: 'col-1',
    collaborateur_nom: 'Sarra Khemiri',
    collaborateur_matricule: '1508',
    site_id: 'site-1',
    site_code: 'SIEGE',
    site_libelle: 'Siège',
    jour: '2026-12-24',
    premiere_entree: '2026-12-24T07:00:00Z',
    derniere_sortie: '2026-12-24T16:00:00Z',
    paires: [],
    orphelins: [],
    minutes_travaillees: 480,
    etat: 'COMPLET',
    ...overrides,
  };
}

function reponseJson(body: unknown, status = 200): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    statusText: 'OK',
    text: vi.fn().mockResolvedValue(body === undefined ? '' : JSON.stringify(body)),
  } as unknown as Response;
}

describe('D-P39 — Pauses & types de pointage', () => {
  it('expose les libellés français des 4 types de pointage', () => {
    expect(LIBELLES_POINTAGE_TYPE).toEqual({
      ENTREE: 'Entrée',
      SORTIE: 'Sortie',
      DEBUT_PAUSE: 'Début pause',
      FIN_PAUSE: 'Fin pause',
    });
    expect(libellePointageType('DEBUT_PAUSE')).toBe('Début pause');
    expect(libellePointageType('FIN_PAUSE')).toBe('Fin pause');
    expect(libellePointageType(null)).toBe('—');
  });

  it('affiche "—" sans erreur quand pauses et minutes_pause sont absents', () => {
    const html = renderToStaticMarkup(<PausesCell ligne={ligneBase()} />);
    expect(html).toContain('—');
  });

  it('affiche la durée cumulée et le détail au format { entree, sortie, minutes }', () => {
    const html = renderToStaticMarkup(
      <PausesCell
        ligne={ligneBase({
          minutes_pause: 45,
          pauses: [
            { entree: '2026-12-24T11:00:00Z', sortie: '2026-12-24T11:45:00Z', minutes: 45 },
          ],
        })}
      />,
    );
    expect(html).toContain('00:45');
    expect(html).toContain('12:00');
    expect(html).toContain('12:45');
  });

  it('affiche aussi le détail au format { debut, fin, minutes }', () => {
    const html = renderToStaticMarkup(
      <PausesCell
        ligne={ligneBase({
          minutes_pause: 30,
          pauses: [
            { debut: '2026-12-24T09:00:00Z', fin: '2026-12-24T09:30:00Z', minutes: 30 },
          ],
        })}
      />,
    );
    expect(html).toContain('00:30');
    expect(html).toContain('10:00');
    expect(html).toContain('10:30');
  });
});

describe('D-P40 — Heures supplémentaires d’urgence', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('valide site, collaborateurs (1..50), plage horaire et motif >= 10 caractères', () => {
    expect(
      validerUrgenceHeuresSup({
        siteId: '',
        collaborateurIds: ['c1'],
        debutLocal: '2026-12-24T18:00',
        finLocal: '2026-12-24T20:00',
        motif: 'Maintenance urgente serveur',
      }).erreur,
    ).toBe('Sélectionnez un site.');

    expect(
      validerUrgenceHeuresSup({
        siteId: 's1',
        collaborateurIds: [],
        debutLocal: '2026-12-24T18:00',
        finLocal: '2026-12-24T20:00',
        motif: 'Maintenance urgente serveur',
      }).erreur,
    ).toContain('1 et 50');

    expect(
      validerUrgenceHeuresSup({
        siteId: 's1',
        collaborateurIds: ['c1'],
        debutLocal: '2026-12-24T20:00',
        finLocal: '2026-12-24T18:00',
        motif: 'Maintenance urgente serveur',
      }).erreur,
    ).toBe('La fin de la plage doit être postérieure au début.');

    expect(
      validerUrgenceHeuresSup({
        siteId: 's1',
        collaborateurIds: ['c1'],
        debutLocal: '2026-12-24T18:00',
        finLocal: '2026-12-24T20:00',
        motif: 'Court',
      }).erreur,
    ).toContain('10 caractères');

    const ok = validerUrgenceHeuresSup({
      siteId: 's1',
      collaborateurIds: ['c1'],
      debutLocal: '2026-12-24T18:00',
      finLocal: '2026-12-24T20:00',
      motif: 'Intervention urgente électrique sur site',
    });
    expect(ok.erreur).toBeNull();
    expect(ok.debutIso).toMatch(/Z$/);
    expect(ok.finIso).toMatch(/Z$/);
  });

  it('appelle les bons endpoints admin et mobile pour ouvrir une urgence HS', async () => {
    const spy = vi.spyOn(authModule, 'apiFetch').mockImplementation(async () =>
      reponseJson({ id: 'hs-1', numero: 'HS-202612-0001', est_urgence: true }, 201),
    );
    const payload = {
      site_id: 'site-1',
      collaborateur_ids: ['col-1'],
      plage_debut_ts: '2026-12-24T17:00:00.000Z',
      plage_fin_ts: '2026-12-24T19:00:00.000Z',
      motif: 'Panne électrique critique',
    };

    await postCreerUrgenceHeuresSup(payload);
    expect(spy.mock.calls[0][0]).toBe('/api/rh/v1/admin/presence/heures-sup/urgences');
    expect(spy.mock.calls[0][1]?.method).toBe('POST');
    expect(JSON.parse(String(spy.mock.calls[0][1]?.body))).toEqual(payload);

    await creerUrgenceHeuresSupRo(payload);
    expect(spy.mock.calls[1][0]).toBe('/api/rh/v1/mobile/presence/heures-sup/urgences');
    expect(spy.mock.calls[1][1]?.method).toBe('POST');
    expect(JSON.parse(String(spy.mock.calls[1][1]?.body))).toEqual(payload);
  });

  it('affiche le bouton "Ouvrir une urgence HS" et le badge "Urgence" dans EquipePointagesPage', () => {
    const urgence: DemandeHeuresSup = {
      id: 'hs-urg-1',
      numero: 'HS-202612-0099',
      reference: 'REF-URG',
      statut: 'VALIDEE',
      site_id: 'site-1',
      site_libelle: 'Chantier Nord',
      date_debut: '2026-12-24',
      date_fin: '2026-12-24',
      jours: ['2026-12-24'],
      ouverture_avant_minutes: 0,
      ouverture_apres_minutes: 0,
      debut_plage_ts: '2026-12-24T18:00:00Z',
      motif: 'Fuite d’eau urgente sur chantier',
      demandeur_nom: 'Ali Ben Salem',
      beneficiaires: [{ collaborateur_id: 'col-1', matricule: '1508', nom: 'Sarra Khemiri' }],
      creee_validee: true,
      decide_par: null,
      decide_le: null,
      motif_refus: null,
      annule_par: null,
      annule_le: null,
      motif_annulation: null,
      cree_le: '2026-12-24T17:00:00Z',
      est_urgence: true,
      plage_debut_ts: '2026-12-24T18:00:00Z',
      plage_fin_ts: '2026-12-24T21:00:00Z',
    };

    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/equipe/pointages?onglet=heures-sup']}>
        <ConfirmProvider>
          <DetailProvider>
            <EquipePointagesPage initialHeuresSup={[urgence]} />
          </DetailProvider>
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(html).toContain('Ouvrir une urgence HS');
    expect(html).toContain('Urgence');
    expect(html).toContain('HS-202612-0099');
    expect(html).toContain('Chantier Nord');
  });
});

describe('D-P41 — Horaires spécifiques / Gardien de nuit', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('définit le pré-remplissage rapide Gardien de nuit 22:00 – 06:00', () => {
    expect(GARDIEN_NUIT_PRESET.heure_debut).toBe('22:00');
    expect(GARDIEN_NUIT_PRESET.heure_fin).toBe('06:00');
  });

  it('appelle les endpoints CRUD /api/rh/v1/admin/presence/horaires-collaborateurs', async () => {
    const spy = vi.spyOn(authModule, 'apiFetch').mockImplementation(async (_url, init) => {
      if (init?.method === 'DELETE') return reponseJson(undefined, 204);
      return reponseJson([], 200);
    });

    await getHorairesCollaborateurs({ collaborateurId: 'col-1' });
    expect(spy.mock.calls[0][0]).toBe(
      '/api/rh/v1/admin/presence/horaires-collaborateurs?collaborateur_id=col-1',
    );

    const body = {
      collaborateur_id: 'col-1',
      jour_semaine: 'LUNDI' as const,
      heure_debut: '22:00',
      heure_fin: '06:00',
      tolerance_avant_minutes: 30,
      tolerance_apres_minutes: 30,
      date_debut: '2026-12-01',
      date_fin: null,
    };

    await postHoraireCollaborateur(body);
    expect(spy.mock.calls[1][0]).toBe('/api/rh/v1/admin/presence/horaires-collaborateurs');
    expect(spy.mock.calls[1][1]?.method).toBe('POST');

    await putHoraireCollaborateur('hc-1', body);
    expect(spy.mock.calls[2][0]).toBe('/api/rh/v1/admin/presence/horaires-collaborateurs/hc-1');
    expect(spy.mock.calls[2][1]?.method).toBe('PUT');

    await deleteHoraireCollaborateur('hc-1');
    expect(spy.mock.calls[3][0]).toBe('/api/rh/v1/admin/presence/horaires-collaborateurs/hc-1');
    expect(spy.mock.calls[3][1]?.method).toBe('DELETE');
  });

  it('masque le bouton de création en lecture seule (profil DIRECTION)', () => {
    const htmlEcriture = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <DetailProvider>
            <HorairesCollaborateursPanel lectureSeule={false} />
          </DetailProvider>
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlEcriture).toContain('Ajouter un horaire spécifique');

    const htmlLecture = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <DetailProvider>
            <HorairesCollaborateursPanel lectureSeule={true} />
          </DetailProvider>
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlLecture).not.toContain('Ajouter un horaire spécifique');
  });
});

describe('D-P42 — Guide de paramétrage GPS et qualité d’ancrage', () => {
  it('affiche le texte d’aide adapté pour un lieu INTERIEUR sans avertissement rayon < 20 m', () => {
    const html = renderToStaticMarkup(<AideZoneGps typeLieu="INTERIEUR" rayon="15" />);
    expect(html).toContain('précision GPS jusqu’à 100 m est tolérée');
    expect(html).toContain('incertitude GPS (jusqu’à 35 m)');
    expect(html).toContain('mode Borne écran');
    expect(html).not.toContain('alert--warning');
  });

  it('affiche le texte d’aide adapté pour un lieu EXTERIEUR sans avertissement si rayon >= 20 m', () => {
    const html = renderToStaticMarkup(<AideZoneGps typeLieu="EXTERIEUR" rayon="30" />);
    expect(html).toContain('précis à au moins 30 m');
    expect(html).toContain('incertitude GPS (jusqu’à 15 m max)');
    expect(html).toContain('Test terrain');
    expect(html).not.toContain('alert--warning');
  });

  it('affiche un avertissement doux non bloquant quand EXTERIEUR et rayon < 20 m', () => {
    const html = renderToStaticMarkup(<AideZoneGps typeLieu="EXTERIEUR" rayon="15" />);
    expect(html).toContain('précis à au moins 15 m');
    expect(html).toContain('class="alert alert--warning"');
    expect(html).toContain('role="status"');
    expect(html).toContain('Un rayon inférieur à 20 m peut provoquer des refus près des bâtiments');
  });

  it('affiche le badge de qualité d’ancrage selon la précision', () => {
    const inconnue = renderToStaticMarkup(<QualiteAncrageBadge precisionAncrageMetres={null} />);
    expect(inconnue).toContain('badge--warning');
    expect(inconnue).toContain('Précision inconnue');

    const precis = renderToStaticMarkup(<QualiteAncrageBadge precisionAncrageMetres={10} />);
    expect(precis).toContain('badge--success');
    expect(precis).toContain('Ancrage précis');

    const correct = renderToStaticMarkup(<QualiteAncrageBadge precisionAncrageMetres={25} />);
    expect(correct).toContain('badge--default');
    expect(correct).toContain('Ancrage correct');

    const imprecis = renderToStaticMarkup(<QualiteAncrageBadge precisionAncrageMetres={26} />);
    expect(imprecis).toContain('badge--warning');
    expect(imprecis).toContain('Ancrage imprécis (à reposer)');
  });
});
