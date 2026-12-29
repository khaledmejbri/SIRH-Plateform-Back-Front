import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { RegimeTravailResponse } from '../../api/regimesApi';
import {
  estTypeReglesMetier,
  exporterPackReglesWorkflow,
  exporterPackReglesWorkflowBrut,
  importerPackReglesWorkflow,
  messageErreurWorkflow,
  simulerEffectifReglesWorkflow,
  simulerReglesWorkflow,
  WorkflowApiError,
  type ActivationWorkflow,
  type CatalogueWorkflow,
  type ImportPackResponse,
  type ModeleDetail,
  type PackReglesDto,
  type ReglesMetierDefinition,
  type SimulationEffectifResponse,
  type SimulationReglesResponse,
  type VersionDetail,
  type VersionResume,
} from '../../api/workflowApi';
import type { PresenceSite } from '../../api/presenceApi';
import { libelleValeurListeCatalogue } from '../../workflow/conditions';
import { ConfirmProvider } from '../../components/ConfirmDialog';
import {
  libelleChampModifie,
  libelleElementComparaison,
  libelleTypeChangementElement,
} from '../../workflow/libelles';
import ConstructeurCondition from './ConstructeurCondition';
import PanneauReglesMetier, {
  construireModeleJoursFeriesForfait26j,
  construireOptionsDynamiquesRegimes,
  deplacerRegleDansListe,
  dupliquerRegleDansListe,
  genererCodeRegle,
  indexRegleDepuisChemin,
  migrerNotificationsVersReglesPointage,
  normaliserReglesMetier,
  REGLES_METIER_PAR_DEFAUT,
  supprimerRegleDansListe,
} from './PanneauReglesMetier';
import PanneauSimulationRegles, {
  construireVariablesContexteDryRun,
  construireVariablesSimulation,
  resumeActionExportExcel,
  resumeActionHeuresSup,
  resumeActionJfCalcul,
  resumeActionJfExcel,
  resumeSeuilJourTravaille,
  synthetiserActionsRegle,
} from './PanneauSimulationRegles';
import WorkflowEditeurPage from './WorkflowEditeurPage';
import WorkflowsListePage, {
  estPackReglesValide,
  messageConfirmationBasculeMode,
  nomFichierExportPack,
} from './WorkflowsListePage';

function fauxJwt(roles: string[]): string {
  const entete = Buffer.from(JSON.stringify({ alg: 'none', typ: 'JWT' })).toString('base64url');
  const charge = Buffer.from(JSON.stringify({ sub: 'u1', roles })).toString('base64url');
  return `${entete}.${charge}.sig`;
}

function storeAvecToken(token: string) {
  return {
    getItem: (k: string) => (k === 'rh_admin_access_token' ? token : null),
    setItem: () => undefined,
    removeItem: () => undefined,
  };
}

const REGIMES_EXEMPLE: RegimeTravailResponse[] = [
  {
    id: 'reg-1',
    code: 'CADRE_26J',
    libelle: 'Cadre 26 jours',
    description: null,
    mode_calcul: 'FORFAIT_JOURS',
    heures_hebdomadaires: null,
    forfait_jours_mensuel: 26,
    heures_jour_reference: 8,
    plafond_mensuel_heures: 208,
    seuil_jour_travaille_heures: 4,
    jours_ouvres: ['LUN', 'MAR', 'MER', 'JEU', 'VEN', 'SAM'],
    genere_heures_sup: false,
    est_defaut: false,
    actif: true,
    nb_affectations: 12,
    version: 1,
    cree_le: '2026-10-01T08:00:00Z',
    modifie_le: '2026-10-01T08:00:00Z',
  },
  {
    id: 'reg-2',
    code: 'REGIME_48H',
    libelle: 'Régime 48 h / semaine',
    description: null,
    mode_calcul: 'HEBDOMADAIRE',
    heures_hebdomadaires: 48,
    forfait_jours_mensuel: null,
    heures_jour_reference: 8,
    plafond_mensuel_heures: 208,
    seuil_jour_travaille_heures: 4,
    jours_ouvres: ['LUN', 'MAR', 'MER', 'JEU', 'VEN', 'SAM'],
    genere_heures_sup: true,
    est_defaut: true,
    actif: true,
    nb_affectations: 85,
    version: 1,
    cree_le: '2026-10-01T08:00:00Z',
    modifie_le: '2026-10-01T08:00:00Z',
  },
];

const CATALOGUE_TEMPS_TRAVAIL: CatalogueWorkflow = {
  types: [
    {
      objet_type: 'CONGE',
      libelle: 'Congé',
      service_proprietaire: 'svc-referentiel-rh',
      chemin_effet: '/internal/referentiel/v1/workflow/effets',
      variables: [],
      effets: ['APPROUVER', 'REFUSER'],
      validation_humaine_obligatoire: true,
      supporte_complement: true,
    },
    {
      objet_type: 'TEMPS_TRAVAIL',
      libelle: 'Temps de travail & Export',
      service_proprietaire: 'svc-presence',
      chemin_effet: '',
      variables: [
        { nom: 'regime_code', type: 'LISTE', libelle: 'Code du régime de travail', valeurs: null, source_valeurs: null },
        {
          nom: 'regime_mode',
          type: 'LISTE',
          libelle: 'Mode de calcul du régime',
          valeurs: ['HEBDOMADAIRE', 'FORFAIT_JOURS'],
          source_valeurs: null,
        },
        { nom: 'forfait_jours_mensuel', type: 'ENTIER', libelle: 'Forfait jours mensuel', valeurs: null, source_valeurs: null },
        { nom: 'heures_hebdomadaires', type: 'DECIMAL', libelle: 'Heures hebdomadaires', valeurs: null, source_valeurs: null },
        { nom: 'est_forfait_jours', type: 'BOOLEEN', libelle: 'Est au forfait jours', valeurs: null, source_valeurs: null },
        { nom: 'est_regime_defaut', type: 'BOOLEEN', libelle: 'Est le régime par défaut', valeurs: null, source_valeurs: null },
        { nom: 'direction', type: 'TEXTE', libelle: 'Direction', valeurs: null, source_valeurs: null },
        { nom: 'departement', type: 'TEXTE', libelle: 'Département', valeurs: null, source_valeurs: null },
        { nom: 'service', type: 'TEXTE', libelle: 'Service', valeurs: null, source_valeurs: null },
        { nom: 'qualification', type: 'TEXTE', libelle: 'Qualification', valeurs: null, source_valeurs: null },
        { nom: 'affectation', type: 'TEXTE', libelle: 'Affectation', valeurs: null, source_valeurs: null },
      ],
      effets: [],
      validation_humaine_obligatoire: false,
      supporte_complement: false,
    },
  ],
  variables_communes: [
    {
      nom: 'demandeur_profil_acces',
      type: 'LISTE',
      libelle: 'Profil d’accès du demandeur',
      valeurs: ['USER', 'RH'],
      source_valeurs: null,
    },
  ],
  effets: [],
  regles: [],
  operateurs: {
    LISTE: ['egal', 'different', 'dans', 'hors'],
    ENTIER: ['egal', 'sup', 'inf'],
    DECIMAL: ['egal', 'sup', 'inf'],
    BOOLEEN: ['egal'],
    TEXTE: ['egal', 'contient'],
  },
  publics: [],
  fonctions: [],
  fonctions_disponibles: false,
  actions_regles_metier: {
    TEMPS_TRAVAIL: [
      { code: 'comptabiliser_jour_ferie', libelle: 'Comptabiliser les jours fériés', type: 'BOOLEEN', valeurs: null, description: null },
      { code: 'exporter_jour_ferie_excel', libelle: 'Exporter les jours fériés Excel', type: 'BOOLEEN', valeurs: null, description: null },
      { code: 'valeur_cellule_jf_exclu', libelle: 'Valeur cellule JF exclu', type: 'LISTE', valeurs: ['VIDE', 'ZERO', 'RH', 'A'], description: null },
      { code: 'generer_heures_sup', libelle: 'Générer heures sup', type: 'BOOLEEN', valeurs: null, description: null },
      { code: 'seuil_jour_travaille_heures', libelle: 'Seuil jour travaillé', type: 'DECIMAL', valeurs: null, description: null },
      { code: 'inclure_dans_export_excel', libelle: 'Inclure export Excel', type: 'BOOLEEN', valeurs: null, description: null },
      { code: 'observation_excel', libelle: 'Observation Excel', type: 'TEXTE', valeurs: null, description: null },
    ],
  },
};

const MODELE_TT: ModeleDetail = {
  id: 'mod-tt-1',
  code: 'REGLES_TEMPS_TRAVAIL',
  libelle: 'Règles temps de travail & Excel',
  description: null,
  objet_type: 'TEMPS_TRAVAIL',
  sous_type: null,
  actif: true,
  version_publiee_numero: 1,
  brouillon_numero: 2,
  modifie_le: '2026-12-28T09:00:00Z',
  version: 2,
  cree_le: '2026-12-28T08:00:00Z',
  brouillon_id: 'ver-tt-2',
};

const VERSIONS_TT: VersionResume[] = [
  {
    id: 'ver-tt-2',
    numero: 2,
    statut: 'BROUILLON',
    empreinte: null,
    modifie_le: '2026-12-28T09:00:00Z',
    modifie_par_nom: 'Amel Trabelsi',
    publie_le: null,
    retire_le: null,
    version: 1,
  },
  {
    id: 'ver-tt-1',
    numero: 1,
    statut: 'PUBLIEE',
    empreinte: 'xyz',
    modifie_le: '2026-12-28T08:30:00Z',
    modifie_par_nom: 'Amel Trabelsi',
    publie_le: '2026-12-28T08:35:00Z',
    retire_le: null,
    version: 2,
  },
];

const REGLES_EXEMPLE: ReglesMetierDefinition = construireModeleJoursFeriesForfait26j(REGIMES_EXEMPLE);

const VERSION_TT_BROUILLON: VersionDetail = {
  id: 'ver-tt-2',
  modele_id: 'mod-tt-1',
  numero: 2,
  statut: 'BROUILLON',
  definition: {
    format: 1,
    objet_type: 'TEMPS_TRAVAIL',
    options: { separation_des_taches: false },
    etapes: [],
    regles_metier: REGLES_EXEMPLE,
  },
  empreinte: null,
  version: 1,
  modifie_le: '2026-12-28T09:00:00Z',
  modifie_par_nom: 'Amel Trabelsi',
  publie_le: null,
  erreurs: [],
};

const ACTIVATIONS_TT: ActivationWorkflow[] = [
  {
    objet_type: 'CONGE',
    libelle: 'Congé',
    mode: 'MOTEUR',
    modifie_le: '2026-11-20T08:00:00Z',
    version: 1,
  },
  {
    objet_type: 'TEMPS_TRAVAIL',
    libelle: 'Temps de travail & Export',
    mode: 'HERITE',
    modifie_le: '2026-12-28T08:00:00Z',
    version: 0,
  },
];

describe('ConstructeurCondition — optionsDynamiques & inclureVariablesCommunes', () => {
  it('affiche les libellés réels des régimes dans l’aperçu et masque les variables communes', () => {
    const optionsDynamiques = construireOptionsDynamiquesRegimes(REGIMES_EXEMPLE);
    const html = renderToStaticMarkup(
      <ConstructeurCondition
        valeur={{ champ: 'regime_code', op: 'dans', valeur: ['CADRE_26J'] }}
        catalogue={CATALOGUE_TEMPS_TRAVAIL}
        objetType="TEMPS_TRAVAIL"
        optionsDynamiques={optionsDynamiques}
        inclureVariablesCommunes={false}
        onChange={() => undefined}
      />,
    );

    expect(html).toContain('si Code du régime de travail parmi Cadre 26 jours');
    expect(html).not.toContain('demandeur_profil_acces');
    expect(html).not.toContain('Profil d’accès du demandeur');
    expect(html).toContain('Régime 48 h / semaine');
  });

  it('traduit regime_mode (HEBDOMADAIRE / FORFAIT_JOURS) depuis variable.valeurs même sans optionsDynamiques', () => {
    const html = renderToStaticMarkup(
      <ConstructeurCondition
        valeur={{ champ: 'regime_mode', op: 'egal', valeur: 'FORFAIT_JOURS' }}
        catalogue={CATALOGUE_TEMPS_TRAVAIL}
        objetType="TEMPS_TRAVAIL"
        inclureVariablesCommunes={false}
        onChange={() => undefined}
      />,
    );

    expect(html).toContain('Forfait jours');
    expect(html).toContain('Hebdomadaire');
  });
});

describe('PanneauReglesMetier — modèle 26 jours, CRUD pur et erreurs serveur', () => {
  it('génère exactement la structure attendue pour « Jours fériés uniquement pour le forfait 26 jours »', () => {
    const modele = construireModeleJoursFeriesForfait26j(REGIMES_EXEMPLE);
    expect(modele.mode_evaluation).toBe('PREMIERE_CORRESPONDANCE');
    expect(modele.regles).toHaveLength(1);
    expect(modele.regles[0].code).toBe('JF_FORFAIT_26J');
    expect(modele.regles[0].active).toBe(true);
    expect(modele.regles[0].condition).toEqual({
      champ: 'regime_code',
      op: 'dans',
      valeur: ['CADRE_26J'],
    });
    expect(modele.regles[0].actions).toEqual({
      comptabiliser_jour_ferie: true,
      exporter_jour_ferie_excel: true,
    });
    expect(modele.actions_par_defaut).toEqual({
      comptabiliser_jour_ferie: false,
      exporter_jour_ferie_excel: false,
      valeur_cellule_jf_exclu: 'VIDE',
    });

    // Fallback si aucun régime chargé
    const fallback = construireModeleJoursFeriesForfait26j([]);
    expect(fallback.regles[0].condition).toEqual({
      champ: 'regime_code',
      op: 'dans',
      valeur: ['CADRE_26J'],
    });
  });

  it('gère réordonnancement, duplication, suppression et génération de code unique', () => {
    const r1 = { code: 'REGLE_A', libelle: 'Règle A', active: true, actions: { generer_heures_sup: true } };
    const r2 = { code: 'REGLE_B', libelle: 'Règle B', active: true, actions: { generer_heures_sup: false } };

    const depl = deplacerRegleDansListe([r1, r2], 1, -1);
    expect(depl.map((r) => r.code)).toEqual(['REGLE_B', 'REGLE_A']);

    const dupl = dupliquerRegleDansListe(depl, 0);
    expect(dupl).toHaveLength(3);
    expect(dupl[1].code).toBe('REGLE_B_2');
    expect(dupl[1].libelle).toContain('(copie)');

    const suppr = supprimerRegleDansListe(dupl, 1);
    expect(suppr.map((r) => r.code)).toEqual(['REGLE_B', 'REGLE_A']);

    expect(genererCodeRegle('Jours fériés (été)', ['JOURS_FERIES_ETE'])).toBe('JOURS_FERIES_ETE_2');
    expect(genererCodeRegle('26 jours cadres')).toBe('R_26_JOURS_CADRES');
    expect(genererCodeRegle('26 jours cadres très long libellé dépassant largement la limite').length).toBeLessThanOrEqual(40);
    expect(genererCodeRegle('26 jours cadres très long libellé dépassant largement la limite').startsWith('R_26_')).toBe(true);
    expect(normaliserReglesMetier(null)).toEqual(REGLES_METIER_PAR_DEFAUT);
  });

  it('rend les modèles prêts à l’emploi, les règles SI/ALORS/SINON et les erreurs serveur rattachées', () => {
    const html = renderToStaticMarkup(
      <PanneauReglesMetier
        valeur={REGLES_EXEMPLE}
        catalogue={CATALOGUE_TEMPS_TRAVAIL}
        objetType="TEMPS_TRAVAIL"
        regimes={REGIMES_EXEMPLE}
        erreurs={[
          {
            chemin: 'regles_metier.regles[0].code',
            code: 'CODE_REGLE_INVALIDE',
            niveau: 'ERREUR',
            message: 'Le code de cette règle est obligatoire.',
          },
        ]}
        onChange={() => undefined}
      />,
    );

    expect(html).toContain('Modèles prêts à l’emploi');
    expect(html).toContain('Jours fériés uniquement pour le forfait 26 jours');
    expect(html).toContain('Désactiver les heures sup pour un régime ou une unité');
    expect(html).toContain('Exclure une catégorie de l’export Excel');
    expect(html).toContain('Première règle qui correspond (recommandé)');
    expect(html).toContain('Cumulatif');
    expect(html).toContain('Règle #1');
    expect(html).toContain('SI — Condition d’application');
    expect(html).toContain('ALORS — Actions appliquées');
    expect(html).toContain('SINON — Règle par défaut');
    expect(html).toContain('si Code du régime de travail parmi Cadre 26 jours');
    expect(html).toContain('Le code de cette règle est obligatoire.');
    expect(indexRegleDepuisChemin('regles_metier.regles[2].condition')).toBe(2);
    expect(indexRegleDepuisChemin('regles_metier.mode_evaluation')).toBeNull();
  });
});

describe('PanneauSimulationRegles & API simulerReglesWorkflow', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('construit les variables complètes depuis un régime et les champs d’unité', () => {
    const vars = construireVariablesSimulation(REGIMES_EXEMPLE[0], {
      direction: ' Operations ',
      departement: '',
      service: 'Évènements',
      qualification: 'Cadre',
      affectation: '',
    });
    expect(vars).toEqual({
      regime_code: 'CADRE_26J',
      regime_mode: 'FORFAIT_JOURS',
      forfait_jours_mensuel: 26,
      est_forfait_jours: true,
      est_regime_defaut: false,
      direction: 'Operations',
      service: 'Évènements',
      qualification: 'Cadre',
    });
  });

  it('formate les résultats métier en français clair', () => {
    expect(resumeActionJfCalcul({ comptabiliser_jour_ferie: true }).texte).toBe('Comptabilisés (crédités)');
    expect(resumeActionJfCalcul({ comptabiliser_jour_ferie: false }).texte).toBe('Non comptabilisés (0 h)');
    expect(resumeActionJfExcel({ exporter_jour_ferie_excel: true }).texte).toBe('Exportés (« JF »)');
    expect(resumeActionJfExcel({ exporter_jour_ferie_excel: false, valeur_cellule_jf_exclu: 'RH' }).texte).toBe(
      'Masqués (cellule : « RH » (Repos))',
    );
    expect(resumeActionHeuresSup({ generer_heures_sup: false }).texte).toBe('Désactivées');
    expect(resumeActionExportExcel({ inclure_dans_export_excel: false }).texte).toBe('Exclu');
    expect(resumeSeuilJourTravaille({ seuil_jour_travaille_heures: 4.5 })).toBe('4,5 h');
  });

  it('appelle POST .../simuler-regles avec { variables, definition }', async () => {
    const reponse: SimulationReglesResponse = {
      mode_evaluation: 'PREMIERE_CORRESPONDANCE',
      regles_evaluees: [
        {
          code: 'JF_FORFAIT_26J',
          libelle: 'Jours fériés pour le forfait 26 jours',
          active: true,
          correspond: true,
          appliquee: true,
          actions: { comptabiliser_jour_ferie: true, exporter_jour_ferie_excel: true },
        },
      ],
      utilise_defaut: false,
      actions_finales: { comptabiliser_jour_ferie: true, exporter_jour_ferie_excel: true },
    };
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify(reponse), { status: 200, headers: { 'Content-Type': 'application/json' } }),
    );
    vi.stubGlobal('fetch', fetchMock);
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RH'])));

    const res = await simulerReglesWorkflow('ver-tt-2', {
      variables: { regime_code: 'CADRE_26J' },
      definition: VERSION_TT_BROUILLON.definition,
    });

    expect(res).toEqual(reponse);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toContain('/api/rh/v1/admin/workflow/versions/ver-tt-2/simuler-regles');
    expect(init.method).toBe('POST');
    expect(JSON.parse(String(init.body))).toEqual({
      variables: { regime_code: 'CADRE_26J' },
      definition: VERSION_TT_BROUILLON.definition,
    });
  });

  it('affiche les chips régimes, le résultat appliqué et le détail des règles évaluées', () => {
    const sim: SimulationReglesResponse = {
      mode_evaluation: 'PREMIERE_CORRESPONDANCE',
      regles_evaluees: [
        {
          code: 'JF_FORFAIT_26J',
          libelle: 'Jours fériés pour le forfait 26 jours',
          active: true,
          correspond: true,
          appliquee: true,
          actions: { comptabiliser_jour_ferie: true, exporter_jour_ferie_excel: true },
        },
      ],
      utilise_defaut: false,
      actions_finales: {
        comptabiliser_jour_ferie: true,
        exporter_jour_ferie_excel: true,
        generer_heures_sup: false,
        inclure_dans_export_excel: true,
      },
    };
    const html = renderToStaticMarkup(
      <PanneauSimulationRegles
        versionId="ver-tt-2"
        definition={VERSION_TT_BROUILLON.definition}
        regimes={REGIMES_EXEMPLE}
        modifie={true}
        initialResultat={sim}
      />,
    );

    expect(html).toContain('Simulation en direct sur vos modifications en cours (non enregistrées).');
    expect(html).toContain('Cadre 26 jours');
    expect(html).toContain('Régime 48 h / semaine');
    expect(html).toContain('Comparer tous les régimes');
    expect(html).toContain('Règle appliquée : Jours fériés pour le forfait 26 jours');
    expect(html).toContain('Comptabilisés (crédités)');
    expect(html).toContain('Exportés (« JF »)');
    expect(html).toContain('Désactivées');
    expect(html).toContain('Correspond');
    expect(html).toContain('Appliquée');
  });
});

describe('WorkflowEditeurPage & WorkflowsListePage — TEMPS_TRAVAIL', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('affiche le bandeau circuit Temps de travail & Export, l’onglet Simulation et PanneauReglesMetier', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RH'])));
    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/parametres/workflows/mod-tt-1']}>
        <ConfirmProvider>
          <WorkflowEditeurPage
            initialCatalogue={CATALOGUE_TEMPS_TRAVAIL}
            initialModele={MODELE_TT}
            initialVersions={VERSIONS_TT}
            initialVersionActive={VERSION_TT_BROUILLON}
            initialActivationTempsTravail={ACTIVATIONS_TT[1]}
            initialRegimes={REGIMES_EXEMPLE}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );

    expect(html).toContain('État du circuit Temps de travail &amp; Export');
    expect(html).toContain('Passer en Circuit paramétré');
    expect(html).toContain('>Éditeur</button>');
    expect(html).toContain('>Simulation</button>');
    expect(html).toContain('>Versions (2)</button>');
    expect(html).toContain('>Journal</button>');
    expect(html).toContain('Modèles prêts à l’emploi');
    expect(html).toContain('SINON — Règle par défaut');
    expect(html).not.toContain('Séparation des tâches');
    expect(html).not.toContain('Liste des étapes');
  });

  it('passe en lecture seule complète pour DIRECTION', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['DIRECTION'])));
    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/parametres/workflows/mod-tt-1']}>
        <ConfirmProvider>
          <WorkflowEditeurPage
            initialCatalogue={CATALOGUE_TEMPS_TRAVAIL}
            initialModele={MODELE_TT}
            initialVersions={VERSIONS_TT}
            initialVersionActive={VERSION_TT_BROUILLON}
            initialActivationTempsTravail={ACTIVATIONS_TT[1]}
            initialRegimes={REGIMES_EXEMPLE}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );

    expect(html).not.toContain('Passer en Circuit paramétré');
    expect(html).not.toContain('Modèles prêts à l’emploi');
    expect(html).not.toContain('>Enregistrer</button>');
    expect(html).not.toContain('>Publier</button>');
    expect(html).toContain('disabled=""');
  });

  it('adapte les messages et masque sous-type à la création dans WorkflowsListePage pour TEMPS_TRAVAIL', () => {
    expect(messageConfirmationBasculeMode('TEMPS_TRAVAIL', 'MOTEUR')).toContain(
      'règles dynamiques publiées',
    );
    expect(messageConfirmationBasculeMode('TEMPS_TRAVAIL', 'HERITE')).toContain(
      'règles dynamiques seront désactivées',
    );

    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RH'])));
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <WorkflowsListePage
            initialCatalogue={CATALOGUE_TEMPS_TRAVAIL}
            initialActivations={ACTIVATIONS_TT}
            initialModeles={[MODELE_TT]}
            initialFormOuvert={true}
            initialObjetType="TEMPS_TRAVAIL"
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(html).toContain('Créer un modèle de workflow');
    expect(html).not.toContain('id="wf-new-sous"');
    expect(html).toContain('Règles temps de travail &amp; Excel');
  });

  it('traduit les libellés de comparaison de REGLES_METIER, MODE_EVALUATION, ACTIONS_PAR_DEFAUT et des actions en français', () => {
    expect(libelleElementComparaison('REGLES_METIER')).toBe('Règles métier');
    expect(libelleElementComparaison('MODE_EVALUATION')).toBe('Mode d’évaluation des règles');
    expect(libelleElementComparaison('ACTIONS_PAR_DEFAUT')).toBe('Actions par défaut (SINON)');
    expect(libelleTypeChangementElement('REGLES_METIER', 'MODIFIEE')).toBe('Configuration modifiée');
    expect(libelleTypeChangementElement('MODE_EVALUATION', 'MODIFIEE')).toBe('Règle / Paramètre modifié');
    expect(libelleTypeChangementElement('ACTIONS_PAR_DEFAUT', 'MODIFIEE')).toBe('Règle / Paramètre modifié');
    expect(libelleChampModifie('mode_evaluation')).toBe('Mode d’évaluation');
    expect(libelleChampModifie('actions_par_defaut')).toBe('Règle par défaut (SINON)');
    expect(libelleChampModifie('description')).toBe('Description');
    expect(libelleChampModifie('active')).toBe('Activation');
    expect(libelleChampModifie('comptabiliser_jour_ferie')).toBe('Comptabiliser les jours fériés (calcul)');
    expect(libelleChampModifie('exporter_jour_ferie_excel')).toBe('Exporter les jours fériés dans Excel (« JF »)');
    expect(libelleChampModifie('valeur_cellule_jf_exclu')).toBe('Cellule Excel si jour férié exclu');
    expect(libelleChampModifie('generer_heures_sup')).toBe('Générer les heures supplémentaires');
    expect(libelleChampModifie('seuil_jour_travaille_heures')).toBe('Seuil d’un jour travaillé (heures)');
    expect(libelleChampModifie('inclure_dans_export_excel')).toBe('Inclure dans l’export Excel');
    expect(libelleChampModifie('observation_excel')).toBe('Observation ajoutée dans Excel');
  });

  it('couvre Lot R1 : estTypeReglesMetier, migration POINTAGE, groupes/MULTI_LISTE/presets et simulation POINTAGE', () => {
    expect(estTypeReglesMetier('TEMPS_TRAVAIL', CATALOGUE_TEMPS_TRAVAIL)).toBe(true);
    expect(estTypeReglesMetier('POINTAGE', CATALOGUE_TEMPS_TRAVAIL)).toBe(true);
    expect(estTypeReglesMetier('CONGE', CATALOGUE_TEMPS_TRAVAIL)).toBe(false);
    expect(
      estTypeReglesMetier({
        objet_type: 'NOUVEAU_DOMAINE',
        libelle: 'Nouveau domaine',
        service_proprietaire: 'svc-presence',
        chemin_effet: '',
        variables: [],
        effets: [],
        validation_humaine_obligatoire: false,
        supporte_complement: false,
        nature: 'REGLES_METIER',
      }),
    ).toBe(true);

    // Traductions valeurs de listes POINTAGE
    expect(libelleValeurListeCatalogue('EXTERIEUR')).toBe('Extérieur (chantier)');
    expect(libelleValeurListeCatalogue('INTERIEUR')).toBe('Intérieur (siège, bureaux)');
    expect(libelleValeurListeCatalogue('PAPIER')).toBe('QR papier');
    expect(libelleValeurListeCatalogue('ECRAN')).toBe('Borne écran');
    expect(libelleValeurListeCatalogue('ENTREE')).toBe('Entrée');
    expect(libelleValeurListeCatalogue('SORTIE')).toBe('Sortie');
    expect(libelleValeurListeCatalogue('DEBUT_PAUSE')).toBe('Début pause');
    expect(libelleValeurListeCatalogue('FIN_PAUSE')).toBe('Fin pause');

    // Migration legacy POINTAGE (alignée sur PointageDefinitionAdaptateur.java)
    const migreDesactive = migrerNotificationsVersReglesPointage({
      notifier_ro: false,
      portee_sites: 'TOUTE_LA_SOCIETE',
      site_ids: [],
      types_pointage: ['ENTREE'],
      canal: 'WEBSOCKET',
    });
    expect(migreDesactive.regles).toHaveLength(0);
    expect(migreDesactive.actions_par_defaut?.notifier_ro).toBe(false);
    expect(migreDesactive.actions_par_defaut?.notifier_types_pointage).toEqual(['ENTREE']);

    const migreSites = migrerNotificationsVersReglesPointage({
      notifier_ro: true,
      portee_sites: 'SITES_SELECTIONNES',
      site_ids: ['site-1'],
      types_pointage: ['ENTREE', 'SORTIE'],
      canal: 'BOTH',
    });
    expect(migreSites.regles).toHaveLength(1);
    expect(migreSites.regles[0].code).toBe('LEGACY_NOTIF_RO');
    expect(migreSites.regles[0].condition).toEqual({
      et: [
        { champ: 'type_pointage', op: 'dans', valeur: ['ENTREE', 'SORTIE'] },
        { champ: 'site_id', op: 'dans', valeur: ['site-1'] },
      ],
    });
    expect(migreSites.regles[0].actions.notifier_ro).toBe(true);
    expect(migreSites.regles[0].actions.notifier_types_pointage).toEqual(['ENTREE', 'SORTIE']);
    expect(migreSites.regles[0].actions.canal_notification).toBe('BOTH');

    const migreSitesSansType = migrerNotificationsVersReglesPointage({
      notifier_ro: true,
      portee_sites: 'SITES_SELECTIONNES',
      site_ids: ['site-1'],
      types_pointage: [],
      canal: 'WEBSOCKET',
    });
    expect(migreSitesSansType.regles[0].condition).toEqual({
      champ: 'site_id',
      op: 'dans',
      valeur: ['site-1'],
    });
    expect(migreSitesSansType.regles[0].actions.notifier_types_pointage).toBeUndefined();

    // Vérifie que les 22 codes exacts de CatalogueReglesMetier.java ont un libellé français valide
    const codesCatalogue22 = [
      // TEMPS_TRAVAIL (11)
      'comptabiliser_jour_ferie',
      'exporter_jour_ferie_excel',
      'inclure_jf_dans_jours_travailles',
      'valeur_cellule_jf_exclu',
      'inclure_conge_dans_jours_travailles',
      'seuil_jour_travaille_heures',
      'generer_heures_sup',
      'plafond_mensuel_heures',
      'mode_arrondi_heures_jour',
      'inclure_dans_export_excel',
      'observation_excel',
      // POINTAGE (11)
      'pauses_activees',
      'pause_auto_deduite_minutes',
      'seuil_pause_auto_heures',
      'mode_calcul_journee',
      'duree_journee_forfaitaire_heures',
      'delai_grace_retard_minutes',
      'notifier_ro',
      'notifier_rh',
      'notifier_types_pointage',
      'notifier_uniquement_si_retard',
      'canal_notification',
    ];
    expect(codesCatalogue22).toHaveLength(22);
    for (const code of codesCatalogue22) {
      const lib = libelleChampModifie(code);
      expect(lib, `Libellé manquant pour ${code}`).not.toBe('Valeur non reconnue');
      expect(lib, `Libellé vide pour ${code}`).not.toBe('—');
    }

    // Rendu PanneauReglesMetier data-driven sur POINTAGE avec groupes, MULTI_LISTE et presets
    const sites: PresenceSite[] = [
      {
        id: 'site-1',
        code: 'CHANTIER',
        libelle: 'Chantier Nord',
        latitude: 36.8,
        longitude: 10.1,
        rayonMetres: 50,
        typeLieu: 'EXTERIEUR',
        modeQr: 'ECRAN',
        borneActive: true,
        borneCreeLe: null,
        precisionAncrageMetres: null,
        nbMesuresAncrage: null,
        emplacementUpdatedAt: null,
        emplacementUpdatedBy: null,
        actif: true,
        qrVersion: 1,
        validFrom: null,
        validUntil: null,
        qrStatut: 'ACTIF',
        expireBientot: false,
        hasQrActif: true,
      },
      {
        id: 'site-2',
        code: 'SIEGE',
        libelle: 'Siège Social',
        latitude: 36.8,
        longitude: 10.18,
        rayonMetres: 50,
        typeLieu: 'INTERIEUR',
        modeQr: 'PAPIER',
        borneActive: false,
        borneCreeLe: null,
        precisionAncrageMetres: null,
        nbMesuresAncrage: null,
        emplacementUpdatedAt: null,
        emplacementUpdatedBy: null,
        actif: true,
        qrVersion: 1,
        validFrom: null,
        validUntil: null,
        qrStatut: 'ACTIF',
        expireBientot: false,
        hasQrActif: true,
      },
    ];

    const cataloguePointage: CatalogueWorkflow = {
      ...CATALOGUE_TEMPS_TRAVAIL,
      types: [
        ...CATALOGUE_TEMPS_TRAVAIL.types,
        {
          objet_type: 'POINTAGE',
          libelle: 'Pointage & Notifications',
          service_proprietaire: 'svc-presence',
          chemin_effet: '',
          nature: 'REGLES_METIER',
          inclure_variables_communes: false,
          variables: [
            { nom: 'site_id', type: 'LISTE', libelle: 'Site de pointage', valeurs: null, source_valeurs: null },
            { nom: 'type_pointage', type: 'LISTE', libelle: 'Type de pointage', valeurs: ['ENTREE', 'SORTIE', 'DEBUT_PAUSE', 'FIN_PAUSE'], source_valeurs: null },
            { nom: 'en_retard', type: 'BOOLEEN', libelle: 'En retard', valeurs: null, source_valeurs: null },
          ],
          effets: [],
          validation_humaine_obligatoire: false,
          supporte_complement: false,
        },
      ],
      actions_regles_metier: {
        POINTAGE: [
          { code: 'pauses_activees', type: 'BOOLEEN', libelle: 'Pauses activées', groupe: 'Pauses' },
          { code: 'delai_grace_retard_minutes', type: 'ENTIER', libelle: 'Délai de grâce retard (min)', groupe: 'Retards', min: 0, max: 120, pas: 5 },
          {
            code: 'notifier_types_pointage',
            type: 'MULTI_LISTE',
            libelle: 'Types de pointage notifiés',
            groupe: 'Notifications',
            valeurs: ['ENTREE', 'SORTIE', 'DEBUT_PAUSE', 'FIN_PAUSE'],
            libelles_valeurs: { ENTREE: 'Entrée', SORTIE: 'Sortie', DEBUT_PAUSE: 'Début pause', FIN_PAUSE: 'Fin pause' },
          },
        ],
      },
      presets_regles_metier: {
        POINTAGE: [
          {
            code: 'PRESET_CHANTIER',
            libelle: 'Notifier les retards sur chantiers',
            definition: migreSites,
          },
        ],
      },
    };

    const htmlPanneauPtg = renderToStaticMarkup(
      <PanneauReglesMetier
        valeur={migreSites}
        catalogue={cataloguePointage}
        objetType="POINTAGE"
        regimes={REGIMES_EXEMPLE}
        sites={sites}
        onChange={() => undefined}
      />,
    );
    expect(htmlPanneauPtg).toContain('Notifier les retards sur chantiers');
    expect(htmlPanneauPtg).toContain('Pauses');
    expect(htmlPanneauPtg).toContain('Retards');
    expect(htmlPanneauPtg).toContain('Notifications');
    expect(htmlPanneauPtg).toContain('Début pause');
    expect(htmlPanneauPtg).toContain('Résumé :');
    expect(htmlPanneauPtg).toContain('Chantier Nord');

    // Simulateur POINTAGE
    const htmlSimPtg = renderToStaticMarkup(
      <PanneauSimulationRegles
        versionId="ver-ptg-r1"
        definition={{
          format: 1,
          objet_type: 'POINTAGE',
          etapes: [],
          regles_metier: migreSites,
        }}
        objetType="POINTAGE"
        catalogue={cataloguePointage}
        regimes={REGIMES_EXEMPLE}
        sites={sites}
      />,
    );
    expect(htmlSimPtg).toContain('Simuler un pointage en direct');
    expect(htmlSimPtg).toContain('Tester ce pointage');
    expect(htmlSimPtg).toContain('Comparer tous les sites');
    expect(htmlSimPtg).toContain('Chantier Nord');
    expect(htmlSimPtg).toContain('Siège Social');

    // WorkflowsListePage — Studio onglets & création rapide 1 clic
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RH'])));
    const htmlStudio = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <WorkflowsListePage
            initialCatalogue={cataloguePointage}
            initialActivations={[
              { objet_type: 'CONGE', libelle: 'Congé', mode: 'MOTEUR', modifie_le: null, version: 1 },
              { objet_type: 'TEMPS_TRAVAIL', libelle: 'Temps de travail & Export', mode: 'MOTEUR', modifie_le: null, version: 1 },
              { objet_type: 'POINTAGE', libelle: 'Pointage & Notifications', mode: 'HERITE', modifie_le: null, version: 0 },
            ]}
            initialModeles={[MODELE_TT]}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlStudio).toContain('Moteur de règles métier (2)');
    expect(htmlStudio).toContain('Circuits d’approbation (1)');
    expect(htmlStudio).toContain('Configurer les règles');
    expect(htmlStudio).toContain('Créer la politique de règles');
  });
});

describe('Lot R3 — Dry-Run effectif réel, Packs JSON signés et libellés D-P45', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('reconnaît REGLES_DOCUMENTS, REGLES_CONGES, REGLES_FORMATIONS et REGLES_EVALUATIONS en repli', () => {
    expect(estTypeReglesMetier('REGLES_DOCUMENTS')).toBe(true);
    expect(estTypeReglesMetier('REGLES_CONGES')).toBe(true);
    expect(estTypeReglesMetier('REGLES_FORMATIONS')).toBe(true);
    expect(estTypeReglesMetier('REGLES_EVALUATIONS')).toBe(true);
    expect(estTypeReglesMetier('CONGE')).toBe(false);
  });

  it('traduit tous les nouveaux libellés CHAMP_MODIFIE et valeurs de listes catalogue', () => {
    const nouvellesActions = [
      // REGLES_FORMATIONS
      'anciennete_min_mois',
      'plafond_cout_formation',
      'max_formations_par_an',
      'delai_carence_jours',
      'justification_obligatoire',
      // REGLES_EVALUATIONS
      'eligible_campagne',
      'seuil_alerte_orange',
      'seuil_alerte_rouge',
      'alerte_urgente_activee',
      // REGLES_DOCUMENTS / REGLES_CONGES
      'mode_file_traitement',
      'portee_file_fifo',
      'notifier_drh_si_derogation',
      'bloquer_doublon_en_cours',
      'sla_heures',
      'delai_prevenance_jours',
      'autoriser_demande_retroactive',
      'delai_max_retroactif_jours',
      'piece_jointe_obligatoire',
      'duree_max_consecutifs_jours',
      'autoriser_solde_negatif',
      'plafond_solde_negatif_jours',
    ];
    for (const code of nouvellesActions) {
      const lib = libelleChampModifie(code);
      expect(lib, `Libellé manquant pour ${code}`).not.toBe('Valeur non reconnue');
      expect(lib, `Libellé vide pour ${code}`).not.toBe('—');
    }

    expect(libelleValeurListeCatalogue('COLLABORATEUR')).toBe('Collaborateur');
    expect(libelleValeurListeCatalogue('MANAGER')).toBe('Manager');
    expect(libelleValeurListeCatalogue('RH')).toBe('Ressources humaines');
    expect(libelleValeurListeCatalogue('RO')).toBe('Responsable opérationnel');
    expect(libelleValeurListeCatalogue('RESPONSABLE_OPERATIONNEL')).toBe('Responsable opérationnel');
    expect(libelleValeurListeCatalogue('CHEF_DEPARTEMENT')).toBe('Chef de département');
    expect(libelleValeurListeCatalogue('RESPONSABLE')).toBe('Responsable');
    expect(libelleValeurListeCatalogue('DIRECTION')).toBe('Direction');
    expect(libelleValeurListeCatalogue('ADMIN')).toBe('Administrateur');
    expect(libelleValeurListeCatalogue('DIRECTION_GENERALE')).toBe('Direction générale');
    expect(libelleValeurListeCatalogue('DEPARTEMENT')).toBe('Département');
    expect(libelleValeurListeCatalogue('SERVICE')).toBe('Service');
    expect(libelleValeurListeCatalogue('SEMESTRIELLE')).toBe('Semestrielle');
    expect(libelleValeurListeCatalogue('ANNUELLE')).toBe('Annuelle');
    expect(libelleValeurListeCatalogue('TRIMESTRIELLE')).toBe('Trimestrielle');
  });

  it('appelle POST .../simuler-effectif, GET .../packs/exporter (DTO et brut) et POST .../packs/importer', async () => {
    const simResp: SimulationEffectifResponse = {
      objet_type: 'TEMPS_TRAVAIL',
      mode_evaluation: 'PREMIERE_CORRESPONDANCE',
      total_evalues: 120,
      limite_appliquee: 500,
      repartition: [
        {
          cle_regle: 'JF_FORFAIT_26J',
          libelle_regle: 'Forfait 26 jours',
          utilise_defaut: false,
          nb_collaborateurs: 30,
          pourcentage: 25,
          exemples_noms: ['Amel Trabelsi', 'Sami Ben Ali'],
          actions_finales: { comptabiliser_jour_ferie: true, exporter_jour_ferie_excel: true },
        },
        {
          cle_regle: 'DEFAUT',
          libelle_regle: 'Règle par défaut',
          utilise_defaut: true,
          nb_collaborateurs: 90,
          pourcentage: 75,
          exemples_noms: ['Nadia Mansouri'],
          actions_finales: { comptabiliser_jour_ferie: false },
        },
      ],
    };
    const packDto: PackReglesDto = {
      format_pack: 1,
      exporte_le: '2026-12-29T09:00:00Z',
      nb_modeles: 1,
      sha256: 'abcdef1234567890abcdef1234567890',
      modeles: [
        {
          code: 'REGLES_FORMATIONS',
          libelle: 'Politique Formations',
          description: 'Plafonds et ancienneté',
          objet_type: 'REGLES_FORMATIONS',
          numero_version_source: 2,
          statut_version_source: 'PUBLIEE',
          definition: VERSION_TT_BROUILLON.definition,
        },
      ],
    };
    const packBrutServeur = '{"format_pack":1,"seuil":1.00,"sha256":"exact"}';
    const importResp: ImportPackResponse = {
      importes: 1,
      crees: 1,
      brouillons_mis_a_jour: 0,
      details: [
        {
          code: 'REGLES_FORMATIONS',
          objet_type: 'REGLES_FORMATIONS',
          action: 'CREE',
          modele_id: 'mod-f-1',
          version_id: 'ver-f-1',
          numero_version: 1,
        },
      ],
    };

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(
        new Response(JSON.stringify(simResp), { status: 200, headers: { 'Content-Type': 'application/json' } }),
      )
      .mockResolvedValueOnce(
        new Response(JSON.stringify(packDto), { status: 200, headers: { 'Content-Type': 'application/json' } }),
      )
      .mockResolvedValueOnce(
        new Response(packBrutServeur, { status: 200, headers: { 'Content-Type': 'application/json' } }),
      )
      .mockResolvedValueOnce(
        new Response(JSON.stringify(importResp), { status: 200, headers: { 'Content-Type': 'application/json' } }),
      );

    vi.stubGlobal('fetch', fetchMock);
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RH'])));

    const resSim = await simulerEffectifReglesWorkflow('ver-tt-2', {
      definition: VERSION_TT_BROUILLON.definition,
      variables_contexte: { type_conge: 'ANNUEL', regime_code: 'CADRE_26J' },
      limite: 500,
    });
    expect(resSim).toEqual(simResp);
    expect(String(fetchMock.mock.calls[0][0])).toContain('/versions/ver-tt-2/simuler-effectif');
    expect((fetchMock.mock.calls[0][1] as RequestInit).method).toBe('POST');
    expect(JSON.parse(String((fetchMock.mock.calls[0][1] as RequestInit).body))).toEqual({
      definition: VERSION_TT_BROUILLON.definition,
      variables_contexte: { type_conge: 'ANNUEL', regime_code: 'CADRE_26J' },
      limite: 500,
    });

    const resExp = await exporterPackReglesWorkflow(['REGLES_FORMATIONS', 'REGLES_EVALUATIONS']);
    expect(resExp).toEqual(packDto);
    expect(String(fetchMock.mock.calls[1][0])).toContain(
      '/packs/exporter?objet_types=REGLES_FORMATIONS%2CREGLES_EVALUATIONS',
    );

    const resBrut = await exporterPackReglesWorkflowBrut();
    expect(resBrut).toBe(packBrutServeur);
    expect(resBrut).toContain('1.00');

    const resImp = await importerPackReglesWorkflow(packDto);
    expect(resImp).toEqual(importResp);
    expect(String(fetchMock.mock.calls[3][0])).toContain('/packs/importer');
    expect((fetchMock.mock.calls[3][1] as RequestInit).method).toBe('POST');

    expect(messageErreurWorkflow(new WorkflowApiError('', 400, 'PACK_CORROMPU'))).toContain('SHA-256');
    expect(messageErreurWorkflow(new WorkflowApiError('', 400, 'PACK_INVALIDE'))).toContain('invalide');
  });

  it('rend le Dry-Run dans PanneauSimulationRegles avec barres de répartition, SINON, champs formation et sans sélecteur de régime hors TEMPS_TRAVAIL', () => {
    const vars = construireVariablesContexteDryRun({
      objetType: 'REGLES_FORMATIONS',
      regime: REGIMES_EXEMPLE[0],
      site: null,
      typePointage: '',
      unite: { direction: 'Tech', departement: '', service: '', qualification: '', affectation: '' },
      contexte: {
        type_conge: '',
        type_document: '',
        type_campagne: 'SEMESTRIELLE',
        cout_estime: '1500,5',
        origine: 'CHEF_DEPARTEMENT',
        nb_formations_annee: '2',
        duree_jours: '3,5',
      },
    });
    expect(vars).toEqual({
      direction: 'Tech',
      type_campagne: 'SEMESTRIELLE',
      cout_estime: 1500.5,
      origine: 'CHEF_DEPARTEMENT',
      nb_formations_annee: 2,
      duree_jours: 3.5,
    });

    const synthese = synthetiserActionsRegle({
      plafond_cout_formation: 2000,
      justification_obligatoire: true,
      eligible_campagne: false,
    });
    expect(synthese).toContain('Plafond de coût de formation : 2\u202f000');
    expect(synthese).toContain('Justification obligatoire : Oui');
    expect(synthese).toContain('Éligible à la campagne : Non');

    const simEffectif: SimulationEffectifResponse = {
      objet_type: 'REGLES_FORMATIONS',
      mode_evaluation: 'PREMIERE_CORRESPONDANCE',
      total_evalues: 40,
      limite_appliquee: 500,
      repartition: [
        {
          cle_regle: 'CADRES_FORMATION',
          libelle_regle: 'Cadres — Plafond majoré',
          utilise_defaut: false,
          nb_collaborateurs: 10,
          pourcentage: 25,
          exemples_noms: ['Amel Trabelsi', 'Sami Ben Ali'],
          actions_finales: { plafond_cout_formation: 3000, justification_obligatoire: true },
        },
        {
          cle_regle: 'DEFAUT',
          libelle_regle: 'Politique générale',
          utilise_defaut: true,
          nb_collaborateurs: 30,
          pourcentage: 75,
          exemples_noms: ['Nadia Mansouri'],
          actions_finales: { plafond_cout_formation: 1500 },
        },
      ],
    };

    const html = renderToStaticMarkup(
      <PanneauSimulationRegles
        versionId="ver-form-1"
        definition={{ format: 1, objet_type: 'REGLES_FORMATIONS', etapes: [] }}
        objetType="REGLES_FORMATIONS"
        regimes={REGIMES_EXEMPLE}
        initialSimulationEffectif={simEffectif}
      />,
    );

    expect(html).not.toContain('id="sim-regle-regime"');
    expect(html).not.toContain('id="btn-comparer-regimes"');
    expect(html).toContain('Prévisualisation sur l’effectif réel (Dry-Run)');
    expect(html).toContain('Simuler sur l’effectif réel');
    expect(html).toContain('id="dryrun-cout-estime"');
    expect(html).toContain('id="dryrun-origine"');
    expect(html).toContain('Chef de département');
    expect(html).toContain('id="dryrun-nb-formations-annee"');
    expect(html).toContain('id="dryrun-duree-jours"');
    expect(html).toContain('Analyse sur <strong>40</strong> collaborateur(s) actif(s)');
    expect(html).toContain('role="progressbar"');
    expect(html).toContain('Cadres — Plafond majoré');
    expect(html).toContain('SINON');
    expect(html).toContain('25 %');
    expect(html).toContain('75 %');
    expect(html).toContain('Amel Trabelsi, Sami Ben Ali');
    expect(html).toContain('Nadia Mansouri');
    expect(html).toContain('Justification obligatoire : Oui');
    expect(html).not.toMatch(/MAT-\d+|COL-\d+/);
  });

  it('gère export/import de pack dans WorkflowsListePage et masque l’import pour DIRECTION', () => {
    expect(nomFichierExportPack(new Date(2026, 11, 29))).toBe('pack-regles-sirh-2026-12-29.json');

    const pack: PackReglesDto = {
      format_pack: 1,
      exporte_le: '2026-12-29T09:00:00Z',
      nb_modeles: 2,
      sha256: '1234567890abcdef1234567890abcdef',
      modeles: [
        {
          code: 'REGLES_FORMATIONS',
          libelle: 'Politique Formations',
          objet_type: 'REGLES_FORMATIONS',
          definition: VERSION_TT_BROUILLON.definition,
        },
        {
          code: 'REGLES_EVALUATIONS',
          libelle: 'Politique Évaluations',
          objet_type: 'REGLES_EVALUATIONS',
          definition: VERSION_TT_BROUILLON.definition,
        },
      ],
    };
    expect(estPackReglesValide(pack)).toBe(true);
    expect(estPackReglesValide({ foo: 'bar' })).toBe(false);

    const rapport: ImportPackResponse = {
      importes: 3,
      crees: 1,
      brouillons_mis_a_jour: 2,
      details: [
        {
          code: 'REGLES_FORMATIONS',
          objet_type: 'REGLES_FORMATIONS',
          libelle: 'Politique Formations',
          action: 'CREE',
          numero_version: 1,
        },
        {
          code: 'REGLES_EVALUATIONS',
          objet_type: 'REGLES_EVALUATIONS',
          action: 'BROUILLON_MIS_A_JOUR',
          numero_version: 3,
        },
        {
          code: 'REGLES_CONGES',
          objet_type: 'REGLES_CONGES',
          action: 'NOUVEAU_BROUILLON',
          numero_version: 2,
        },
      ],
    };

    const activationsR3: ActivationWorkflow[] = [
      { objet_type: 'TEMPS_TRAVAIL', libelle: 'Temps de travail & Export', mode: 'MOTEUR', modifie_le: null, version: 1 },
      { objet_type: 'REGLES_FORMATIONS', libelle: 'Règles formations', mode: 'HERITE', modifie_le: null, version: 0 },
      { objet_type: 'REGLES_EVALUATIONS', libelle: 'Règles évaluations', mode: 'HERITE', modifie_le: null, version: 0 },
    ];

    // RH : voit Export + Import + carte confirmation + rapport
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RH'])));
    const htmlRh = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <WorkflowsListePage
            initialCatalogue={CATALOGUE_TEMPS_TRAVAIL}
            initialActivations={activationsR3}
            initialModeles={[MODELE_TT]}
            initialOnglet="regles"
            initialPackAImporter={pack}
            initialRapportImport={rapport}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlRh).toContain('Exporter le pack (.json)');
    expect(htmlRh).toContain('Importer un pack (.json)');
    expect(htmlRh).toContain('Confirmer l’import du pack de règles');
    expect(htmlRh).toContain('Les règles seront importées en brouillon sans publication automatique.');
    expect(htmlRh).toContain('Règles formations');
    expect(htmlRh).toContain('Règles évaluations');
    expect(htmlRh).toContain('Rapport d’import du pack');
    expect(htmlRh).toContain('Créé');
    expect(htmlRh).toContain('Brouillon mis à jour');
    expect(htmlRh).toContain('Nouveau brouillon');
    expect(htmlRh).toContain('REGLES_EVALUATIONS');
    expect(htmlRh).toContain('v1');
    expect(htmlRh).toContain('v3');
    expect(htmlRh).toContain('v2');
    expect(htmlRh).not.toContain('vundefined');

    // DIRECTION (lecture seule) : voit Export, NE voit PAS Import ni carte confirmation
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['DIRECTION'])));
    const htmlDir = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <WorkflowsListePage
            initialCatalogue={CATALOGUE_TEMPS_TRAVAIL}
            initialActivations={activationsR3}
            initialModeles={[MODELE_TT]}
            initialOnglet="regles"
            initialPackAImporter={pack}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlDir).toContain('Exporter le pack (.json)');
    expect(htmlDir).not.toContain('Importer un pack (.json)');
    expect(htmlDir).not.toContain('Confirmer l’import du pack de règles');
  });
});
