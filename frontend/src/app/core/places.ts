import { COMPANY_ROLES } from './guards';
import { Place } from './layout/layout';
import { Role } from './session';

/**
 * In the order of the menu. In a phone the first four are always in sight and the rest are in
 * "Más". Each one is added by the task that builds its screen.
 */
const PLACES: (Place & { roles: Role[] })[] = [
  { label: 'Tareas', icon: 'tasks', path: '/home', roles: COMPANY_ROLES },
  { label: 'Stock', icon: 'stock', path: '/stock', roles: COMPANY_ROLES },
  { label: 'Pedidos', icon: 'orders', path: '/purchases', roles: COMPANY_ROLES },
  { label: 'Envíos', icon: 'shipments', path: '/shipments', roles: COMPANY_ROLES },
  { label: 'Empresas', icon: 'companies', path: '/companies', roles: COMPANY_ROLES },
  { label: 'Novedades', icon: 'news', path: '/news', roles: COMPANY_ROLES },
  { label: 'Actividad', icon: 'activity', path: '/activity', roles: ['SUPERVISOR', 'ADMIN'] },
  { label: 'Mi empresa', icon: 'company', path: '/team', roles: ['ADMIN'] },
  {
    label: 'Empresas',
    icon: 'companies',
    path: '/platform/companies',
    roles: ['PLATFORM_ADMIN'],
  },
];

export const placesOf = (role: Role): Place[] => PLACES.filter(({ roles }) => roles.includes(role));
