import { Data, Product } from './data';
import { Answer, Call, Operation, Refusal, TEAM, nextId, pageOf } from './server';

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

function checkRepeated(data: Data, companyId: number, body: Product, id?: number): void {
  const others = data.products.filter((other) => other.companyId === companyId && other.id !== id);
  if (others.some(({ code }) => code === body.code.trim())) {
    throw new Refusal(409, 'CODE_TAKEN');
  }
  if (body.barcode && others.some(({ barcode }) => barcode === body.barcode)) {
    throw new Refusal(409, 'BARCODE_TAKEN');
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
      checkRepeated(data, company.id, body);
      const stock = body.initialStock ?? 0;
      const product: Product = {
        ...{ id: nextId(data), companyId: company.id, code: body.code.trim() },
        ...{ name: body.name.trim(), barcode: body.barcode, stock, reserved: 0 },
        ...{ price: null, published: false, version: 0 },
      };
      data.products.push(product);
      if (stock) {
        data.movements.push({
          ...{ id: nextId(data), productId: product.id, type: 'INITIAL', quantity: stock },
          ...{ stockAfter: stock, reason: null, user: me.name },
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
      checkVersion(product, body.version);
      checkRepeated(data, company.id, body, product.id);
      Object.assign(product, {
        ...{ code: body.code.trim(), name: body.name.trim(), barcode: body.barcode },
        version: product.version + 1,
      });
      return answer(product);
    },
  },
];
