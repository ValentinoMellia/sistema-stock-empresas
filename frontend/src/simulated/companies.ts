import { Company } from './data';
import { Operation, Refusal, TEAM, pageOf } from './server';

const answer = ({ id, name, type, delivers }: Company) => ({ id, name, type, delivers });

export const COMPANIES: Operation[] = [
  {
    method: 'GET',
    path: '/companies',
    roles: TEAM,
    run: ({ data, company, params }) => {
      const q = (params.get('q') ?? '').toLowerCase();
      const sells = params.get('sells');
      const rows = data.companies
        .filter(({ id, suspended }) => id !== company.id && !suspended)
        .filter(({ name, cuit }) => name.toLowerCase().includes(q) || cuit === q)
        .filter((other) => !sells || other.sells === (sells === 'true'));
      return pageOf(rows.map(answer), params);
    },
  },
  {
    method: 'GET',
    path: '/companies/:id',
    roles: TEAM,
    run: ({ data, ids }) => {
      const found = data.companies.find(({ id, suspended }) => id === ids[0] && !suspended);
      if (!found) {
        throw new Refusal(404, 'NOT_FOUND');
      }
      return answer(found);
    },
  },
];
