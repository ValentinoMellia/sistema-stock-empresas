import { Role } from '../app/core/session';

/** What the simulated server remembers. Everything is made up. */
export interface Data {
  lastId: number;
  /** Who is signed in, and who only wrote their password. */
  signedIn: number | null;
  halfSignedIn: number | null;
  companies: Company[];
  people: Person[];
  invitations: Invitation[];
  products: Product[];
  movements: Movement[];
  prices: Price[];
  networks: Network[];
  members: Member[];
  /** What the networks hear of. */
  changes: CatalogChange[];
  shipments: Shipment[];
  purchases: Purchase[];
  /** The own product of each one received, once it is known. */
  matches: { companyId: number; supplierProductId: number; productId: number }[];
  /** The answers already given, by key. */
  answered: Record<string, { sent: string; status: number; body: unknown }>;
}

export interface Invitation {
  token: string;
  companyId: number;
  email: string;
  role: Role;
  expiresAt: string;
}

export interface Company {
  id: number;
  name: string;
  cuit: string;
  type: string;
  sells: boolean;
  delivers: boolean;
  suspended: boolean;
  suspensionReason: string | null;
  createdAt: string;
}

/** Without a password: this never keeps what people write in that box. */
export interface Person {
  id: number;
  companyId: number | null;
  name: string;
  email: string;
  role: Role;
  confirmed: boolean;
  active: boolean;
  twoFactor: boolean;
}

export interface Product {
  id: number;
  companyId: number;
  code: string;
  name: string;
  barcode: string | null;
  stock: number;
  reserved: number;
  price: number | null;
  published: boolean;
  version: number;
}

export interface Shipment {
  id: number;
  originId: number;
  destinationId: number;
  status: 'IN_TRANSIT' | 'WITH_DIFFERENCES' | 'RECEIVED' | 'REJECTED';
  purchaseId: number | null;
  version: number;
  createdAt: string;
  lines: ShipmentLine[];
  events: Event[];
}

export interface Purchase {
  id: number;
  buyerId: number;
  supplierId: number;
  status: 'SENT' | 'ADJUSTED' | 'ACCEPTED' | 'ON_HOLD' | 'DISPATCHED' | 'REJECTED' | 'CANCELLED';
  version: number;
  createdAt: string;
  lines: PurchaseLine[];
  events: Event[];
}

export interface PurchaseLine {
  id: number;
  productId: number;
  name: string;
  barcode: string | null;
  /** Fixed when it was sent. */
  unitPrice: number;
  requestedQuantity: number;
  /** What the supplier said they can send. It is reserved. */
  acceptedQuantity: number | null;
}

export interface ShipmentLine {
  id: number;
  productId: number;
  name: string;
  barcode: string | null;
  unitPrice: number | null;
  sentQuantity: number;
  receivedQuantity: number | null;
  differenceReason: 'MISSING' | 'DAMAGED' | null;
}

export interface Event {
  id: number;
  type: string;
  user: string;
  reason: string | null;
  createdAt: string;
}

export interface Movement {
  id: number;
  productId: number;
  type: string;
  quantity: number;
  resultingStock: number;
  reason: string | null;
  user: string;
  createdAt: string;
}

export interface Price {
  id: number;
  productId: number;
  oldPrice: number | null;
  newPrice: number;
  user: string;
  createdAt: string;
}

/** The network of a company, where it tells its changes. */
export interface Network {
  id: number;
  companyId: number;
  name: string;
}

export interface Member {
  networkId: number;
  companyId: number;
  status: 'INVITED' | 'ACTIVE' | 'REJECTED' | 'LEFT';
  since: string | null;
  lastSeenId: number;
}

export interface CatalogChange {
  id: number;
  companyId: number;
  type: 'PUBLISHED' | 'PRICE' | 'WITHDRAWN';
  product: string;
  oldPrice: number | null;
  newPrice: number | null;
  createdAt: string;
}

const daysAgo = (days: number) => new Date(Date.now() - days * 24 * 60 * 60 * 1000).toISOString();

export function initialData(): Data {
  const company = (id: number, name: string, cuit: string, type: string, sells: boolean) => ({
    ...{ id, name, cuit, type, sells },
    delivers: sells,
    suspended: false,
    suspensionReason: null,
    createdAt: daysAgo(60 - id),
  });
  const person = (
    id: number,
    companyId: number | null,
    name: string,
    email: string,
    role: Role,
  ) => ({
    ...{ id, companyId, name, email, role },
    confirmed: true,
    active: true,
    twoFactor: email === 'codigo@distribuidora.example',
  });
  const member = (
    networkId: number,
    companyId: number,
    status: Member['status'],
    lastSeenId: number,
  ): Member => ({
    ...{ networkId, companyId, status, lastSeenId },
    since: status === 'ACTIVE' ? daysAgo(20) : null,
  });
  const change = (
    id: number,
    companyId: number,
    type: CatalogChange['type'],
    product: string,
    oldPrice: number | null,
    newPrice: number | null,
    days: number,
  ): CatalogChange => ({
    ...{ id, companyId, type, product, oldPrice, newPrice, createdAt: daysAgo(days) },
  });
  const product = (
    id: number,
    companyId: number,
    code: string,
    name: string,
    barcode: string | null,
    stock: number,
    reserved: number,
    price: number | null,
    published: boolean,
  ) => ({ id, companyId, code, name, barcode, stock, reserved, price, published, version: 0 });

  const line = (
    id: number,
    productId: number,
    sentQuantity: number,
    receivedQuantity: number | null = null,
  ): ShipmentLine => ({
    ...{ id, productId, sentQuantity, receivedQuantity },
    ...(productId === 10
      ? { name: 'Gaseosa cola 2,25 L', barcode: '7791234500062', unitPrice: 1500 }
      : { name: 'Alfajor triple', barcode: '7791234500031', unitPrice: 800 }),
    differenceReason:
      receivedQuantity !== null && receivedQuantity < sentQuantity ? 'MISSING' : null,
  });
  const asked = (
    id: number,
    productId: number,
    requestedQuantity: number,
    acceptedQuantity: number | null = null,
  ): PurchaseLine => {
    const { name, barcode, unitPrice } = line(id, productId, requestedQuantity);
    return {
      ...{ id, productId, name, barcode, requestedQuantity, acceptedQuantity },
      unitPrice: unitPrice!,
    };
  };
  const event = (id: number, type: string, user: string, days: number): Event => ({
    ...{ id, type, user, reason: null, createdAt: daysAgo(days) },
  });
  const many = Array.from({ length: 24 }, (_, i) =>
    product(
      50 + i,
      1,
      `J-${100 + i}`,
      `Jugo en polvo sabor ${i + 1}`,
      null,
      i % 6 ? 40 + i : 0,
      0,
      350,
      i % 2 === 0,
    ),
  );
  return {
    lastId: 1000,
    answered: {},
    signedIn: null,
    halfSignedIn: null,
    companies: [
      company(1, 'Distribuidora del Centro', '30710000014', 'DISTRIBUTOR', true),
      company(2, 'Kiosco La Esquina', '30710000022', 'RETAILER', false),
      company(3, 'Almacén Don Pepe', '30710000030', 'RETAILER', false),
      { ...company(4, 'Mayorista del Sur', '30710000049', 'DISTRIBUTOR', true), delivers: false },
    ],
    people: [
      person(1, 1, 'Lucía Ejemplo', 'admin@distribuidora.example', 'ADMIN'),
      person(2, 1, 'Martín Ficticio', 'supervisor@distribuidora.example', 'SUPERVISOR'),
      person(3, 1, 'Carla Muestra', 'operador@distribuidora.example', 'OPERATOR'),
      person(4, 1, 'Dora Demo', 'codigo@distribuidora.example', 'OPERATOR'),
      person(5, 2, 'Pedro Prueba', 'admin@kiosco.example', 'ADMIN'),
      person(6, 3, 'Rosa Inventada', 'admin@almacen.example', 'ADMIN'),
      person(7, null, 'Sol Plataforma', 'plataforma@example.com', 'PLATFORM_ADMIN'),
    ],
    invitations: [
      {
        ...{ token: 'demo', companyId: 2, email: 'marta@kiosco.example', role: 'OPERATOR' },
        expiresAt: daysAgo(-2),
      },
    ],
    products: [
      product(10, 1, 'G-225', 'Gaseosa cola 2,25 L', '7791234500062', 300, 10, 1500, true),
      product(11, 1, 'A-03', 'Alfajor triple', '7791234500031', 1260, 12, 800, true),
      product(12, 1, 'F-10', 'Fiambre por kilo', null, 12, 0, null, false),
      product(20, 2, '017', 'Coca grande', '7791234500062', 14, 0, 2300, false),
      product(21, 2, '004', 'Aceitunas 200 g', '7791234500017', 6, 0, 1700, false),
      product(30, 4, 'Y-1', 'Yerba 1 kg', '7791234500093', 500, 0, 3200, true),
      product(31, 4, 'A-1', 'Azúcar 1 kg', '7791234500109', 800, 0, 1100, true),
      ...many,
    ],
    movements: [
      {
        ...{ id: 1, productId: 10, type: 'INBOUND', quantity: 182, resultingStock: 182 },
        ...{ reason: 'Compra a la fábrica', user: 'Martín Ficticio', createdAt: daysAgo(4) },
      },
      {
        ...{ id: 2, productId: 10, type: 'CORRECTION', quantity: -2, resultingStock: 180 },
        ...{ reason: 'Dos botellas rotas', user: 'Martín Ficticio', createdAt: daysAgo(1) },
      },
      {
        ...{ id: 3, productId: 10, type: 'INBOUND', quantity: 120, resultingStock: 300 },
        ...{ reason: 'Compra a la fábrica', user: 'Lucía Ejemplo', createdAt: daysAgo(0) },
      },
    ],
    matches: [{ companyId: 2, supplierProductId: 10, productId: 20 }],
    purchases: [
      {
        ...{ id: 128, buyerId: 2, supplierId: 1, status: 'SENT', version: 0 },
        ...{ createdAt: daysAgo(0), lines: [asked(10, 11, 24), asked(11, 10, 10)] },
        events: [event(10, 'SENT', 'Pedro Prueba', 0)],
      },
      {
        ...{ id: 127, buyerId: 2, supplierId: 1, status: 'ADJUSTED', version: 1 },
        ...{ createdAt: daysAgo(1), lines: [asked(12, 11, 24, 12)] },
        events: [event(11, 'SENT', 'Pedro Prueba', 1), event(12, 'ADJUSTED', 'Martín Ficticio', 0)],
      },
      {
        ...{ id: 126, buyerId: 2, supplierId: 1, status: 'ON_HOLD', version: 2 },
        ...{ createdAt: daysAgo(2), lines: [asked(13, 10, 40)] },
        events: [
          event(13, 'SENT', 'Pedro Prueba', 2),
          event(14, 'ACCEPTED', 'Lucía Ejemplo', 2),
          {
            ...event(15, 'PUT_ON_HOLD', 'Lucía Ejemplo', 1),
            reason: '¿Seguro que son 40? Siempre pedís 4.',
          },
        ],
      },
      {
        ...{ id: 125, buyerId: 2, supplierId: 1, status: 'ACCEPTED', version: 1 },
        ...{ createdAt: daysAgo(3), lines: [asked(14, 10, 10, 10)] },
        events: [event(16, 'SENT', 'Pedro Prueba', 3), event(17, 'ACCEPTED', 'Martín Ficticio', 2)],
      },
      {
        ...{ id: 124, buyerId: 3, supplierId: 1, status: 'SENT', version: 0 },
        ...{ createdAt: daysAgo(3), lines: [asked(15, 10, 400), asked(16, 11, 12)] },
        events: [event(18, 'SENT', 'Rosa Inventada', 3)],
      },
      {
        ...{ id: 121, buyerId: 2, supplierId: 1, status: 'DISPATCHED', version: 2 },
        ...{ createdAt: daysAgo(8), lines: [asked(17, 10, 12, 12)] },
        events: [event(19, 'SENT', 'Pedro Prueba', 8), event(20, 'ACCEPTED', 'Carla Muestra', 7)],
      },
    ],
    shipments: [
      {
        ...{ id: 57, originId: 1, destinationId: 2, status: 'IN_TRANSIT', purchaseId: null },
        ...{ version: 0, createdAt: daysAgo(0), lines: [line(1, 11, 24), line(2, 10, 10)] },
        events: [event(1, 'DISPATCHED', 'Martín Ficticio', 0)],
      },
      {
        ...{ id: 54, originId: 1, destinationId: 3, status: 'WITH_DIFFERENCES', purchaseId: null },
        ...{ version: 1, createdAt: daysAgo(1), lines: [line(3, 11, 24, 20), line(4, 10, 10, 10)] },
        events: [
          event(2, 'DISPATCHED', 'Carla Muestra', 1),
          event(3, 'COUNTED_WITH_DIFFERENCES', 'Rosa Inventada', 0),
        ],
      },
      {
        ...{ id: 51, originId: 1, destinationId: 2, status: 'RECEIVED', purchaseId: 121 },
        ...{ version: 1, createdAt: daysAgo(6), lines: [line(5, 10, 12, 12)] },
        events: [
          event(4, 'DISPATCHED', 'Carla Muestra', 6),
          event(5, 'RECEIVED', 'Pedro Prueba', 5),
        ],
      },
    ],
    networks: [
      { id: 60, companyId: 1, name: 'Avisos del Centro' },
      { id: 61, companyId: 4, name: 'Avisos del Sur' },
    ],
    members: [member(60, 2, 'ACTIVE', 71), member(60, 3, 'ACTIVE', 0), member(61, 2, 'INVITED', 0)],
    changes: [
      change(70, 1, 'PUBLISHED', 'Alfajor triple', null, 780, 6),
      change(71, 1, 'WITHDRAWN', 'Fideos 500 g', 1090, null, 5),
      change(72, 1, 'PRICE', 'Alfajor triple', 780, 800, 1),
      change(73, 1, 'PRICE', 'Gaseosa cola 2,25 L', 1350, 1500, 0),
      change(74, 4, 'PRICE', 'Yerba 1 kg', 3000, 3200, 0),
    ],
    prices: [
      {
        ...{ id: 1, productId: 10, oldPrice: null, newPrice: 1350 },
        ...{ user: 'Martín Ficticio', createdAt: daysAgo(25) },
      },
      {
        ...{ id: 2, productId: 10, oldPrice: 1350, newPrice: 1500 },
        ...{ user: 'Lucía Ejemplo', createdAt: daysAgo(0) },
      },
    ],
  };
}
