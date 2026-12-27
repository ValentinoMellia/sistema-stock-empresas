import { Company, Data, Event } from './data';
import { MANAGERS, Operation, pageOf, wrong } from './server';

const DAY = 24 * 60 * 60 * 1000;
const NOTHING = { product: null, quantity: null, oldPrice: null, newPrice: null, reason: null };

/** Everything done with the things of this company. Each record already keeps who and when. */
function activityOf(data: Data, company: Company) {
  const nameOf = (id: number) => data.products.find((product) => product.id === id)!.name;
  const own = (productId: number) =>
    data.products.some(({ id, companyId }) => id === productId && companyId === company.id);
  const eventsOf = (type: string, targetId: number, events: Event[]) =>
    events.map(({ id, type: action, user, reason, createdAt }) => ({
      ...{ ...NOTHING, id, type, action, user, reason, targetId, createdAt },
    }));
  return [
    ...data.shipments
      .filter(({ originId, destinationId }) => [originId, destinationId].includes(company.id))
      .flatMap(({ id, events }) => eventsOf('SHIPMENT', id, events)),
    ...data.purchases
      .filter(({ buyerId, supplierId }) => [buyerId, supplierId].includes(company.id))
      .flatMap(({ id, events }) => eventsOf('PURCHASE', id, events)),
    ...data.movements
      .filter(({ productId }) => own(productId))
      .map(({ id, type: action, productId, quantity, reason, user, createdAt }) => ({
        ...{ ...NOTHING, id, type: 'MOVEMENT', action, user, reason, quantity, createdAt },
        ...{ targetId: productId, product: nameOf(productId) },
      })),
    ...data.prices
      .filter(({ productId }) => own(productId))
      .map(({ id, productId, oldPrice, newPrice, user, createdAt }) => ({
        ...{ ...NOTHING, id, type: 'PRICE', action: 'PRICE', user, oldPrice, newPrice, createdAt },
        ...{ targetId: productId, product: nameOf(productId) },
      })),
  ];
}

export const ACTIVITY: Operation[] = [
  {
    method: 'GET',
    path: '/activity',
    roles: MANAGERS,
    run: ({ data, company, params }) => {
      const to = params.get('to') ?? new Date().toISOString();
      const from = params.get('from') ?? new Date(Date.parse(to) - 7 * DAY).toISOString();
      if (from > to || Date.parse(to) - Date.parse(from) > 90 * DAY) {
        throw wrong('from', 'Elegí como mucho 90 días.');
      }
      const people = data.people.filter(({ companyId }) => companyId === company.id);
      const userId = params.get('userId');
      const person = people.find(({ id }) => id === Number(userId));
      const type = params.get('type');
      const rows = activityOf(data, company)
        .filter(({ createdAt }) => createdAt >= from && createdAt <= to)
        .filter((row) => (!type || row.type === type) && (!userId || row.user === person?.name))
        .sort((a, b) => b.createdAt.localeCompare(a.createdAt) || b.id - a.id)
        .map((row) => {
          const { companyId } = data.people.find(({ name }) => name === row.user)!;
          const other = data.companies.find(({ id }) => id === companyId)!;
          return companyId === company.id
            ? { ...row, otherCompany: null }
            : { ...row, user: null, otherCompany: other.name };
        });
      return pageOf(rows, params);
    },
  },
];
