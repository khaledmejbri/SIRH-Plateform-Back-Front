import { describe, expect, it } from 'vitest';
import { routeNotificationRo } from './NotificationBell';

describe('routeNotificationRo — routage intelligent RO (D-P34)', () => {
  it('route les événements tâches workflow vers /app/taches avec objet_type et objet_id', () => {
    for (const evenement of ['WF_TACHE_CREEE', 'WF_RELANCE', 'WF_ESCALADE']) {
      expect(
        routeNotificationRo({ evenement, objet_type: 'CONGE', objet_id: 'dem-1' }),
      ).toBe('/app/taches?objet_type=CONGE&objet_id=dem-1');
    }
    expect(
      routeNotificationRo({ evenement: 'WF_TACHE_CREEE', objet_type: null, objet_id: null }),
    ).toBe('/app/taches');
  });

  it('route WF_DELEGATION et objet_type DELEGATION vers /app/workflows/delegations', () => {
    expect(
      routeNotificationRo({ evenement: 'WF_DELEGATION', objet_type: null, objet_id: 'del-1' }),
    ).toBe('/app/workflows/delegations');
    expect(
      routeNotificationRo({ evenement: 'AUTRE', objet_type: 'DELEGATION', objet_id: null }),
    ).toBe('/app/workflows/delegations');
  });

  it('route POINTAGE_MANUEL, POINTAGE et HEURES_SUP vers /app/equipe/pointages', () => {
    expect(
      routeNotificationRo({ evenement: null, objet_type: 'POINTAGE_MANUEL', objet_id: 'pm-1' }),
    ).toBe('/app/equipe/pointages?onglet=manuels&demandeId=pm-1');
    expect(
      routeNotificationRo({ evenement: null, objet_type: 'POINTAGE_MANUEL', objet_id: null }),
    ).toBe('/app/equipe/pointages?onglet=manuels');
    expect(
      routeNotificationRo({ evenement: null, objet_type: 'POINTAGE', objet_id: 'pt-1' }),
    ).toBe('/app/equipe/pointages');
    expect(
      routeNotificationRo({ evenement: null, objet_type: 'HEURES_SUP', objet_id: 'hs-1' }),
    ).toBe('/app/equipe/pointages?onglet=heures-sup');
  });

  it('route les demandes M01 vers /app/equipe/demandes', () => {
    for (const objet_type of ['DEMANDE', 'CONGE', 'AUTORISATION_SORTIE', 'ORDRE_MISSION']) {
      expect(
        routeNotificationRo({ evenement: null, objet_type, objet_id: 'd-42' }),
      ).toBe('/app/equipe/demandes?demandeId=d-42');
      expect(
        routeNotificationRo({ evenement: null, objet_type, objet_id: null }),
      ).toBe('/app/equipe/demandes');
    }
  });

  it('route EVALUATION vers /app/equipe/evaluations/:id ou /app/equipe/evaluations', () => {
    expect(
      routeNotificationRo({ evenement: null, objet_type: 'EVALUATION', objet_id: 'ev-9' }),
    ).toBe('/app/equipe/evaluations/ev-9');
    expect(
      routeNotificationRo({ evenement: null, objet_type: 'EVALUATION', objet_id: null }),
    ).toBe('/app/equipe/evaluations');
  });

  it('route COLLABORATEUR vers /app/equipe/:id ou /app/equipe', () => {
    expect(
      routeNotificationRo({ evenement: null, objet_type: 'COLLABORATEUR', objet_id: 'c-7' }),
    ).toBe('/app/equipe/c-7');
    expect(
      routeNotificationRo({ evenement: null, objet_type: 'COLLABORATEUR', objet_id: null }),
    ).toBe('/app/equipe');
  });

  it('replie tout autre type back-office ou inconnu vers /app/equipe sans jamais ouvrir le back-office', () => {
    for (const objet_type of ['DOCUMENT', 'PLAINTE', 'ALERTE_ECART', 'FORMATION', 'INCONNU', null]) {
      expect(routeNotificationRo({ evenement: null, objet_type, objet_id: 'x-1' })).toBe('/app/equipe');
    }
    expect(
      routeNotificationRo({ evenement: 'WF_BLOQUEE', objet_type: 'CONGE', objet_id: 'x-1' }),
    ).not.toContain('/workflows/instances');
    expect(
      routeNotificationRo({ evenement: 'WF_BLOQUEE', objet_type: null, objet_id: 'x-1' }),
    ).toBe('/app/equipe');
  });
});
