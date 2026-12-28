import { describe, expect, it } from 'vitest';
import { estCodeListeValide, estUuidListe, referentielPourVariable } from './valeursListes';

describe('valeursListes — correspondance et validation de codes (D-W7-07)', () => {
  it('associe type_conge et type_document à leurs référentiels', () => {
    expect(referentielPourVariable('type_conge')).toBe('TYPE_CONGE');
    expect(referentielPourVariable('type_document')).toBe('TYPE_DOCUMENT');
    expect(referentielPourVariable('origine')).toBeNull();
  });

  it('valide les codes techniques selon ^[A-Z0-9_-]{1,40}$ ou UUID valide', () => {
    expect(estCodeListeValide('ANNUEL')).toBe(true);
    expect(estCodeListeValide('CONGE_2026')).toBe(true);
    expect(estCodeListeValide('CADRE-26J')).toBe(true);
    expect(estCodeListeValide('REGIME-40H')).toBe(true);
    expect(estCodeListeValide('11111111-2222-3333-4444-555555555551')).toBe(true);
    expect(estCodeListeValide('a1b2c3d4-e5f6-7890-abcd-ef1234567890')).toBe(true);
    expect(estCodeListeValide('A1B2C3D4-E5F6-7890-ABCD-EF1234567890')).toBe(true);
    expect(estCodeListeValide('a')).toBe(false);
    expect(estCodeListeValide('avec espace')).toBe(false);
    expect(estCodeListeValide('')).toBe(false);
    expect(estCodeListeValide('A'.repeat(41))).toBe(false);
    expect(estCodeListeValide('a1b2c3d4-e5f6-7890-abcd-ef123456789z')).toBe(false);
    expect(estUuidListe('11111111-2222-3333-4444-555555555551')).toBe(true);
    expect(estUuidListe('11111111-2222-3333-4444-55555555555Z')).toBe(false);
  });
});
