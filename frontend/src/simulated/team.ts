import { ACCEPTED, NO_CONTENT, byEmail } from './accounts';
import { Company, Data, Person } from './data';
import { Call, Operation, Refusal, TEAM, nextId, pageOf, wrong } from './server';

const HOURS_48 = 48 * 60 * 60 * 1000;
const TYPES = ['MANUFACTURER', 'DISTRIBUTOR', 'SUBDISTRIBUTOR', 'RETAILER'];
const OPEN = ['SENT', 'ADJUSTED', 'ACCEPTED', 'ON_HOLD'];

const memberOf = ({ id, name, email, role, active }: Person) => ({ id, name, email, role, active });
const settingsOf = ({ type, sells, delivers }: Company) => ({
  ...{ type, sellsToCompanies: sells, delivers },
});

function findMember({ data, company, ids }: Call): Person {
  const found = data.people.find(({ id, companyId }) => id === ids[0] && companyId === company.id);
  if (!found) {
    throw new Refusal(404, 'NOT_FOUND');
  }
  return found;
}

/** The company never stays without somebody who manages it. */
function keepOneAdmin(data: Data, person: Person): void {
  const admins = data.people.filter(
    ({ companyId, role, active }) => companyId === person.companyId && role === 'ADMIN' && active,
  );
  if (admins.length === 1 && admins[0] === person) {
    throw new Refusal(409, 'LAST_ADMIN');
  }
}

function checkRole(role: Person['role']): void {
  if (!TEAM.includes(role)) {
    throw wrong('role', 'Elegí un rol.');
  }
}

export const TEAM_OPERATIONS: Operation[] = [
  {
    method: 'GET',
    path: '/company/settings',
    roles: ['ADMIN'],
    run: ({ company }) => settingsOf(company),
  },
  {
    method: 'PUT',
    path: '/company/settings',
    roles: ['ADMIN'],
    run: ({ data, company, body }) => {
      if (!TYPES.includes(body.type)) {
        throw wrong('type', 'Elegí una opción.');
      }
      const open = data.purchases.some(
        ({ supplierId, status }) => supplierId === company.id && OPEN.includes(status),
      );
      if (company.sells && !body.sellsToCompanies && open) {
        throw new Refusal(409, 'OPEN_PURCHASES');
      }
      company.type = body.type;
      company.sells = body.sellsToCompanies;
      company.delivers = body.delivers;
      return settingsOf(company);
    },
  },
  {
    method: 'GET',
    path: '/users',
    roles: ['SUPERVISOR', 'ADMIN'],
    run: ({ data, company, params }) =>
      pageOf(
        data.people
          .filter(({ companyId }) => companyId === company.id)
          .sort((a, b) => a.name.localeCompare(b.name) || a.id - b.id)
          .map(memberOf),
        params,
      ),
  },
  {
    method: 'PUT',
    path: '/users/:id/role',
    roles: ['ADMIN'],
    run: (call) => {
      const person = findMember(call);
      checkRole(call.body.role);
      if (call.body.role !== 'ADMIN') {
        keepOneAdmin(call.data, person);
      }
      person.role = call.body.role;
      return memberOf(person);
    },
  },
  {
    method: 'POST',
    path: '/users/:id/deactivate',
    roles: ['ADMIN'],
    run: (call) => {
      const person = findMember(call);
      keepOneAdmin(call.data, person);
      person.active = false;
      return NO_CONTENT;
    },
  },
  {
    method: 'GET',
    path: '/invitations',
    roles: ['ADMIN'],
    run: ({ data, company, params }) =>
      pageOf(
        data.invitations
          .filter(({ companyId }) => companyId === company.id)
          .map(({ email, role, expiresAt }) => ({ email, role, expiresAt })),
        params,
      ),
  },
  {
    method: 'POST',
    path: '/invitations',
    roles: ['ADMIN'],
    run: ({ data, company, body }) => {
      const email = String(body.email ?? '')
        .trim()
        .toLowerCase();
      if (!/^\S+@\S+\.\S+$/.test(email)) {
        throw wrong('email', 'Tiene que ser como nombre@empresa.com.');
      }
      checkRole(body.role);
      // The same answer, so nobody can find out who already has an account.
      if (byEmail(data, email)) {
        return ACCEPTED;
      }
      data.invitations = data.invitations.filter(
        (other) => other.email !== email || other.companyId !== company.id,
      );
      const token = `invitation-${nextId(data)}`;
      data.invitations.push({
        ...{ token, companyId: company.id, email, role: body.role },
        expiresAt: new Date(Date.now() + HOURS_48).toISOString(),
      });
      // There is no mail here, and whoever tries it needs the link. The real web never writes it.
      console.info(`Mail simulado para ${email}: /invitation#token=${token}`);
      return ACCEPTED;
    },
  },
];
