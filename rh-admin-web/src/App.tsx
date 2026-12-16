import { Navigate, Route, Routes } from 'react-router-dom';
import { getToken } from './api/auth';
import { homeRouteForToken, isRoWeb } from './auth/jwtRoles';
import ProtectedRoute from './auth/ProtectedRoute';
import RequireBackofficeAccess from './auth/RequireBackofficeAccess';
import RequireRoAccess from './auth/RequireRoAccess';
import RequireWriteAccess from './auth/RequireWriteAccess';
import AppShell from './layout/AppShell';
import EquipeDemandesPage from './pages/equipe/EquipeDemandesPage';
import EquipeEvaluationDetailPage from './pages/equipe/EquipeEvaluationDetailPage';
import EquipeEvaluationsPage from './pages/equipe/EquipeEvaluationsPage';
import EquipePointagesPage from './pages/equipe/EquipePointagesPage';
import EquipeRegimesPage from './pages/equipe/EquipeRegimesPage';
import EquipeTempsTravailPage from './pages/equipe/EquipeTempsTravailPage';
import FicheEquipeDetailPage from './pages/equipe/FicheEquipeDetailPage';
import MonEquipePage from './pages/equipe/MonEquipePage';
import LoginPage from './pages/LoginPage';
import ActiverComptePage from './pages/ActiverComptePage';
import HomePage from './pages/HomePage';
import AccesRefusePage from './pages/AccesRefusePage';
import PlaintesSuiviPage from './pages/PlaintesSuiviPage';
import DemandesAdministrativesPage from './pages/DemandesAdministrativesPage';
import DocumentsAdministratifsPage from './pages/DocumentsAdministratifsPage';
import FormationsPage from './pages/FormationsPage';
import CollaborateursPage from './pages/CollaborateursPage';
import OrganigrammePage from './pages/OrganigrammePage';
import EvaluationsPage from './pages/EvaluationsPage';
import AlerteEcartDetailPage from './pages/AlerteEcartDetailPage';
import PointageSitesPage from './pages/PointageSitesPage';
import HeuresSupPage from './pages/HeuresSupPage';
import BornePage from './pages/BornePage';
import ParametresPage from './pages/ParametresPage';
import SocieteParametresPage from './pages/parametres/SocieteParametresPage';
import FonctionsPage from './pages/parametres/FonctionsPage';
import WorkflowsListePage from './pages/workflow/WorkflowsListePage';
import WorkflowEditeurPage from './pages/workflow/WorkflowEditeurPage';
import MesTachesPage from './pages/workflow/MesTachesPage';
import WorkflowsInstancesPage from './pages/workflow/WorkflowsInstancesPage';
import DelegationsPage from './pages/workflow/DelegationsPage';
import SoldesCongePage from './pages/SoldesCongePage';
import ImportPage from './pages/imports/ImportPage';
import FichePage from './detail/FichePage';
import NotesServicePage from './pages/NotesServicePage';

function AccueilRedirect() {
  return <Navigate to={homeRouteForToken(getToken())} replace />;
}

export function HomeOrRoRedirect() {
  if (isRoWeb(getToken())) {
    return <Navigate to="/app/equipe" replace />;
  }
  return <HomePage />;
}

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/activer-compte" element={<ActiverComptePage />} />
      {/* Borne écran de pointage, sans compte (D-P05) */}
      <Route path="/borne/:jeton" element={<BornePage />} />
      <Route element={<ProtectedRoute />}>
        <Route element={<AppShell />}>
          <Route path="/app/acces-refuse" element={<AccesRefusePage />} />
          <Route path="/app/accueil" element={<HomeOrRoRedirect />} />
          <Route path="/app/taches" element={<MesTachesPage />} />
          <Route path="/app/notes-service" element={<NotesServicePage />} />
          <Route path="/app/workflows/delegations" element={<DelegationsPage />} />
          <Route element={<RequireRoAccess />}>
            <Route path="/app/equipe" element={<MonEquipePage />} />
            <Route path="/app/equipe/pointages" element={<EquipePointagesPage />} />
            <Route path="/app/equipe/temps-travail" element={<EquipeTempsTravailPage />} />
            <Route path="/app/equipe/regimes" element={<EquipeRegimesPage />} />
            <Route path="/app/equipe/demandes" element={<EquipeDemandesPage />} />
            <Route path="/app/equipe/evaluations" element={<EquipeEvaluationsPage />} />
            <Route path="/app/equipe/evaluations/:id" element={<EquipeEvaluationDetailPage />} />
            <Route path="/app/equipe/:id" element={<FicheEquipeDetailPage />} />
          </Route>
          <Route element={<RequireBackofficeAccess />}>
            <Route path="/app/workflows/instances" element={<WorkflowsInstancesPage />} />
            <Route path="/app/demandes-administratives" element={<DemandesAdministrativesPage />} />
            <Route path="/app/demandes-administratives/:id" element={<FichePage type="demande" />} />
            <Route path="/app/documents-administratifs" element={<DocumentsAdministratifsPage />} />
            <Route path="/app/documents-administratifs/:id" element={<FichePage type="document" />} />
            <Route path="/app/formations" element={<FormationsPage />} />
            <Route path="/app/formations/:id" element={<FichePage type="formation" />} />
            <Route path="/app/collaborateurs" element={<CollaborateursPage />} />
            <Route path="/app/collaborateurs/historique-imports" element={<ImportPage type="COLLABORATEURS" />} />
            <Route path="/app/conges/soldes" element={<SoldesCongePage />} />
            <Route path="/app/collaborateurs/:id" element={<FichePage type="collaborateur" />} />
            <Route path="/app/organisation/unites/:id" element={<FichePage type="unite" />} />
            <Route path="/app/organigramme" element={<OrganigrammePage />} />
            <Route path="/app/structure" element={<Navigate to="/app/organigramme?vue=liste" replace />} />
            <Route path="/app/unites" element={<Navigate to="/app/organigramme?vue=liste" replace />} />
            <Route path="/app/evaluations" element={<EvaluationsPage />} />
            <Route path="/app/evaluations/alertes-ecart/:id" element={<AlerteEcartDetailPage />} />
            <Route path="/app/evaluations/campagnes/:id" element={<FichePage type="campagne" />} />
            <Route path="/app/evaluations/:id" element={<FichePage type="evaluation" />} />
            <Route path="/app/pointage" element={<PointageSitesPage />} />
            <Route path="/app/pointage/sites/:id" element={<FichePage type="site" />} />
            <Route path="/app/pointage/manuels/:id" element={<FichePage type="pointage-manuel" />} />
            <Route path="/app/heures-sup" element={<HeuresSupPage />} />
            <Route path="/app/heures-sup/:id" element={<FichePage type="heures-sup" />} />
            <Route path="/app/parametres" element={<ParametresPage />} />
            <Route path="/app/parametres/societe" element={<SocieteParametresPage />} />
            <Route path="/app/parametres/fonctions" element={<FonctionsPage />} />
            <Route path="/app/parametres/workflows" element={<WorkflowsListePage />} />
            <Route path="/app/parametres/workflows/:id" element={<WorkflowEditeurPage />} />
            <Route element={<RequireWriteAccess />}>
              <Route path="/app/collaborateurs/import" element={<ImportPage type="COLLABORATEURS" />} />
              <Route path="/app/conges/soldes/import" element={<ImportPage type="SOLDES" />} />
              <Route path="/app/plaintes" element={<PlaintesSuiviPage />} />
              <Route path="/app/plaintes/:id" element={<FichePage type="plainte" />} />
            </Route>
          </Route>
        </Route>
      </Route>
      <Route path="/" element={<AccueilRedirect />} />
      <Route path="/collaborateurs" element={<Navigate to="/app/collaborateurs" replace />} />
      <Route path="*" element={<AccueilRedirect />} />
    </Routes>
  );
}
