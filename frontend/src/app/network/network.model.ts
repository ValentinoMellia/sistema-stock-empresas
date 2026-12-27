import { Tone } from '../ui/banner';

/** Somebody in the network of this company, or who was. */
export interface NetworkMember {
  companyId: number;
  company: string;
  type: string;
  status: 'INVITED' | 'ACTIVE' | 'REJECTED' | 'LEFT';
}

/** A network of another company, seen from the one invited. */
export interface Membership {
  networkId: number;
  network: string;
  company: string;
  status: NetworkMember['status'];
  since: string | null;
}

export interface CatalogChange {
  id: number;
  type: 'PUBLISHED' | 'PRICE' | 'WITHDRAWN';
  product: string;
  company: string;
  oldPrice: number | null;
  newPrice: number | null;
  isNew: boolean;
  createdAt: string;
}

export const MEMBER_STATUSES: Record<
  NetworkMember['status'],
  { label: string; tone: Tone | 'plain' }
> = {
  INVITED: { label: 'Invitado', tone: 'info' },
  ACTIVE: { label: 'Miembro', tone: 'ok' },
  REJECTED: { label: 'No aceptó', tone: 'plain' },
  LEFT: { label: 'Salió', tone: 'plain' },
};

export const CHANGES: Record<CatalogChange['type'], string> = {
  PUBLISHED: 'Producto nuevo',
  PRICE: 'Precio',
  WITHDRAWN: 'Ya no se ofrece',
};
