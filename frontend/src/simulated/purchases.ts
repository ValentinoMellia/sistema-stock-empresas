import { Data, Purchase, PurchaseLine } from './data';
import { Answer, Call, Operation, Refusal, TEAM, nextId, pageOf, wrong } from './server';
import { mustReach } from './products';
import { dispatch, eventOf, nameOf, reasonOf } from './shipments';

type Side = 'buyer' | 'supplier';
type Status = Purchase['status'];

/** What each side can do in each status. The names are the end of each address. */
const ACTIONS: Record<Status, Record<Side, string[]>> = {
  SENT: { buyer: ['lines', 'cancel'], supplier: ['accept', 'adjust', 'reject', 'cancel'] },
  ADJUSTED: { buyer: ['confirm-adjustment', 'cancel'], supplier: ['cancel'] },
  ACCEPTED: { buyer: ['cancel'], supplier: ['dispatch', 'hold', 'cancel'] },
  ON_HOLD: { buyer: ['lines', 'cancel'], supplier: ['cancel'] },
  DISPATCHED: { buyer: [], supplier: [] },
  REJECTED: { buyer: [], supplier: [] },
  CANCELLED: { buyer: [], supplier: [] },
};

const quantityOf = ({ acceptedQuantity, requestedQuantity }: PurchaseLine) =>
  acceptedQuantity ?? requestedQuantity;

const totalOf = ({ lines }: Purchase) =>
  lines.reduce((total, line) => total + line.unitPrice * quantityOf(line), 0);

const shipmentOf = (data: Data, { id }: Purchase) =>
  data.shipments.find(({ purchaseId }) => purchaseId === id);

const sideOf = ({ company }: Call, { buyerId }: Purchase): Side =>
  buyerId === company.id ? 'buyer' : 'supplier';

function answer(call: Call, purchase: Purchase): object {
  const { data } = call;
  const { buyerId, events, lines, ...rest } = purchase;
  const side = sideOf(call, purchase);
  const shipment = shipmentOf(data, purchase);
  const other = side === 'buyer' ? purchase.supplierId : buyerId;
  // Nothing can be done with a suspended company until it comes back.
  const { suspended } = data.companies.find(({ id }) => id === other)!;
  return {
    ...rest,
    ...{ side: side === 'buyer' ? 'BOUGHT' : 'SOLD', total: totalOf(purchase) },
    ...{ buyer: nameOf(data, buyerId), supplier: nameOf(data, purchase.supplierId) },
    shipment: shipment ? { id: shipment.id, status: shipment.status } : null,
    actions: suspended ? [] : ACTIONS[purchase.status][side],
    lines: lines.map((line) => {
      const { stock, reserved } = productOf(data, line);
      return side === 'supplier'
        ? { ...line, stock, available: stock - reserved }
        : { ...line, stock: null, available: null };
    }),
    events: [...events, ...(shipment?.events ?? [])],
  };
}

/** Of others: it does not exist. */
function find({ data, company, ids }: Call): Purchase {
  const purchase = data.purchases.find(
    ({ id, buyerId, supplierId }) => id === ids[0] && [buyerId, supplierId].includes(company.id),
  );
  if (!purchase) {
    throw new Refusal(404, 'NOT_FOUND');
  }
  return purchase;
}

/** The purchase, if this side can do this to it now. */
function findTo(action: string, call: Call): Purchase {
  const { data, body } = call;
  const purchase = find(call);
  const side = sideOf(call, purchase);
  if (!Object.values(ACTIONS).some((sides) => sides[side].includes(action))) {
    throw new Refusal(403, 'NOT_ALLOWED');
  }
  const other = side === 'buyer' ? purchase.supplierId : purchase.buyerId;
  if (data.companies.find(({ id }) => id === other)!.suspended) {
    throw new Refusal(409, 'OTHER_COMPANY_SUSPENDED');
  }
  if (action !== 'dispatch' && purchase.version !== body.version) {
    throw new Refusal(409, 'VERSION_CONFLICT');
  }
  if (!ACTIONS[purchase.status][side].includes(action)) {
    throw new Refusal(409, 'INVALID_STATUS');
  }
  return purchase;
}

/** The lines of a purchase, with the prices that the buyer saw and nothing hidden. */
function linesOf({ data, body }: Call, supplierId: number): PurchaseLine[] {
  const wanted: { productId: number; quantity: number; seenPrice: number }[] = body.lines ?? [];
  if (!wanted.length || wanted.some(({ quantity }) => !(quantity > 0))) {
    throw wrong('lines', 'Elegí al menos un producto');
  }
  const found = wanted.map((line) => ({
    ...line,
    product: data.products.find(
      ({ id, companyId, published }) =>
        id === line.productId && companyId === supplierId && published,
    ),
  }));
  const productIds = found.filter(({ product }) => !product).map(({ productId }) => productId);
  if (productIds.length) {
    throw new Refusal(409, 'PRODUCT_UNAVAILABLE', { data: { productIds } });
  }
  const prices = found
    .filter(({ product, seenPrice }) => product!.price !== seenPrice)
    .map(({ productId, seenPrice, product }) => ({
      ...{ productId, seenPrice, currentPrice: product!.price },
    }));
  if (prices.length) {
    throw new Refusal(409, 'PRICE_CHANGED', { data: { prices } });
  }
  return found.map(({ product, quantity }) => ({
    ...{ id: nextId(data), productId: product!.id, name: product!.name },
    ...{ barcode: product!.barcode, unitPrice: product!.price! },
    ...{ requestedQuantity: quantity, acceptedQuantity: null },
  }));
}

const productOf = (data: Data, { productId }: PurchaseLine) =>
  data.products.find(({ id }) => id === productId)!;

/** Keeps the quantities for this purchase, all or nothing. */
function reserve(data: Data, lines: PurchaseLine[], quantities: number[]): void {
  mustReach(lines.map((line, i) => ({ product: productOf(data, line), quantity: quantities[i] })));
  lines.forEach((line, i) => {
    productOf(data, line).reserved += quantities[i];
    line.acceptedQuantity = quantities[i];
  });
}

/** Only what is accepted or adjusted has something reserved. */
function release(data: Data, { status, lines }: Purchase): void {
  if (status === 'ACCEPTED' || status === 'ADJUSTED') {
    lines.forEach((line) => (productOf(data, line).reserved -= line.acceptedQuantity ?? 0));
  }
}

function change(
  call: Call,
  purchase: Purchase,
  status: Status,
  type: string = status,
  reason: string | null = null,
): object {
  purchase.status = status;
  purchase.version++;
  purchase.events.push(eventOf(call.data, call.me, type, reason));
  return answer(call, purchase);
}

const action = (name: string, run: Operation['run'], sells = false): Operation => ({
  ...{ method: 'POST', path: `/purchases/:id/${name}`, roles: TEAM, sells, run },
});

export const PURCHASES: Operation[] = [
  {
    method: 'GET',
    path: '/purchases',
    roles: TEAM,
    run: ({ data, company, params }) => {
      const [side, status] = [params.get('side'), params.get('status')];
      const q = (params.get('q') ?? '').toLowerCase();
      const rows = data.purchases
        .filter(
          ({ buyerId, supplierId }) =>
            (buyerId === company.id && side !== 'SOLD') ||
            (supplierId === company.id && side !== 'BOUGHT'),
        )
        .filter((purchase) => !status || purchase.status === status)
        .map((purchase) => {
          const { id, buyerId, supplierId, createdAt } = purchase;
          const otherCompany = nameOf(data, buyerId === company.id ? supplierId : buyerId);
          return {
            ...{ id, otherCompany, createdAt, status: purchase.status, total: totalOf(purchase) },
            shipmentStatus: shipmentOf(data, purchase)?.status ?? null,
          };
        })
        .filter(({ id, otherCompany }) => otherCompany.toLowerCase().includes(q) || `${id}` === q)
        .sort((a, b) => b.createdAt.localeCompare(a.createdAt) || b.id - a.id);
      if (params.get('sort') === 'createdAt,asc') {
        rows.reverse();
      }
      return pageOf(rows, params);
    },
  },
  {
    method: 'GET',
    path: '/purchases/:id',
    roles: TEAM,
    run: (call) => answer(call, find(call)),
  },
  {
    method: 'POST',
    path: '/purchases',
    roles: TEAM,
    key: true,
    run: (call) => {
      const { data, me, company, body } = call;
      const supplier = data.companies.find(({ id }) => id === body.supplierId);
      if (body.supplierId === company.id) {
        throw wrong('supplierId', 'Tiene que ser otra empresa');
      }
      // A suspended company does not exist for the others.
      if (!supplier || supplier.suspended) {
        throw new Refusal(404, 'NOT_FOUND');
      }
      if (!supplier.sells) {
        throw wrong('supplierId', 'Esta empresa no vende a otras');
      }
      const purchase: Purchase = {
        ...{ id: nextId(data), buyerId: company.id, supplierId: supplier.id, status: 'SENT' },
        ...{ version: 0, createdAt: new Date().toISOString() },
        lines: linesOf(call, supplier.id),
        events: [eventOf(data, me, 'SENT')],
      };
      data.purchases.push(purchase);
      return new Answer(201, answer(call, purchase));
    },
  },
  {
    method: 'PUT',
    path: '/purchases/:id/lines',
    roles: TEAM,
    run: (call) => {
      const purchase = findTo('lines', call);
      purchase.lines = linesOf(call, purchase.supplierId);
      return change(call, purchase, 'SENT', 'MODIFIED');
    },
  },
  action(
    'accept',
    (call) => {
      const purchase = findTo('accept', call);
      const { lines } = purchase;
      const quantities = lines.map(({ requestedQuantity }) => requestedQuantity);
      reserve(call.data, lines, quantities);
      return change(call, purchase, 'ACCEPTED');
    },
    true,
  ),
  action(
    'adjust',
    (call) => {
      const purchase = findTo('adjust', call);
      const given: { productId: number; quantity: number }[] = call.body.lines ?? [];
      const quantities = purchase.lines.map(({ productId, requestedQuantity }) => {
        const quantity = given.find((line) => line.productId === productId)?.quantity ?? -1;
        if (quantity < 0 || quantity > requestedQuantity) {
          throw wrong('lines', 'Revisá las cantidades');
        }
        return quantity;
      });
      if (!quantities.some((quantity) => quantity)) {
        throw wrong('lines', 'Si no podés mandar nada, rechazá el pedido');
      }
      reserve(call.data, purchase.lines, quantities);
      return change(call, purchase, 'ADJUSTED');
    },
    true,
  ),
  action('confirm-adjustment', (call) =>
    change(call, findTo('confirm-adjustment', call), 'ACCEPTED', 'ADJUSTMENT_CONFIRMED'),
  ),
  action(
    'reject',
    (call) => {
      const purchase = findTo('reject', call);
      return change(call, purchase, 'REJECTED', 'REJECTED', reasonOf(call));
    },
    true,
  ),
  action('cancel', (call) => {
    const purchase = findTo('cancel', call);
    const reason = reasonOf(call);
    release(call.data, purchase);
    return change(call, purchase, 'CANCELLED', 'CANCELLED', reason);
  }),
  action(
    'hold',
    (call) => {
      const purchase = findTo('hold', call);
      release(call.data, purchase);
      purchase.lines.forEach((line) => (line.acceptedQuantity = null));
      const reason = call.body.reason?.trim() || null;
      return change(call, purchase, 'ON_HOLD', 'PUT_ON_HOLD', reason);
    },
    true,
  ),
  {
    ...action(
      'dispatch',
      (call) => {
        const { data } = call;
        const purchase = findTo('dispatch', call);
        release(data, purchase);
        const wanted = purchase.lines
          .filter(({ acceptedQuantity }) => acceptedQuantity)
          .map((line) => ({
            ...{ product: productOf(data, line), quantity: line.acceptedQuantity! },
            unitPrice: line.unitPrice,
          }));
        const { id, status } = dispatch(call, purchase.buyerId, wanted, purchase.id);
        purchase.status = 'DISPATCHED';
        purchase.version++;
        return new Answer(201, { id, status });
      },
      true,
    ),
    key: true,
  },
];
