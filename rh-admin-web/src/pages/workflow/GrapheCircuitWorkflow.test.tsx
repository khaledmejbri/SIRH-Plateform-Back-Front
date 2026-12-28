import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it } from 'vitest';
import type { CatalogueWorkflow, ErreurDefinition, EtapeDefinition } from '../../api/workflowApi';
import GrapheCircuitWorkflow from './GrapheCircuitWorkflow';

const CATALOGUE_MIN: CatalogueWorkflow = {
  types: [
    {
      objet_type: 'CONGE',
      libelle: 'Congé',
      service_proprietaire: 'svc-referentiel-rh',
      chemin_effet: '/internal/referentiel/v1/workflow/effets',
      variables: [
        { nom: 'jours_decomptes', type: 'DECIMAL', libelle: 'Jours décomptés', valeurs: null, source_valeurs: null },
      ],
      effets: ['APPROUVER', 'REFUSER'],
      validation_humaine_obligatoire: true,
      supporte_complement: true,
      nature: 'CIRCUIT_VALIDATION',
    },
  ],
  variables_communes: [],
  effets: ['APPROUVER', 'REFUSER'],
  regles: [{ code: 'MANAGER_NOEUD', libelle: 'Responsable direct' }],
  operateurs: { DECIMAL: ['sup', 'egal'] },
  publics: ['DEMANDEUR', 'ROLE:RH'],
  fonctions: [],
  fonctions_disponibles: false,
};

const ETAPES_EXEMPLE: EtapeDefinition[] = [
  {
    code: 'VAL_RO',
    libelle: 'Validation responsable',
    type: 'VALIDATION',
    intervenants: { regle: 'MANAGER_NOEUD' },
    delai: { duree: 2, unite: 'JOURS_OUVRES' },
    a_echeance: { action: 'ESCALADER' },
  },
  {
    code: 'VAL_DIR',
    libelle: 'Validation direction',
    type: 'VALIDATION',
    condition: { champ: 'jours_decomptes', op: 'sup', valeur: 10 },
    intervenants: { regle: 'RESPONSABLE_TYPE', params: { type_noeud: 'DIRECTION' } },
  },
  {
    code: 'INFO_RH',
    libelle: 'Information RH',
    type: 'INFORMATION',
    public: ['ROLE:RH'],
  },
];

describe('GrapheCircuitWorkflow', () => {
  it('rend le nœud Soumission, toutes les étapes, les badges type, intervenants, condition SI, délai et sorties Approuvée/Refusée', () => {
    const erreurs = new Map<number, ErreurDefinition[]>([
      [1, [{ chemin: 'etapes[1].intervenants', code: 'INTERVENANT_INVALIDE', niveau: 'ERREUR', message: 'Intervenant invalide.' }]],
    ]);

    const html = renderToStaticMarkup(
      <GrapheCircuitWorkflow
        etapes={ETAPES_EXEMPLE}
        etapeIndex={0}
        catalogue={CATALOGUE_MIN}
        objetType="CONGE"
        erreursParEtape={erreurs}
        onSelectEtape={() => undefined}
      />,
    );

    expect(html).toContain('Soumission');
    expect(html).toContain('Validation responsable');
    expect(html).toContain('Validation direction');
    expect(html).toContain('Information RH');
    expect(html).toContain('Validation');
    expect(html).toContain('Information');
    expect(html).toContain('Responsable direct');
    expect(html).toContain('Directeur');
    expect(html).toContain('SI Jours décomptés &gt; 10');
    expect(html).toContain('⏱ 2 j ouvrés');
    expect(html).toContain('Escalade');
    expect(html).toContain('aria-current="step"');
    expect(html).toContain('Approuvée');
    expect(html).toContain('Refusée');
    expect(html).toContain('aria-label="1 erreur"');
  });

  it('gère proprement un circuit sans étapes', () => {
    const html = renderToStaticMarkup(
      <GrapheCircuitWorkflow
        etapes={[]}
        etapeIndex={0}
        catalogue={CATALOGUE_MIN}
        objetType="CONGE"
        erreursParEtape={new Map()}
        onSelectEtape={() => undefined}
      />,
    );

    expect(html).toContain('Soumission');
    expect(html).toContain('Aucune étape configurée');
    expect(html).toContain('Approuvée');
    expect(html).not.toContain('Refusée');
  });
});
