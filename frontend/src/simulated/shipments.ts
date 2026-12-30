import { Data, Event, Person, Product, Shipment, ShipmentLine } from './data';
import { moveStock, mustReach } from './products';
import { Answer, Call, Operation, Refusal, TEAM, nextId, pageOf, wrong } from './server';

type Side = 'origin' | 'destination';

interface Wanted {
  productId: number;
  quantity: number;
}

export const eventOf = (
  data: Data,
  { name }: Person,
  type: string,
  reason: string | null = null,
): Event => ({
  ...{ id: nextId(data), type, user: name, reason },
  createdAt: new Date().toISOString(),
});

export const nameOf = (data: Data, companyId: number) =>
  data.companies.find(({ id }) => id === companyId)!.name;

export const isSuspended = (data: Data, companyId: number) =>
  data.companies.find(({ id }) => id === companyId)!.suspended;

/** After a difference is accepted, what counts is what arrived. */
const totalOf = ({ status, lines }: Shipment): number | null => {
  const quantity = (line: ShipmentLine) =>
    status === 'RECEIVED' ? (line.receivedQuantity ?? 0) : line.sentQuantity;
  return lines.some(({ unitPrice }) => unitPrice !== null)
    ? lines.reduce((total, line) => total + (line.unitPrice ?? 0) * quantity(line), 0)
    : null;
};

/** By what was joined before, or by the barcode. Never by the name. */
function ownProduct(data: Data, companyId: number, line: ShipmentLine): Product | undefined {
  const match = data.matches.find(
    (other) => other.companyId === companyId && other.supplierProductId === line.productId,
  );
  return data.products.find(
    (product) =>
      product.companyId === companyId &&
      (product.id === match?.productId || (!!line.barcode && product.barcode === line.barcode)),
  );
}

function answer(data: Data, companyId: number, shipment: Shipment): object {
  const { originId, destinationId, status, lines, ...rest } = shipment;
  const sent = originId === companyId;
  // Nothing can be done with a suspended company until it comes back.
  const actions = isSuspended(data, sent ? destinationId : originId)
    ? []
    : {
        IN_TRANSIT: sent ? [] : ['count', 'reject'],
        WITH_DIFFERENCES: sent ? ['accept-difference', 'reject-difference'] : [],
        RECEIVED: [],
        REJECTED: [],
      }[status];
  return {
    ...rest,
    ...{ status, actions, side: sent ? 'SENT' : 'RECEIVED', total: totalOf(shipment) },
    ...{ origin: nameOf(data, originId), destination: nameOf(data, destinationId) },
    lines: lines.map(({ productId, ...line }) => ({
      ...line,
      ownName: sent ? null : (ownProduct(data, companyId, { productId, ...line })?.name ?? null),
    })),
  };
}

/** Of others: it does not exist. Of mine but from the wrong side: not allowed. */
function find({ data, company, ids, body }: Call, side?: Side, status?: string): Shipment {
  const shipment = data.shipments.find(
    ({ id, originId, destinationId }) =>
      id === ids[0] && [originId, destinationId].includes(company.id),
  );
  if (!shipment) {
    throw new Refusal(404, 'NOT_FOUND');
  }
  if (side && shipment[`${side}Id`] !== company.id) {
    throw new Refusal(403, 'NOT_ALLOWED');
  }
  const other = side === 'origin' ? shipment.destinationId : shipment.originId;
  if (side && isSuspended(data, other)) {
    throw new Refusal(409, 'OTHER_COMPANY_SUSPENDED');
  }
  if (side && shipment.version !== body.version) {
    throw new Refusal(409, 'VERSION_CONFLICT');
  }
  if (status && shipment.status !== status) {
    throw new Refusal(409, 'INVALID_STATUS');
  }
  return shipment;
}

const productOf = (data: Data, { productId }: ShipmentLine) =>
  data.products.find(({ id }) => id === productId)!;

export function reasonOf({ body }: Call): string {
  if (!body.reason?.trim()) {
    throw wrong('reason', 'Escribí el motivo');
  }
  return body.reason.trim();
}

function change(call: Call, shipment: Shipment, status: Shipment['status'], event: Event): object {
  shipment.status = status;
  shipment.version++;
  shipment.events.push(event);
  return answer(call.data, call.company.id, shipment);
}

/** Adds what arrived to who receives. What they did not have is added to their products. */
function enter({ data, me }: Call, { destinationId, lines }: Shipment): void {
  for (const line of lines.filter(({ receivedQuantity }) => receivedQuantity)) {
    let product = ownProduct(data, destinationId, line);
    if (!product) {
      const id = nextId(data);
      product = {
        ...{ id, companyId: destinationId, code: `N-${id}`, name: line.name },
        ...{ barcode: line.barcode, stock: 0, reserved: 0, price: null },
        ...{ published: false, version: 0 },
      };
      data.products.push(product);
      data.matches.push({
        ...{ companyId: destinationId, supplierProductId: line.productId, productId: id },
      });
    }
    moveStock(data, product, 'SHIPMENT_RECEIVED', line.receivedQuantity!, me.name);
  }
}

/** What the server refuses before looking anything up. */
function mustBeWellWritten(companyId: number, destinationId: number, lines: Wanted[]): void {
  if (!destinationId || destinationId === companyId) {
    throw wrong('destinationId', 'Elegí una empresa');
  }
  const products = new Set(lines?.map((line) => line?.productId));
  if (!lines?.length || lines.length > 100 || products.size < lines.length) {
    throw wrong('lines', 'Revisá los productos');
  }
  lines.forEach((line, i) => {
    const quantity = line?.quantity;
    if (!Number.isInteger(quantity) || quantity < 1 || quantity > 1_000_000) {
      throw wrong(`lines[${i}].quantity`, 'Revisá la cantidad');
    }
  });
}

/** As mustBeWellWritten, for what is counted. */
function mustBeWellCounted(lines: { quantity: number }[]): void {
  if (
    !lines?.length ||
    lines.some((line) => !Number.isInteger(line?.quantity) || line.quantity < 0)
  ) {
    throw wrong('lines', 'Contá todos los productos');
  }
}

/** Who receives matches by barcode: without one, each shipment would create another product. */
function mustHaveBarcode(wanted: { product: Product }[]): void {
  const productIds = wanted
    .filter(({ product }) => !product.barcode)
    .map(({ product }) => product.id)
    .sort((a, b) => a - b);
  if (productIds.length) {
    throw new Refusal(409, 'BARCODE_REQUIRED', { data: { productIds } });
  }
}

/** Takes it out of the stock of who sends, all or nothing. */
export function dispatch(
  { data, me }: Call,
  destinationId: number,
  wanted: { product: Product; quantity: number; unitPrice: number | null }[],
  purchaseId: number | null = null,
): Shipment {
  mustHaveBarcode(wanted);
  mustReach(wanted);
  const shipment: Shipment = {
    ...{ id: nextId(data), originId: me.companyId!, destinationId, status: 'IN_TRANSIT' },
    ...{ purchaseId, version: 0, createdAt: new Date().toISOString() },
    lines: wanted.map(({ product, quantity, unitPrice }) => ({
      ...{ id: nextId(data), productId: product.id, name: product.name },
      ...{ barcode: product.barcode, unitPrice, sentQuantity: quantity },
      ...{ receivedQuantity: null, differenceReason: null },
    })),
    events: [eventOf(data, me, 'DISPATCHED')],
  };
  wanted.forEach(({ product, quantity }) =>
    moveStock(data, product, 'SHIPMENT_DISPATCHED', -quantity, me.name),
  );
  data.shipments.push(shipment);
  return shipment;
}

export const SHIPMENTS: Operation[] = [
  {
    method: 'GET',
    path: '/shipments',
    roles: TEAM,
    run: ({ data, company, params }) => {
      const [side, status] = [params.get('side'), params.get('status')];
      const q = (params.get('q') ?? '').toLowerCase();
      const rows = data.shipments
        .filter(
          ({ originId, destinationId }) =>
            (originId === company.id && side !== 'RECEIVED') ||
            (destinationId === company.id && side !== 'SENT'),
        )
        .filter((shipment) => !status || shipment.status === status)
        .map((shipment) => {
          const { id, originId, destinationId, purchaseId, createdAt } = shipment;
          const other = originId === company.id ? destinationId : originId;
          return {
            ...{ id, purchaseId, createdAt, status: shipment.status },
            ...{ otherCompany: nameOf(data, other), total: totalOf(shipment) },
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
    path: '/shipments/:id',
    roles: TEAM,
    run: (call) => answer(call.data, call.company.id, find(call)),
  },
  {
    method: 'POST',
    path: '/shipments',
    roles: TEAM,
    sells: true,
    key: true,
    run: (call) => {
      const { data, company, body } = call;
      mustBeWellWritten(company.id, body.destinationId, body.lines);
      // A suspended company is answered as one that does not exist.
      const destination = data.companies.find(
        ({ id, suspended }) => id === body.destinationId && !suspended,
      );
      if (!destination) {
        throw new Refusal(404, 'NOT_FOUND');
      }
      const wanted = body.lines.map(({ productId, quantity }: Wanted) => {
        const product = data.products.find(
          ({ id, companyId }) => id === productId && companyId === company.id,
        );
        if (!product) {
          throw new Refusal(404, 'NOT_FOUND');
        }
        return { product, quantity, unitPrice: product.price };
      });
      return new Answer(201, answer(data, company.id, dispatch(call, destination.id, wanted)));
    },
  },
  {
    method: 'POST',
    path: '/shipments/:id/count',
    roles: TEAM,
    run: (call) => {
      mustBeWellCounted(call.body.lines);
      const shipment = find(call, 'destination', 'IN_TRANSIT');
      const { data, me, body } = call;
      for (const line of shipment.lines) {
        const counted = body.lines.find(({ lineId }: { lineId: number }) => lineId === line.id);
        const missing = line.sentQuantity - counted?.quantity;
        if (!(counted?.quantity >= 0) || missing < 0 || missing > 0 !== !!counted.reason) {
          throw wrong('lines', 'Contá todos los productos');
        }
        line.receivedQuantity = counted.quantity;
        line.differenceReason = counted.reason ?? null;
      }
      if (shipment.lines.some(({ differenceReason }) => differenceReason)) {
        const event = eventOf(data, me, 'COUNTED_WITH_DIFFERENCES');
        return change(call, shipment, 'WITH_DIFFERENCES', event);
      }
      enter(call, shipment);
      return change(call, shipment, 'RECEIVED', eventOf(data, me, 'RECEIVED'));
    },
  },
  {
    method: 'POST',
    path: '/shipments/:id/accept-difference',
    roles: TEAM,
    run: (call) => {
      const shipment = find(call, 'origin', 'WITH_DIFFERENCES');
      const { data, me } = call;
      enter(call, shipment);
      for (const line of shipment.lines) {
        const back = line.sentQuantity - line.receivedQuantity!;
        if (back) {
          moveStock(data, productOf(data, line), 'SHIPMENT_RETURNED', back, me.name);
        }
      }
      return change(call, shipment, 'RECEIVED', eventOf(data, me, 'DIFFERENCE_ACCEPTED'));
    },
  },
  {
    method: 'POST',
    path: '/shipments/:id/reject-difference',
    roles: TEAM,
    run: (call) => {
      // A badly written request is refused before looking anything up.
      const reason = reasonOf(call);
      const shipment = find(call, 'origin', 'WITH_DIFFERENCES');
      const event = eventOf(call.data, call.me, 'DIFFERENCE_REJECTED', reason);
      return change(call, shipment, 'IN_TRANSIT', event);
    },
  },
  {
    method: 'POST',
    path: '/shipments/:id/reject',
    roles: TEAM,
    run: (call) => {
      const reason = reasonOf(call);
      const shipment = find(call, 'destination', 'IN_TRANSIT');
      const { data, me } = call;
      const event = eventOf(data, me, 'REJECTED', reason);
      shipment.lines.forEach((line) =>
        moveStock(data, productOf(data, line), 'SHIPMENT_RETURNED', line.sentQuantity, me.name),
      );
      return change(call, shipment, 'REJECTED', event);
    },
  },
];
