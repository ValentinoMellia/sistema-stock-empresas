import { Company } from './data';
import { Call, Operation, Refusal, pageOf, wrong } from './server';

const answer = (company: Company) => {
  const { id, name, cuit, type, createdAt, suspended, suspensionReason } = company;
  return { id, name, cuit, type, createdAt, suspended, suspensionReason };
};

function find({ data, ids }: Call, suspended: boolean): Company {
  const company = data.companies.find(({ id }) => id === ids[0]);
  if (!company) {
    throw new Refusal(404, 'NOT_FOUND');
  }
  if (company.suspended !== suspended) {
    throw new Refusal(409, 'INVALID_STATUS');
  }
  return company;
}

export const PLATFORM: Operation[] = [
  {
    method: 'GET',
    path: '/platform/companies',
    roles: ['PLATFORM_ADMIN'],
    run: ({ data, params }) => {
      const q = (params.get('q') ?? '').toLowerCase();
      const suspended = params.get('suspended');
      const rows = data.companies
        .filter(({ name, cuit }) => name.toLowerCase().includes(q) || cuit === q.replace(/-/g, ''))
        .filter((company) => !suspended || company.suspended === (suspended === 'true'))
        .sort((a, b) => a.name.localeCompare(b.name) || a.id - b.id);
      return pageOf(rows.map(answer), params);
    },
  },
  {
    method: 'POST',
    path: '/platform/companies/:id/suspend',
    roles: ['PLATFORM_ADMIN'],
    run: (call) => {
      const company = find(call, false);
      const reason = String(call.body?.reason ?? '').trim();
      if (!reason) {
        throw wrong('reason', 'Escribí el motivo.');
      }
      company.suspended = true;
      company.suspensionReason = reason;
      return answer(company);
    },
  },
  {
    method: 'POST',
    path: '/platform/companies/:id/reactivate',
    roles: ['PLATFORM_ADMIN'],
    run: (call) => {
      const company = find(call, true);
      company.suspended = false;
      company.suspensionReason = null;
      return answer(company);
    },
  },
];
