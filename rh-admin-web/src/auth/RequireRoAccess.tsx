import { Outlet } from 'react-router-dom';
import { getToken } from '../api/auth';
import AccesRefusePage from '../pages/AccesRefusePage';
import { hasAnyRole } from './jwtRoles';

/** Routes du Portail Web RO (RO ou RESPONSABLE) : les autres profils voient « Accès refusé ». */
export default function RequireRoAccess() {
  if (!hasAnyRole(getToken(), 'RO', 'RESPONSABLE')) {
    return <AccesRefusePage />;
  }
  return <Outlet />;
}
