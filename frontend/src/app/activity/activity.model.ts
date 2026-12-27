import { moneyText, unitsText } from '../core/formats';
import { Option } from '../ui/select';

/** Something that was done with the things of this company. */
export interface Done {
  /** With the type, it is unique: they come from different records. */
  id: number;
  type: 'SHIPMENT' | 'PURCHASE' | 'MOVEMENT' | 'PRICE';
  /** Which event or which movement. */
  action: string;
  /** Null if it was somebody of another company: here they are nobody. */
  user: string | null;
  /** Null if it was somebody of this company. */
  otherCompany: string | null;
  /** The shipment, the purchase or the product. */
  targetId: number;
  product: string | null;
  quantity: number | null;
  oldPrice: number | null;
  newPrice: number | null;
  reason: string | null;
  createdAt: string;
}

/** The name of one, the name of many, and where each one is seen. */
export const TYPES: Record<Done['type'], { one: string; many: string; path: string }> = {
  SHIPMENT: { one: 'Envío', many: 'Envíos', path: '/shipments' },
  PURCHASE: { one: 'Pedido', many: 'Pedidos', path: '/purchases' },
  MOVEMENT: { one: 'Stock', many: 'Movimientos de stock', path: '/stock' },
  PRICE: { one: 'Precio', many: 'Cambios de precio', path: '/stock' },
};

export const TYPE_NAMES = Object.keys(TYPES) as Done['type'][];

export const TYPE_OPTIONS: Option[] = [
  { value: '', label: 'Todos' },
  ...TYPE_NAMES.map((value) => ({ value, label: TYPES[value].many })),
];

/** The # is the number, or the product. */
const SENTENCES: Record<Exclude<Done['type'], 'PRICE'>, Map<string, string>> = {
  SHIPMENT: new Map([
    ['DISPATCHED', 'Despachó el envío #'],
    ['COUNTED_WITH_DIFFERENCES', 'Contó otra cantidad en el envío #'],
    ['RECEIVED', 'Recibió el envío #'],
    ['DIFFERENCE_ACCEPTED', 'Aceptó la diferencia del envío #'],
    ['DIFFERENCE_REJECTED', 'Pidió contar de nuevo el envío #'],
    ['REJECTED', 'Rechazó el envío #'],
    ['CANCELLED', 'Canceló el envío #'],
  ]),
  PURCHASE: new Map([
    ['SENT', 'Mandó el pedido #'],
    ['MODIFIED', 'Cambió el pedido #'],
    ['ADJUSTED', 'Bajó cantidades del pedido #'],
    ['ADJUSTMENT_CONFIRMED', 'Confirmó el cambio del pedido #'],
    ['ACCEPTED', 'Aceptó el pedido #'],
    ['PUT_ON_HOLD', 'Puso en espera el pedido #'],
    ['DISPATCHED', 'Despachó el pedido #'],
    ['REJECTED', 'Rechazó el pedido #'],
    ['CANCELLED', 'Canceló el pedido #'],
  ]),
  MOVEMENT: new Map([
    ['INITIAL_STOCK', 'Cargó el stock inicial de #'],
    ['INBOUND', 'Sumó stock de #'],
    ['OUTBOUND', 'Restó stock de #'],
    ['CORRECTION', 'Corrigió #'],
    ['SHIPMENT_DISPATCHED', 'Mandó # en un envío'],
    ['SHIPMENT_RECEIVED', 'Recibió # en un envío'],
    ['SHIPMENT_RETURNED', 'Volvió # de un envío'],
  ]),
};
const UNKNOWN = {
  SHIPMENT: 'Cambió el envío #',
  PURCHASE: 'Cambió el pedido #',
  MOVEMENT: 'Cambió #',
};

function sentenceOf({ type, action, targetId, product, quantity, oldPrice, newPrice }: Done) {
  if (type === 'PRICE') {
    const prices = [oldPrice, newPrice].filter((price) => price !== null).map(moneyText);
    return `${product}: ${prices.join(' a ')}`;
  }
  const [before, after] = (SENTENCES[type].get(action) ?? UNKNOWN[type]).split('#');
  // Only a correction goes both ways. In the rest the verb already says it.
  const units = action === 'CORRECTION' ? quantity! : Math.abs(quantity ?? 0);
  return type === 'MOVEMENT'
    ? `${before}${product}${after}: ${unitsText(units)}`
    : `${before}${targetId}${after}`;
}

export const whatOf = (done: Done): string =>
  sentenceOf(done) + (done.reason ? ` «${done.reason}»` : '');

export const whoOf = ({ user, otherCompany }: Done): string => otherCompany ?? user ?? '';
