import { whenText } from '../core/formats';
import { Tone } from '../ui/banner';
import { Step } from '../ui/timeline';

export type ShipmentStatus =
  'IN_TRANSIT' | 'WITH_DIFFERENCES' | 'RECEIVED' | 'REJECTED' | 'CANCELLED';

export interface ShipmentSummary {
  id: number;
  otherCompany: string;
  status: ShipmentStatus;
  /** Null if it was dispatched without a purchase. */
  purchaseId: number | null;
  total: number | null;
  createdAt: string;
}

export interface ShipmentLine {
  id: number;
  /** As the sender calls it. */
  name: string;
  /** As the receiver calls it. Null if they do not have it yet. */
  ownName: string | null;
  barcode: string | null;
  unitPrice: number | null;
  sentQuantity: number;
  receivedQuantity: number | null;
  differenceReason: 'MISSING' | 'DAMAGED' | null;
}

export interface Shipment {
  id: number;
  /** From where the company of who is looking sees it. */
  side: 'SENT' | 'RECEIVED';
  origin: string;
  destination: string;
  status: ShipmentStatus;
  purchaseId: number | null;
  total: number | null;
  createdAt: string;
  version: number;
  /** What this person can do now. The server checks it again. */
  actions: string[];
  lines: ShipmentLine[];
  events: ShipmentEvent[];
}

interface ShipmentEvent {
  id: number;
  type: string;
  user: string;
  reason: string | null;
  createdAt: string;
}

export const STATUSES: Record<ShipmentStatus, { label: string; tone: Tone | 'plain' }> = {
  IN_TRANSIT: { label: 'En camino', tone: 'info' },
  WITH_DIFFERENCES: { label: 'Con diferencias', tone: 'warn' },
  RECEIVED: { label: 'Recibido', tone: 'ok' },
  REJECTED: { label: 'Rechazado', tone: 'bad' },
  CANCELLED: { label: 'Cancelado', tone: 'plain' },
};

export const REASONS = { MISSING: 'No llegaron', DAMAGED: 'Dañados' };

const EVENTS = new Map([
  ['DISPATCHED', 'Salió'],
  ['COUNTED_WITH_DIFFERENCES', 'Contaron otra cantidad'],
  ['RECEIVED', 'Recibido'],
  ['DIFFERENCE_ACCEPTED', 'Aceptaron la diferencia'],
  ['DIFFERENCE_REJECTED', 'Pidieron contar de nuevo'],
  ['REJECTED', 'Rechazado'],
  ['CANCELLED', 'Cancelado'],
]);

export function stepsOf({ status, events }: Shipment): Step[] {
  const steps = events.map(({ type, user, reason, createdAt }) => ({
    label: EVENTS.get(type) ?? 'Cambió',
    detail: `${user}. ${whenText(createdAt)}`,
    reason,
  }));
  return ['IN_TRANSIT', 'WITH_DIFFERENCES'].includes(status)
    ? [...steps, { label: 'Recibido' }]
    : steps;
}

/** Only to explain it: the server does its own sums. Null if nothing has a price. */
export const totalOf = (lines: { price: number | null; quantity: number }[]): number | null =>
  lines.some(({ price }) => price !== null)
    ? lines.reduce((total, { price, quantity }) => total + (price ?? 0) * quantity, 0)
    : null;

export const missingOf = ({ sentQuantity, receivedQuantity }: ShipmentLine): number =>
  sentQuantity - (receivedQuantity ?? sentQuantity);
