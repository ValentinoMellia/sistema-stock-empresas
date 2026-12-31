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

export const EVENTS = new Map([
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

export const missingOf = ({ sentQuantity, receivedQuantity }: ShipmentLine): number =>
  sentQuantity - (receivedQuantity ?? sentQuantity);

/**
 * Who receives does not see how many were sent until they count: with the number in sight,
 * everybody would confirm it without looking.
 */
export const hidesSent = ({ side, status }: Shipment): boolean =>
  side === 'RECEIVED' && status === 'IN_TRANSIT';

/**
 * The server offers nothing where there is always something to do: the other company is suspended.
 * It does not say it in any other way.
 */
export const isPaused = ({ side, status, actions }: Shipment): boolean =>
  !actions.length && status === (side === 'RECEIVED' ? 'IN_TRANSIT' : 'WITH_DIFFERENCES');
