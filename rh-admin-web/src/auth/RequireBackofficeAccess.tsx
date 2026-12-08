import { Outlet } from 'react-router-dom';
import { getToken } from '../api/auth';
import AccesRefusePage from '../pages/AccesRefusePage';
import { canAccessBackoffice } from './jwtRoles';

/** Routes réservées au Back-Office (RH, DIRECTION, ADMIN) : un RO seul voit « Accès refusé ». */
export default function RequireBackofficeAccess() {
  if (!canAccessBackoffice(getToken())) {
    return <AccesRefusePage />;
  }
  return <Outlet />;
}
