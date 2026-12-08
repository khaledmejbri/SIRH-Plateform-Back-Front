import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it } from 'vitest';
import type { RegimeTravailResponse } from '../../api/regimesApi';
import { ConfirmProvider } from '../../components/ConfirmDialog';
import RegimesTravailPanel, {
  calculerHeuresJourDefaut,
  libelleModeRegime,
  RegimeTravailForm,
  validerRegimeForm,
} from './RegimesTravailPanel';

const REGIMES_EXEMPLE: RegimeTravailResponse[] = [
  {
    id: 'reg-48',
    code: 'REGIME_48H',
    libelle: 'Régime 48 h / semaine',
    description: 'Régime standard 6 jours',
    mode_calcul: 'HEBDOMADAIRE',
    heures_hebdomadaires: 48,
    forfait_jours_mensuel: null,
    heures_jour_reference: 8,
    plafond_mensuel_heures: 208,
    seuil_jour_travaille_heures: 6,
    jours_ouvres: ['LUN', 'MAR', 'MER', 'JEU', 'VEN', 'SAM'],
    genere_heures_sup: true,
    est_defaut: true,
    actif: true,
    nb_affectations: 3,
    version: 0,
    cree_le: '2026-11-01T08:00:00Z',
    modifie_le: '2026-11-01T08:00:00Z',
  },
  {
    id: 'reg-cadre',
    code: 'CADRE_26J',
    libelle: 'Cadre Forfait 26 jours',
    description: null,
    mode_calcul: 'FORFAIT_JOURS',
    heures_hebdomadaires: null,
    forfait_jours_mensuel: 26,
    heures_jour_reference: 8,
    plafond_mensuel_heures: 208,
    seuil_jour_travaille_heures: 6,
    jours_ouvres: ['LUN', 'MAR', 'MER', 'JEU', 'VEN', 'SAM'],
    genere_heures_sup: false,
    est_defaut: false,
    actif: true,
    nb_affectations: 0,
    version: 0,
    cree_le: '2026-11-01T08:00:00Z',
    modifie_le: '2026-11-01T08:00:00Z',
  },
  {
    id: 'reg-arch',
    code: 'REGIME_42H',
    libelle: 'Ancien régime 42 h',
    description: null,
    mode_calcul: 'HEBDOMADAIRE',
    heures_hebdomadaires: 42,
    forfait_jours_mensuel: null,
    heures_jour_reference: 7,
    plafond_mensuel_heures: 182,
    seuil_jour_travaille_heures: 6,
    jours_ouvres: ['LUN', 'MAR', 'MER', 'JEU', 'VEN', 'SAM'],
    genere_heures_sup: true,
    est_defaut: false,
    actif: false,
    nb_affectations: 1,
    version: 1,
    cree_le: '2026-10-01T08:00:00Z',
    modifie_le: '2026-11-01T08:00:00Z',
  },
];

describe('RegimesTravailPanel — Catalogue & validation (D-P29)', () => {
  it('calcule automatiquement heures_jour_reference et formate le mode', () => {
    expect(calculerHeuresJourDefaut('HEBDOMADAIRE', 48, 6)).toBe(8);
    expect(calculerHeuresJourDefaut('HEBDOMADAIRE', 55, 6)).toBe(9.17);
    expect(calculerHeuresJourDefaut('FORFAIT_JOURS', 0, 6)).toBe(8);
    expect(libelleModeRegime(REGIMES_EXEMPLE[0])).toBe('Hebdomadaire (48 h)');
    expect(libelleModeRegime(REGIMES_EXEMPLE[1])).toBe('Forfait (26 j)');
  });

  it('valide les champs obligatoires et bornes Hebdomadaire vs Forfait jours', () => {
    const base = {
      code: 'REGIME_50H',
      libelle: 'Régime 50 h',
      description: null,
      mode_calcul: 'HEBDOMADAIRE' as const,
      heures_hebdomadaires: 50,
      forfait_jours_mensuel: null,
      heures_jour_reference: 10,
      plafond_mensuel_heures: 208,
      seuil_jour_travaille_heures: 6,
      jours_ouvres: ['LUN', 'MAR', 'MER', 'JEU', 'VEN'] as ('LUN' | 'MAR' | 'MER' | 'JEU' | 'VEN')[],
      genere_heures_sup: true,
    };
    expect(validerRegimeForm(base, true)).toBeNull();
    expect(validerRegimeForm({ ...base, code: 'a' }, true)).toContain('code');
    expect(validerRegimeForm({ ...base, jours_ouvres: [] }, true)).toContain('jour ouvré');
    expect(validerRegimeForm({ ...base, heures_hebdomadaires: 90 }, true)).toContain('84');
    expect(
      validerRegimeForm(
        {
          ...base,
          mode_calcul: 'FORFAIT_JOURS',
          heures_hebdomadaires: null,
          forfait_jours_mensuel: 35,
          genere_heures_sup: false,
        },
        true,
      ),
    ).toContain('31');
  });

  it('affiche le catalogue complet et les actions pour RH/ADMIN', () => {
    const html = renderToStaticMarkup(
      <ConfirmProvider>
        <RegimesTravailPanel lectureSeule={false} initialRegimes={REGIMES_EXEMPLE} />
      </ConfirmProvider>,
    );
    expect(html).toContain('Régimes de travail');
    expect(html).toContain('Nouveau régime');
    expect(html).toContain('REGIME_48H');
    expect(html).toContain('Par défaut');
    expect(html).toContain('Cadre Forfait 26 jours');
    expect(html).toContain('Forfait (26 j)');
    expect(html).toContain('Archivé');
    expect(html).toContain('Modifier');
    expect(html).toContain('Définir par défaut');
    expect(html).toContain('Archiver');
    expect(html).toContain('Réactiver');
    expect(html).toContain('Supprimer');
  });

  it('masque tous les boutons d’écriture en mode lecture seule (DIRECTION)', () => {
    const html = renderToStaticMarkup(
      <ConfirmProvider>
        <RegimesTravailPanel lectureSeule={true} initialRegimes={REGIMES_EXEMPLE} />
      </ConfirmProvider>,
    );
    expect(html).toContain('Régime 48 h / semaine');
    expect(html).not.toContain('Nouveau régime');
    expect(html).not.toContain('Modifier');
    expect(html).not.toContain('Définir par défaut');
    expect(html).not.toContain('Archiver');
    expect(html).not.toContain('Réactiver');
    expect(html).not.toContain('Supprimer');
  });

  it('rend le formulaire en mode Hebdomadaire et en mode Forfait jours (mode figé si affectations > 0)', () => {
    const htmlHebdo = renderToStaticMarkup(
      <RegimeTravailForm regime={REGIMES_EXEMPLE[0]} onAnnuler={() => undefined} onEnregistre={() => undefined} />,
    );
    expect(htmlHebdo).toContain('Heures hebdomadaires *');
    expect(htmlHebdo).toContain('Mode figé : déjà affecté.');

    const htmlForfait = renderToStaticMarkup(
      <RegimeTravailForm regime={REGIMES_EXEMPLE[1]} onAnnuler={() => undefined} onEnregistre={() => undefined} />,
    );
    expect(htmlForfait).toContain('Forfait jours mensuel *');
  });
});
