import { act } from 'react-dom/test-utils';
import { createRoot } from 'react-dom/client';
import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter, Route, Routes, useNavigate } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as equipeApi from '../../api/equipePortailApi';
import * as regimesApi from '../../api/regimesApi';
import * as workflowApi from '../../api/workflowApi';
import { ConfirmProvider } from '../../components/ConfirmDialog';
import * as parametresStore from '../../utils/parametresStore';
import DelegationsPage from '../workflow/DelegationsPage';
import DemandeEquipeDetailModal from './DemandeEquipeDetailModal';
import EquipeDemandesPage from './EquipeDemandesPage';
import EquipeEvaluationDetailPage, { scoreVersSkillLevel } from './EquipeEvaluationDetailPage';
import EquipeEvaluationsPage from './EquipeEvaluationsPage';
import EquipePointagesPage from './EquipePointagesPage';
import FicheEquipeDetailPage from './FicheEquipeDetailPage';
import MonEquipePage from './MonEquipePage';

function fauxJwt(roles: string[]): string {
  const entete = Buffer.from(JSON.stringify({ alg: 'none', typ: 'JWT' })).toString('base64url');
  const charge = Buffer.from(
    JSON.stringify({ sub: 'ro1', identifiant_utilisateur: 'user-ro', roles }),
  ).toString('base64url');
  return `${entete}.${charge}.sig`;
}

function storeAvecToken(token: string) {
  return {
    getItem: (k: string) => (k === 'rh_admin_access_token' ? token : null),
    setItem: () => undefined,
    removeItem: () => undefined,
  };
}

function mockParametres() {
  vi.spyOn(parametresStore, 'useParametres').mockReturnValue({
    pret: true,
    erreur: false,
    version: 1,
    referentiels: {
      typeDemande: [
        { code: 'CONGE', libelle: 'Congé', actif: true, ordre: 1 },
        { code: 'ORDRE_MISSION', libelle: 'Ordre de mission', actif: true, ordre: 2 },
      ],
      typeConge: [{ code: 'ANNUEL', libelle: 'Congé annuel', actif: true, ordre: 1 }],
    },
  });
}

describe('Pages Portail Web RO (D-P34)', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('MonEquipePage affiche les membres, les compteurs et les liens /app/equipe/:id', () => {
    mockParametres();
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <MonEquipePage
            initialMembres={[
              {
                collaborateur_id: 'c1',
                matricule: 'M001',
                nom_complet: 'Sami Ben Ali',
                poste_ou_role: 'Développeur',
                unite_id: 'u1',
                unite_libelle: 'IT',
                regime_actuel: {
                  id: 'r1',
                  code: '48H',
                  libelle: 'Régime 48h',
                  mode_calcul: 'HEBDOMADAIRE',
                  heures_hebdomadaires: 48,
                  forfait_jours_mensuel: null,
                },
              },
            ]}
            initialCompteurs={{
              demandesM01: 3,
              taches: { a_traiter: 2, en_retard: 1 },
              pointagesManuels: 1,
              evaluations: 4,
            }}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );

    expect(html).toContain('Mon équipe');
    expect(html).toContain('Sami Ben Ali');
    expect(html).toContain('/app/equipe/c1');
    expect(html).toContain('Régime 48h');
    expect(html).toContain('1 en retard');

    const htmlVide = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <MonEquipePage
            initialMembres={[]}
            initialCompteurs={{
              demandesM01: 0,
              taches: { a_traiter: 0, en_retard: 0 },
              pointagesManuels: 0,
              evaluations: 0,
            }}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlVide).toContain('Aucun collaborateur dans votre périmètre');
  });

  it('FicheEquipeDetailPage n’affiche que 4 onglets (aucune plainte/alerte/solde/champ perso) et gère 403', () => {
    mockParametres();
    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/equipe/c1']}>
        <Routes>
          <Route
            path="/app/equipe/:id"
            element={
              <ConfirmProvider>
                <FicheEquipeDetailPage
                  initialFiche={{
                    annuaire: {
                      collaborateur_id: 'c1',
                      nom_complet: 'Nadia Trabelsi',
                      poste_libelle: 'Analyste',
                      intitule_role: 'Membre',
                      unite_libelle: 'Finance',
                      courriel_professionnel: 'nadia@rh.tn',
                    },
                    demandes: [],
                  }}
                  initialHistoriqueRegime={{
                    collaborateur_id: 'c1',
                    collaborateur_nom: 'Nadia Trabelsi',
                    collaborateur_matricule: 'M002',
                    est_regime_defaut: true,
                    regime_actuel: {
                      id: 'r1',
                      code: '48H',
                      libelle: 'Régime 48h',
                      mode_calcul: 'HEBDOMADAIRE',
                      heures_hebdomadaires: 48,
                      forfait_jours_mensuel: null,
                    },
                    affectations: [],
                  }}
                />
              </ConfirmProvider>
            }
          />
        </Routes>
      </MemoryRouter>,
    );

    expect(html).toContain('Informations &amp; Régime');
    expect(html).toContain('Pointages &amp; Temps');
    expect(html).toContain('Demandes');
    expect(html).toContain('Évaluations');
    expect(html).not.toContain('Plaintes');
    expect(html).not.toContain('Alertes d’écart');
    expect(html).not.toContain('Solde');
    expect(html).not.toContain('Champs personnalisés');

    const html403 = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/equipe/c99']}>
        <Routes>
          <Route
            path="/app/equipe/:id"
            element={
              <ConfirmProvider>
                <FicheEquipeDetailPage initialAccesRefuse />
              </ConfirmProvider>
            }
          />
        </Routes>
      </MemoryRouter>,
    );
    expect(html403).toContain('Accès refusé');
    expect(html403).toContain('Ce collaborateur ne fait pas partie de votre équipe');
    expect(html403).toContain('Retour à mon équipe');
  });

  it('EquipeDemandesPage affiche les onglets À valider, Historique et le lien Mes tâches pour MOTEUR', () => {
    mockParametres();
    const htmlAttente = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/equipe/demandes']}>
        <ConfirmProvider>
          <EquipeDemandesPage
            initialCompteurTaches={{ a_traiter: 2, en_retard: 0 }}
            initialEnAttente={[
              {
                identifiant: 'd1',
                numero: 'DEM-202612-0001',
                type_demande: 'CONGE',
                type_conge_libelle: 'Congé annuel',
                contenu: { type_conge: 'ANNUEL' },
                demandeur_identifiant: 'c1',
                demandeur_nom: 'Ali Mansouri',
                statut: 'EN_VALIDATION_SUPERIEUR',
                periode_debut: '2026-12-10',
                periode_fin: '2026-12-12',
                jours_decomptes: 3,
                cree_le: '2026-12-09T08:00:00Z',
              },
            ]}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlAttente).toContain('DEM-202612-0001');
    expect(htmlAttente).toContain('Congé annuel');
    expect(htmlAttente).toContain('Ali Mansouri');
    expect(htmlAttente).toContain('Ouvrir mes tâches workflow');

    const htmlHist = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/equipe/demandes?onglet=historique']}>
        <ConfirmProvider>
          <EquipeDemandesPage
            initialEnAttente={[]}
            initialHistorique={{
              contenu: [
                {
                  identifiant: 'd2',
                  numero: 'DEM-202612-0002',
                  type_demande: 'ORDRE_MISSION',
                  demandeur_identifiant: 'c2',
                  demandeur_nom: 'Leila Gharbi',
                  statut: 'EN_COURS',
                  workflow_mode: 'MOTEUR',
                  etape_courante_libelle: 'Validation Manager',
                  cree_le: '2026-12-09T09:00:00Z',
                },
              ],
              total_elements: 1,
              total_pages: 1,
              page: 0,
              taille: 20,
            }}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlHist).toContain('DEM-202612-0002');
    expect(htmlHist).toContain('Circuit workflow');
    expect(htmlHist).toContain('Mes tâches');
  });

  it('EquipePointagesPage affiche les 3 onglets : Pointages, Pointages manuels et Heures sup', () => {
    const htmlPt = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/equipe/pointages']}>
        <ConfirmProvider>
          <EquipePointagesPage
            initialPointages={{
              elements: [
                {
                  id: 'p1',
                  collaborateur_id: 'c1',
                  collaborateur_nom: 'Sami Ben Ali',
                  collaborateur_matricule: 'M001',
                  type: 'ENTREE',
                  statut: 'REJETE_HORS_ZONE',
                  statut_libelle: 'Refusé hors zone',
                  server_ts: '2026-12-09T08:05:00Z',
                  journee: '2026-12-09',
                  site_libelle: 'Siège Tunis',
                  manuel: false,
                  motif_rejet: 'Hors zone (120 m)',
                },
              ],
              page: 0,
              size: 20,
              total_elements: 1,
              total_pages: 1,
              du: '2026-12-03',
              au: '2026-12-09',
              effectif_equipe: 5,
            }}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlPt).toContain('Pointages bruts &amp; refus');
    expect(htmlPt).toContain('Pointages manuels à valider');
    expect(htmlPt).toContain('Mes demandes d’heures sup');
    expect(htmlPt).toContain('Hors zone (120 m)');
  });

  it('EquipeEvaluationsPage & EquipeEvaluationDetailPage respectent SkillLevel, EtatValidation et D-E09', () => {
    expect(scoreVersSkillLevel(1)).toBe('DEBUTANT');
    expect(scoreVersSkillLevel(2)).toBe('SUPERVISE');
    expect(scoreVersSkillLevel(3)).toBe('AUTONOME');
    expect(scoreVersSkillLevel(4)).toBe('AVANCE');
    expect(scoreVersSkillLevel(5)).toBe('EXPERT');

    const htmlListe = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <EquipeEvaluationsPage
            initialEvaluations={[
              {
                identifiant: 'ev1',
                campaignNom: 'Campagne S2 2026',
                statut: 'EN_COURS',
                collaborateurIdentifiant: 'c1',
                collaborateurNom: 'Sami Ben Ali',
                superieurIdentifiant: 'ro1',
                etapeActuelle: 'EVALUATION_TECHNIQUE',
                familleMetierLibelle: 'Ingénierie',
                niveauSenioriteLibelle: 'Confirmé',
              },
            ]}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );
    expect(htmlListe).toContain('Campagne S2 2026');
    expect(htmlListe).not.toContain('Alerte');
    expect(htmlListe).not.toContain('écart');

    const htmlDetail = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/equipe/evaluations/ev1']}>
        <Routes>
          <Route
            path="/app/equipe/evaluations/:id"
            element={
              <ConfirmProvider>
                <EquipeEvaluationDetailPage
                  initialDetail={{
                    identifiant: 'ev1',
                    campagneNom: 'Campagne S2 2026',
                    collaborateurNom: 'Sami Ben Ali',
                    statut: 'EN_COURS',
                    etapeActuelle: 'EVALUATION_TECHNIQUE',
                    monRole: 'RESPONSABLE',
                    questionsGenerales: [
                      {
                        questionId: 'qg1',
                        libelle: 'Ponctualité',
                        type: 'RATING',
                        noteCollaborateur: 4,
                      },
                    ],
                    competencesTechniques: [
                      {
                        questionId: 'qt1',
                        libelle: 'Architecture Spring',
                        type: 'SKILL',
                        noteCollaborateur: 3,
                      },
                    ],
                  }}
                  initialEtat={{
                    evaluationId: 'ev1',
                    dejaValidee: false,
                    collaborateurAValide: true,
                    avecCompetencesTechniques: true,
                    competencesManquantes: [{ questionId: 'qt1', libelle: 'Architecture Spring' }],
                    nbCompetencesManquantes: 1,
                    peutValider: false,
                  }}
                />
              </ConfirmProvider>
            }
          />
        </Routes>
      </MemoryRouter>,
    );
    expect(htmlDetail).toContain('Ponctualité');
    expect(htmlDetail).toContain('Architecture Spring');
    expect(htmlDetail).toContain('Compétences techniques restant à noter (1)');
    expect(htmlDetail).toContain('disabled=""');
    expect(htmlDetail).not.toContain('Alerte');
  });

  it('DelegationsPage en mode isRoWeb n’affiche aucun lien /app/collaborateurs/ et n’appelle pas les API admin', () => {
    vi.stubGlobal('sessionStorage', storeAvecToken(fauxJwt(['RO'])));
    const spyAdmin = vi.spyOn(workflowApi, 'getDelegationsAdmin');
    const spyCat = vi.spyOn(workflowApi, 'getCatalogueWorkflow');
    vi.spyOn(equipeApi, 'getOrganigrammeActif').mockResolvedValue({ racines: [] });

    const html = renderToStaticMarkup(
      <MemoryRouter initialEntries={['/app/workflows/delegations']}>
        <ConfirmProvider>
          <DelegationsPage
            initialDonnees={{
              elements: [
                {
                  id: 'del-1',
                  delegant_id: 'ro1',
                  delegant_nom: 'Moi RO',
                  delegue_id: 'c2',
                  delegue_nom: 'Leila Gharbi',
                  du: '2026-12-10',
                  au: '2026-12-15',
                  objet_types: null,
                  motif: 'Congé',
                  origine: 'MANUELLE',
                  active: true,
                  creee_le: '2026-12-09T08:00:00Z',
                  annulee_le: null,
                },
              ],
              page: 0,
              taille: 20,
              total: 1,
            }}
            initialCatalogue={{ types: [] }}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );

    expect(html).toContain('Mes délégations');
    expect(html).toContain('Délégations données');
    expect(html).toContain('Délégations reçues');
    expect(html).toContain('Leila Gharbi');
    expect(html).not.toContain('/app/collaborateurs/');
    expect(spyAdmin).not.toHaveBeenCalled();
    expect(spyCat).not.toHaveBeenCalled();
  });

  it('DemandeEquipeDetailModal affiche type_conge_libelle et contenuLignes sans clé technique brute (M3 / D-L01)', () => {
    mockParametres();
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <ConfirmProvider>
          <DemandeEquipeDetailModal
            demandeId="d1"
            onClose={() => undefined}
            initialDemande={{
              identifiant: 'd1',
              numero: 'DEM-202612-0003',
              type_demande: 'CONGE',
              type_libelle: 'Congé',
              type_conge_libelle: 'Congé annuel',
              demandeur_identifiant: 'c1',
              demandeur_nom: 'Ali Mansouri',
              statut: 'EN_VALIDATION_SUPERIEUR',
              periode_debut: '2026-12-10',
              periode_fin: '2026-12-12',
              jours_decomptes: 3,
              cree_le: '2026-12-09T08:00:00Z',
              contenu: {
                type_conge: 'ANNUEL',
                periode_premier_jour: 'MATIN',
                motif: 'Vacances familiales',
                pieces_jointes: ['justif.pdf'],
              },
            }}
          />
        </ConfirmProvider>
      </MemoryRouter>,
    );

    expect(html).toContain('Congé annuel');
    expect(html).toContain('Motif');
    expect(html).toContain('Vacances familiales');
    expect(html).toContain('Pièces jointes');
    expect(html).toContain('justif.pdf');
    expect(html).not.toContain('type_conge');
    expect(html).not.toContain('periode_premier_jour');
    expect(html).not.toContain('pieces_jointes');
    expect(html).not.toContain('["justif.pdf"]');
  });

  it('EquipeEvaluationDetailPage purge les brouillons lors de la navigation :id1 -> :id2 (B1)', async () => {
    const doc = installerDomMinimal();
    mockParametres();
    vi.spyOn(equipeApi, 'getEvaluationQuestionsGenerales').mockResolvedValue([]);
    vi.spyOn(equipeApi, 'getEvaluationDetailMobile').mockImplementation(async (id) =>
      id === 'ev1'
        ? {
            identifiant: 'ev1',
            campagneNom: 'Campagne S2 2026',
            collaborateurNom: 'Collaborateur A',
            statut: 'EN_COURS',
            etapeActuelle: 'EVALUATION_TECHNIQUE',
            monRole: 'RESPONSABLE',
            questionsGenerales: [
              {
                questionId: 'qg-commun',
                libelle: 'Ponctualité',
                type: 'RATING',
                noteCollaborateur: 4,
                noteResponsable: 5,
                commentaireResponsable: 'Commentaire secret de A',
              },
            ],
            competencesTechniques: [
              {
                questionId: 'qt-commun',
                libelle: 'Architecture',
                type: 'SKILL',
                noteCollaborateur: 3,
                noteResponsable: 4,
                commentaireResponsable: 'Tech secret de A',
              },
            ],
          }
        : {
            identifiant: 'ev2',
            campagneNom: 'Campagne S2 2026',
            collaborateurNom: 'Collaborateur B',
            statut: 'EN_COURS',
            etapeActuelle: 'EVALUATION_TECHNIQUE',
            monRole: 'RESPONSABLE',
            questionsGenerales: [
              {
                questionId: 'qg-commun',
                libelle: 'Ponctualité',
                type: 'RATING',
                noteCollaborateur: 3,
                noteResponsable: null,
                commentaireResponsable: null,
              },
            ],
            competencesTechniques: [
              {
                questionId: 'qt-commun',
                libelle: 'Architecture',
                type: 'SKILL',
                noteCollaborateur: 2,
                noteResponsable: null,
                commentaireResponsable: null,
              },
            ],
          },
    );
    vi.spyOn(equipeApi, 'getEvaluationEtatValidationManager').mockImplementation(async (id) => ({
      evaluationId: id,
      dejaValidee: false,
      collaborateurAValide: true,
      avecCompetencesTechniques: true,
      competencesManquantes: [],
      nbCompetencesManquantes: 0,
      peutValider: true,
    }));

    let navFn: ((to: string) => void) | null = null;
    function NavHelper() {
      navFn = useNavigate();
      return null;
    }

    const container = doc.createElement('div');
    doc.body.appendChild(container);
    const root = createRoot(container as unknown as Element);

    await act(async () => {
      root.render(
        <MemoryRouter initialEntries={['/app/equipe/evaluations/ev1']}>
          <NavHelper />
          <Routes>
            <Route
              path="/app/equipe/evaluations/:id"
              element={
                <ConfirmProvider>
                  <EquipeEvaluationDetailPage />
                </ConfirmProvider>
              }
            />
          </Routes>
        </MemoryRouter>,
      );
    });
    await viderMicrotaches();

    expect(container.textContent).toContain('Collaborateur A');
    expect(texteValeursInputs(container)).toContain('Commentaire secret de A');
    expect(texteValeursInputs(container)).toContain('Tech secret de A');

    await act(async () => {
      navFn?.('/app/equipe/evaluations/ev2');
    });
    await viderMicrotaches();

    expect(container.textContent).toContain('Collaborateur B');
    expect(container.textContent).not.toContain('Collaborateur A');
    expect(texteValeursInputs(container)).not.toContain('Commentaire secret de A');
    expect(texteValeursInputs(container)).not.toContain('Tech secret de A');

    await act(async () => {
      root.unmount();
    });
  });

  it('FicheEquipeDetailPage purge les données d’onglets lors de la navigation :id1 -> :id2 (M1)', async () => {
    const doc = installerDomMinimal();
    mockParametres();
    vi.spyOn(equipeApi, 'getMonCollaborateur').mockResolvedValue({ identifiant: 'ro1' });
    vi.spyOn(equipeApi, 'getFicheEquipe').mockImplementation(async (id) => ({
      annuaire: {
        collaborateur_id: id,
        nom_complet: id === 'c1' ? 'Sarra Khemiri' : 'Ahmed Nasri',
        poste_libelle: 'Dev',
        intitule_role: 'Membre',
        unite_libelle: 'IT',
      },
      demandes: [],
    }));
    vi.spyOn(regimesApi, 'getHistoriqueRegimeCollaborateur').mockImplementation(async (id) => ({
      collaborateur_id: id,
      collaborateur_nom: id === 'c1' ? 'Sarra Khemiri' : 'Ahmed Nasri',
      collaborateur_matricule: id === 'c1' ? 'M101' : 'M102',
      est_regime_defaut: true,
      regime_actuel: {
        id: id === 'c1' ? 'r1' : 'r2',
        code: id === 'c1' ? '48H' : '40H',
        libelle: id === 'c1' ? 'Régime 48h Sarra' : 'Régime 40h Ahmed',
        mode_calcul: 'HEBDOMADAIRE',
        heures_hebdomadaires: id === 'c1' ? 48 : 40,
        forfait_jours_mensuel: null,
      },
      affectations: [],
    }));

    let navFn: ((to: string) => void) | null = null;
    function NavHelper() {
      navFn = useNavigate();
      return null;
    }

    const container = doc.createElement('div');
    doc.body.appendChild(container);
    const root = createRoot(container as unknown as Element);

    await act(async () => {
      root.render(
        <MemoryRouter initialEntries={['/app/equipe/c1']}>
          <NavHelper />
          <Routes>
            <Route
              path="/app/equipe/:id"
              element={
                <ConfirmProvider>
                  <FicheEquipeDetailPage />
                </ConfirmProvider>
              }
            />
          </Routes>
        </MemoryRouter>,
      );
    });
    await viderMicrotaches();

    expect(container.textContent).toContain('Sarra Khemiri');
    expect(container.textContent).toContain('Régime 48h Sarra');

    await act(async () => {
      navFn?.('/app/equipe/c2');
    });
    await viderMicrotaches();

    expect(container.textContent).toContain('Ahmed Nasri');
    expect(container.textContent).toContain('Régime 40h Ahmed');
    expect(container.textContent).not.toContain('Sarra Khemiri');
    expect(container.textContent).not.toContain('Régime 48h Sarra');

    await act(async () => {
      root.unmount();
    });
  });
});

async function viderMicrotaches() {
  for (let i = 0; i < 6; i += 1) {
    await act(async () => {
      await Promise.resolve();
    });
  }
}

function texteValeursInputs(node: FakeElement): string {
  const vals: string[] = [];
  if (typeof node.value === 'string') vals.push(node.value);
  for (const ch of node.children) {
    if (ch && 'children' in ch) vals.push(texteValeursInputs(ch as FakeElement));
  }
  return vals.join(' | ');
}

type FakeText = { nodeType: 3; data: string; nodeValue: string; parentNode: FakeElement | null; ownerDocument: FakeDocument };
type FakeElement = {
  nodeType: 1;
  tagName: string;
  nodeName: string;
  namespaceURI: string;
  children: Array<FakeElement | FakeText>;
  parentNode: FakeElement | null;
  ownerDocument: FakeDocument;
  style: Record<string, string>;
  attributes: Record<string, string>;
  value?: string;
  checked?: boolean;
  disabled?: boolean;
  className?: string;
  setAttribute: (k: string, v: string) => void;
  getAttribute: (k: string) => string | null;
  removeAttribute: (k: string) => void;
  hasAttribute: (k: string) => boolean;
  appendChild: <T extends FakeElement | FakeText>(ch: T) => T;
  insertBefore: <T extends FakeElement | FakeText>(ch: T, ref: FakeElement | FakeText | null) => T;
  removeChild: <T extends FakeElement | FakeText>(ch: T) => T;
  addEventListener: () => void;
  removeEventListener: () => void;
  dispatchEvent: () => boolean;
  focus: () => void;
  contains: () => boolean;
  get textContent(): string;
  set textContent(v: string);
  get firstChild(): FakeElement | FakeText | null;
};
type FakeDocument = {
  nodeType: 9;
  title: string;
  activeElement: FakeElement | null;
  body: FakeElement;
  documentElement: FakeElement;
  defaultView: unknown;
  createElement: (tag: string) => FakeElement;
  createElementNS: (ns: string, tag: string) => FakeElement;
  createTextNode: (data: string) => FakeText;
  createComment: () => FakeText;
  addEventListener: () => void;
  removeEventListener: () => void;
};

function installerDomMinimal(): FakeDocument {
  (globalThis as Record<string, unknown>).IS_REACT_ACT_ENVIRONMENT = true;
  class FakeNode {}
  class FakeDomElement extends FakeNode {}
  vi.stubGlobal('Node', FakeNode);
  vi.stubGlobal('Element', FakeDomElement);
  vi.stubGlobal('HTMLElement', FakeDomElement);
  vi.stubGlobal('HTMLInputElement', FakeDomElement);
  vi.stubGlobal('HTMLTextAreaElement', FakeDomElement);
  vi.stubGlobal('HTMLSelectElement', FakeDomElement);
  const makeEl = (tag: string, doc: FakeDocument): FakeElement => {
    const el: FakeElement = {
      nodeType: 1,
      tagName: tag.toUpperCase(),
      nodeName: tag.toUpperCase(),
      namespaceURI: 'http://www.w3.org/1999/xhtml',
      children: [],
      parentNode: null,
      ownerDocument: doc,
      style: {},
      attributes: {},
      setAttribute(k, v) { this.attributes[k] = String(v); },
      getAttribute(k) { return k in this.attributes ? this.attributes[k] : null; },
      removeAttribute(k) { delete this.attributes[k]; },
      hasAttribute(k) { return k in this.attributes; },
      appendChild(ch) {
        if (ch.parentNode) ch.parentNode.removeChild(ch);
        ch.parentNode = this;
        this.children.push(ch);
        return ch;
      },
      insertBefore(ch, ref) {
        if (ch.parentNode) ch.parentNode.removeChild(ch);
        ch.parentNode = this;
        const idx = ref ? this.children.indexOf(ref) : -1;
        if (idx >= 0) this.children.splice(idx, 0, ch);
        else this.children.push(ch);
        return ch;
      },
      removeChild(ch) {
        const idx = this.children.indexOf(ch);
        if (idx >= 0) this.children.splice(idx, 1);
        ch.parentNode = null;
        return ch;
      },
      addEventListener() {},
      removeEventListener() {},
      dispatchEvent() { return true; },
      focus() {},
      contains() { return false; },
      get firstChild() { return this.children[0] ?? null; },
      get textContent(): string {
        return this.children
          .map((c) => (c.nodeType === 3 ? c.data : (c as FakeElement).textContent))
          .join('');
      },
      set textContent(v: string) {
        this.children = v ? [doc.createTextNode(String(v))] : [];
      },
    };
    return el;
  };

  const doc: FakeDocument = {
    nodeType: 9,
    title: '',
    activeElement: null,
    body: null as unknown as FakeElement,
    documentElement: null as unknown as FakeElement,
    defaultView: globalThis,
    createElement(tag) { return makeEl(tag, doc); },
    createElementNS(_ns, tag) { return makeEl(tag, doc); },
    createTextNode(data) {
      return { nodeType: 3, data: String(data), nodeValue: String(data), parentNode: null, ownerDocument: doc };
    },
    createComment() {
      return { nodeType: 3, data: '', nodeValue: '', parentNode: null, ownerDocument: doc };
    },
    addEventListener() {},
    removeEventListener() {},
  };
  doc.body = makeEl('body', doc);
  doc.documentElement = makeEl('html', doc);
  doc.documentElement.appendChild(doc.body);
  vi.stubGlobal('document', doc);
  vi.stubGlobal('window', {
    location: { href: '/', pathname: '/', search: '', hash: '' },
    addEventListener() {},
    removeEventListener() {},
    history: { replaceState() {}, pushState() {} },
    dispatchEvent() { return true; },
    HTMLIFrameElement: FakeDomElement,
  });
  return doc;
}
