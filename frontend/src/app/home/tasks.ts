import { moneyText, whenText } from '../core/formats';

/** What both lists have in common. */
export interface Pending {
  id: number;
  otherCompany: string;
  total: number | null;
  createdAt: string;
}

/** Something that waits for somebody. They are the same lists of always, filtered. */
export interface Task {
  what: string;
  /** What the link does. */
  action: string;
  list: 'purchases' | 'shipments';
  side: 'BOUGHT' | 'SOLD' | 'SENT' | 'RECEIVED';
  status: string;
  /** After the number, to go straight to the screen that does it. */
  screen?: string;
  /** Another company has to do it. */
  others?: true;
}

export const BUYING: Task[] = [
  {
    ...{ what: 'Contar lo que llegó', action: 'Contar', screen: 'count' },
    ...{ list: 'shipments', side: 'RECEIVED', status: 'IN_TRANSIT' },
  },
  {
    ...{ what: 'Confirmar un cambio', action: 'Ver el cambio' },
    ...{ list: 'purchases', side: 'BOUGHT', status: 'ADJUSTED' },
  },
  {
    ...{ what: 'Corregir un pedido en espera', action: 'Corregir' },
    ...{ list: 'purchases', side: 'BOUGHT', status: 'ON_HOLD' },
  },
  {
    ...{ what: 'Pedido mandado', action: 'Ver', others: true },
    ...{ list: 'purchases', side: 'BOUGHT', status: 'SENT' },
  },
];

export const SELLING: Task[] = [
  {
    ...{ what: 'Responder un pedido', action: 'Responder' },
    ...{ list: 'purchases', side: 'SOLD', status: 'SENT' },
  },
  {
    ...{ what: 'Despachar', action: 'Despachar' },
    ...{ list: 'purchases', side: 'SOLD', status: 'ACCEPTED' },
  },
  {
    ...{ what: 'Revisar una diferencia', action: 'Revisar' },
    ...{ list: 'shipments', side: 'SENT', status: 'WITH_DIFFERENCES' },
  },
];

export const nameOf = ({ list }: Task, { id }: Pending): string =>
  `${list === 'purchases' ? 'Pedido' : 'Envío'} ${id}`;

export const detailOf = ({ list }: Task, { total, createdAt }: Pending): string => {
  const when = whenText(createdAt).toLowerCase();
  return list === 'purchases' ? `${moneyText(total ?? 0)}, ${when}` : `Salió ${when}`;
};
