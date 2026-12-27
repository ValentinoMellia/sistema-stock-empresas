import { Option } from '../ui/select';
import { Role } from '../core/session';

export interface Member {
  id: number;
  name: string;
  email: string;
  role: Role;
  active: boolean;
}

/** Somebody who did not accept yet. Without a name: they write it when they do. */
export interface Invited {
  email: string;
  role: Role;
  expiresAt: string;
}

export const ROLE_OPTIONS: Option[] = [
  { value: 'OPERATOR', label: 'Operador: trabaja con productos, pedidos y envíos' },
  { value: 'SUPERVISOR', label: 'Supervisor: además corrige stock y ve la actividad' },
  { value: 'ADMIN', label: 'Administrador: además maneja empleados, red y tipo de empresa' },
];
