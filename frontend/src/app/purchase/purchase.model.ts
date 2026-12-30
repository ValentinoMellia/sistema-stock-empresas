import { whenText } from '../core/formats';
import { EVENTS, STATUSES, ShipmentStatus } from '../shipment/shipment.model';
import { Tone } from '../ui/banner';
import { Step } from '../ui/timeline';

export type PurchaseStatus =
  'SENT' | 'ADJUSTED' | 'ACCEPTED' | 'ON_HOLD' | 'DISPATCHED' | 'REJECTED' | 'CANCELLED';
/** From where the company of who is looking sees it. */
export type PurchaseSide = 'BOUGHT' | 'SOLD';

export interface PurchaseSummary {
  id: number;
  otherCompany: string;
  status: PurchaseStatus;
  /** Null until it is dispatched. */
  shipmentStatus: ShipmentStatus | null;
  total: number;
  createdAt: string;
}

export interface PurchaseLine {
  id: number;
  productId: number;
  name: string;
  barcode: string | null;
  unitPrice: number;
  requestedQuantity: number;
  /** Null until the supplier answers. */
  acceptedQuantity: number | null;
  /** Of the supplier. Null for the buyer: it is not theirs to know. */
  stock: number | null;
  available: number | null;
}

export interface Purchase {
  id: number;
  side: PurchaseSide;
  buyer: string;
  supplier: string;
  supplierId: number;
  status: PurchaseStatus;
  shipment: { id: number; status: ShipmentStatus } | null;
  total: number;
  createdAt: string;
  version: number;
  /** What this person can do now. The server checks it again. */
  actions: string[];
  lines: PurchaseLine[];
  /** The ones of the purchase and then the ones of its shipment. */
  events: { id: number; type: string; user: string; reason: string | null; createdAt: string }[];
}

/** What the supplier publishes. */
export interface CatalogProduct {
  id: number;
  name: string;
  barcode: string | null;
  price: number;
}

interface State {
  label: string;
  tone: Tone | 'plain';
}

/** Each side reads who has to do something now. */
const STATES: Record<PurchaseStatus, Record<PurchaseSide, State>> = {
  SENT: {
    BOUGHT: { label: 'Mandado', tone: 'info' },
    SOLD: { label: 'Para responder', tone: 'warn' },
  },
  ADJUSTED: {
    BOUGHT: { label: 'Para confirmar', tone: 'warn' },
    SOLD: { label: 'Esperando que confirmen', tone: 'info' },
  },
  ACCEPTED: both('Aceptado', 'ok'),
  ON_HOLD: {
    BOUGHT: { label: 'En espera', tone: 'warn' },
    SOLD: { label: 'Esperando que lo corrijan', tone: 'info' },
  },
  DISPATCHED: both('Despachado', 'info'),
  REJECTED: both('Rechazado', 'bad'),
  CANCELLED: both('Cancelado', 'plain'),
};

function both(label: string, tone: State['tone']): Record<PurchaseSide, State> {
  return { BOUGHT: { label, tone }, SOLD: { label, tone } };
}

/** After it leaves, what matters is how the shipment is. */
export const stateOf = (
  side: PurchaseSide,
  status: PurchaseStatus,
  shipment?: ShipmentStatus | null,
): State => (shipment ? STATUSES[shipment] : STATES[status][side]);

export const statusOptions = (side: PurchaseSide) => [
  { value: '', label: 'Todos' },
  ...Object.entries(STATES).map(([value, state]) => ({ value, label: state[side].label })),
];

const PURCHASE_EVENTS = new Map([
  ['SENT', 'Pedido mandado'],
  ['MODIFIED', 'Pedido cambiado'],
  ['ADJUSTED', 'Bajaron cantidades'],
  ['ADJUSTMENT_CONFIRMED', 'Cambio confirmado'],
  ['ACCEPTED', 'Aceptado'],
  ['PUT_ON_HOLD', 'En espera'],
]);

const STILL_MISSING: Partial<Record<PurchaseStatus, string[]>> = {
  SENT: ['Aceptado', 'Salió', 'Recibido'],
  ADJUSTED: ['Cambio confirmado', 'Salió', 'Recibido'],
  ON_HOLD: ['Aceptado', 'Salió', 'Recibido'],
  ACCEPTED: ['Salió', 'Recibido'],
};

/**
 * The server offers nothing over one that is not finished, where one of the two can always cancel:
 * the other company is suspended. It does not say it in any other way.
 */
export const otherIsSuspended = ({ status, actions }: Purchase): boolean =>
  !actions.length && ['SENT', 'ADJUSTED', 'ACCEPTED', 'ON_HOLD'].includes(status);

export function stepsOf({ status, shipment, events }: Purchase): Step[] {
  const done = events.map(({ type, user, reason, createdAt }) => ({
    label: PURCHASE_EVENTS.get(type) ?? EVENTS.get(type) ?? 'Cambió',
    detail: `${user}. ${whenText(createdAt)}`,
    reason,
  }));
  const onItsWay = ['IN_TRANSIT', 'WITH_DIFFERENCES'].includes(shipment?.status ?? '');
  const missing = onItsWay ? ['Recibido'] : (STILL_MISSING[status] ?? []);
  return [...done, ...missing.map((label) => ({ label }))];
}
