import { CatalogChange, Data, Movement, Product } from './data';
import {
  Answer,
  Call,
  MANAGERS,
  Operation,
  Refusal,
  TEAM,
  nextId,
  pageOf,
  seenBy,
  wrong,
} from './server';

const answer = ({ companyId, ...product }: Product) => ({
  ...product,
  available: product.stock - product.reserved,
});

/** Another company's product does not exist for this one. */
function find({ data, company, ids }: Call): Product {
  const product = data.products.find(
    ({ id, companyId }) => id === ids[0] && companyId === company.id,
  );
  if (!product) {
    throw new Refusal(404, 'NOT_FOUND');
  }
  return product;
}

function checkVersion(product: Product, version: number): void {
  if (product.version !== version) {
    throw new Refusal(409, 'VERSION_CONFLICT');
  }
}

/** Old products can lack it, but nobody saves one without it. */
function checkBarcode({ barcode }: Product): void {
  if (!barcode?.trim()) {
    throw wrong('barcode', 'Falta el código de barras');
  }
}

function checkRepeated(data: Data, companyId: number, body: Product, id?: number): void {
  const others = data.products.filter((other) => other.companyId === companyId && other.id !== id);
  if (others.some(({ code }) => code === body.code.trim())) {
    throw new Refusal(409, 'CODE_TAKEN');
  }
  if (others.some(({ barcode }) => barcode === body.barcode)) {
    throw new Refusal(409, 'BARCODE_TAKEN');
  }
}

function setPrice(data: Data, product: Product, newPrice: number, user: string): void {
  data.prices.push({
    ...{ id: nextId(data), productId: product.id, oldPrice: product.price, newPrice, user },
    createdAt: new Date().toISOString(),
  });
  if (product.published && product.price !== newPrice) {
    announce(data, product, 'PRICE', product.price, newPrice);
  }
  product.price = newPrice;
}

/** The networks of the company hear of it. Never of its stock. */
function announce(
  data: Data,
  { companyId, name }: Product,
  type: CatalogChange['type'],
  oldPrice: number | null,
  newPrice: number | null,
): void {
  const createdAt = new Date().toISOString();
  data.changes.push({
    ...{ id: nextId(data), companyId, type, product: name, oldPrice, newPrice, createdAt },
  });
}

/** Every change of stock leaves its movement. */
export function moveStock(
  data: Data,
  product: Product,
  type: string,
  quantity: number,
  user: string,
  reason: string | null = null,
): Movement {
  product.stock += quantity;
  const movement = {
    ...{ id: nextId(data), productId: product.id, type, quantity, reason, user },
    ...{ resultingStock: product.stock, createdAt: new Date().toISOString() },
  };
  data.movements.push(movement);
  return movement;
}

const newestFirst = <T extends { id: number; productId: number }>(rows: T[], { id }: Product) =>
  rows
    .filter(({ productId }) => productId === id)
    .sort((a, b) => b.id - a.id)
    .map(({ productId, ...row }) => row);

/** All or nothing. Says what is left of each product that does not reach, as the server does. */
export function mustReach(wanted: { product: Product; quantity: number }[]): void {
  const products = wanted
    .map(({ product, quantity }) => ({
      ...{ productId: product.id, requested: quantity },
      available: product.stock - product.reserved,
    }))
    .filter(({ requested, available }) => requested > available);
  if (products.length) {
    throw new Refusal(409, 'NOT_ENOUGH_STOCK', { data: { products } });
  }
}

export const PRODUCTS: Operation[] = [
  {
    method: 'GET',
    path: '/products',
    roles: TEAM,
    run: ({ data, company, params }) => {
      const q = (params.get('q') ?? '').toLowerCase();
      const withoutStock = params.get('withoutStock');
      const published = params.get('published');
      const [field, direction] = (params.get('sort') ?? 'name,asc').split(',');
      const rows = data.products
        .filter(({ companyId }) => companyId === company.id)
        .filter(
          ({ name, code, barcode }) =>
            name.toLowerCase().includes(q) || code.toLowerCase().includes(q) || barcode === q,
        )
        .filter(({ stock }) => !withoutStock || (stock === 0) === (withoutStock === 'true'))
        .filter((product) => !published || product.published === (published === 'true'))
        .sort((a, b) => {
          const [x, y] = [a, b].map((product) => product[field as 'name' | 'stock'] ?? 0);
          const order = typeof x === 'string' ? x.localeCompare(String(y)) : x - Number(y);
          return (direction === 'desc' ? -order : order) || a.id - b.id;
        });
      return pageOf(rows.map(answer), params);
    },
  },
  { method: 'GET', path: '/products/:id', roles: TEAM, run: (call) => answer(find(call)) },
  {
    method: 'POST',
    path: '/products',
    roles: TEAM,
    run: ({ data, company, me, body }) => {
      checkBarcode(body);
      checkRepeated(data, company.id, body);
      const stock = body.initialStock ?? 0;
      const product: Product = {
        ...{ id: nextId(data), companyId: company.id, code: body.code.trim() },
        ...{ name: body.name.trim(), barcode: body.barcode, stock, reserved: 0 },
        ...{ price: null, published: false, version: 0 },
      };
      data.products.push(product);
      if (body.price) {
        setPrice(data, product, body.price, me.name);
      }
      if (stock) {
        data.movements.push({
          ...{ id: nextId(data), productId: product.id, type: 'INITIAL_STOCK', quantity: stock },
          ...{ resultingStock: stock, reason: null, user: me.name },
          createdAt: new Date().toISOString(),
        });
      }
      return new Answer(201, answer(product));
    },
  },
  {
    method: 'PUT',
    path: '/products/:id',
    roles: TEAM,
    run: (call) => {
      const product = find(call);
      const { data, company, body } = call;
      checkBarcode(body);
      checkVersion(product, body.version);
      checkRepeated(data, company.id, body, product.id);
      Object.assign(product, {
        ...{ code: body.code.trim(), name: body.name.trim(), barcode: body.barcode },
        version: product.version + 1,
      });
      return answer(product);
    },
  },
  {
    method: 'PUT',
    path: '/products/:id/price',
    roles: TEAM,
    run: (call) => {
      const product = find(call);
      const { data, me, body } = call;
      if (!(body.price > 0)) {
        throw wrong('price', 'Tiene que ser mayor a cero');
      }
      checkVersion(product, body.version);
      if (body.price !== product.price) {
        setPrice(data, product, body.price, me.name);
        product.version++;
      }
      return answer(product);
    },
  },
  {
    method: 'PUT',
    path: '/products/:id/publication',
    roles: TEAM,
    run: (call) => {
      const product = find(call);
      const { company, body } = call;
      // To stop offering is always possible.
      if (body.published && !company.sells) {
        throw new Refusal(403, 'COMPANY_DOES_NOT_SELL');
      }
      checkVersion(product, body.version);
      if (body.published && product.price === null) {
        throw new Refusal(409, 'PRICE_REQUIRED');
      }
      if (product.published !== body.published) {
        const { price } = product;
        const now = body.published;
        announce(
          call.data,
          product,
          now ? 'PUBLISHED' : 'WITHDRAWN',
          now ? null : price,
          now ? price : null,
        );
      }
      product.published = body.published;
      product.version++;
      return answer(product);
    },
  },
  {
    method: 'POST',
    path: '/products/:id/movements',
    roles: TEAM,
    key: true,
    run: (call) => {
      const product = find(call);
      const { data, me, body } = call;
      if (!Number.isInteger(body.quantity) || body.quantity < 1) {
        throw wrong('quantity', 'Tiene que ser mayor a cero');
      }
      const out = body.type === 'OUTBOUND';
      if (out) {
        mustReach([{ product, quantity: body.quantity }]);
      }
      const quantity = out ? -body.quantity : body.quantity;
      return new Answer(201, moveStock(data, product, body.type, quantity, me.name, body.reason));
    },
  },
  {
    method: 'POST',
    path: '/products/:id/corrections',
    roles: MANAGERS,
    key: true,
    run: (call) => {
      const product = find(call);
      const { data, me, body } = call;
      if (!body.reason?.trim()) {
        throw wrong('reason', 'Escribí el motivo');
      }
      if (body.seenStock !== product.stock) {
        throw new Refusal(409, 'STOCK_CHANGED', { data: { stock: product.stock } });
      }
      checkVersion(product, body.version);
      if (body.newStock < product.reserved) {
        throw new Refusal(409, 'BELOW_RESERVED');
      }
      const quantity = body.newStock - product.stock;
      product.version++;
      return new Answer(
        201,
        moveStock(data, product, 'CORRECTION', quantity, me.name, body.reason),
      );
    },
  },
  {
    method: 'GET',
    path: '/products/:id/movements',
    roles: TEAM,
    run: (call) => {
      const rows = newestFirst(call.data.movements, find(call));
      return pageOf(
        rows.map((row) => seenBy(call, row)),
        call.params,
      );
    },
  },
  {
    method: 'GET',
    path: '/products/:id/price-changes',
    roles: TEAM,
    run: (call) => pageOf(newestFirst(call.data.prices, find(call)), call.params),
  },
];
