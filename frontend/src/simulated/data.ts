import { Role } from '../app/core/session';

/** What the simulated server remembers. Everything is made up. */
export interface Data {
  lastId: number;
  /** Who is signed in, and who only wrote their password. */
  signedIn: number | null;
  halfSignedIn: number | null;
  companies: Company[];
  people: Person[];
  invitations: { token: string; companyId: number; email: string; role: Role }[];
  products: Product[];
  movements: Movement[];
  prices: Price[];
  shipments: Shipment[];
  /** The own product of each one received, once it is known. */
  matches: { companyId: number; supplierProductId: number; productId: number }[];
  /** The answers already given, by key. */
  answered: Record<string, { sent: string; status: number; body: unknown }>;
}

export interface Company {
  id: number;
  name: string;
  cuit: string;
  type: string;
  sells: boolean;
  delivers: boolean;
  suspended: boolean;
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

const daysAgo = (days: number) => new Date(Date.now() - days * 24 * 60 * 60 * 1000).toISOString();

export function initialData(): Data {
  const company = (id: number, name: string, cuit: string, type: string, sells: boolean) => ({
    ...{ id, name, cuit, type, sells },
    delivers: sells,
    suspended: false,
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
    invitations: [{ token: 'demo', companyId: 2, email: 'marta@kiosco.example', role: 'OPERATOR' }],
    products: [
      product(10, 1, 'G-225', 'Gaseosa cola 2,25 L', '7791234500062', 300, 10, 1500, true),
      product(11, 1, 'A-03', 'Alfajor triple', '7791234500031', 1260, 0, 800, true),
      product(12, 1, 'F-10', 'Fiambre por kilo', null, 12, 0, null, false),
      product(20, 2, '017', 'Coca grande', '7791234500062', 14, 0, 2300, false),
      product(21, 2, '004', 'Aceitunas 200 g', '7791234500017', 6, 0, 1700, false),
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
        ...{ id: 51, originId: 1, destinationId: 2, status: 'RECEIVED', purchaseId: null },
        ...{ version: 1, createdAt: daysAgo(6), lines: [line(5, 10, 12, 12)] },
        events: [
          event(4, 'DISPATCHED', 'Carla Muestra', 6),
          event(5, 'RECEIVED', 'Pedro Prueba', 5),
        ],
      },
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
