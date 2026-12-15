import { describe, expect, it } from 'vitest';
import { RAYON_MAX, RAYON_MIN } from './presenceApi';

describe('presenceApi — bornes du rayon de géofence (D-P37)', () => {
  it('autorise un rayon minimal de 5 m et maximal de 100 m', () => {
    expect(RAYON_MIN).toBe(5);
    expect(RAYON_MAX).toBe(100);
  });
});
