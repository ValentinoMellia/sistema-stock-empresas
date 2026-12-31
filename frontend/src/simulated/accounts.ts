import { Data, Person } from './data';
import { Answer, Operation, Refusal, TEAM, nextId, wrong } from './server';

export const CODE = '123456';

export const NO_CONTENT = new Answer(204);
export const ACCEPTED = new Answer(202);

const describe = (data: Data, person: Person) => {
  const company = data.companies.find(({ id }) => id === person.companyId);
  return {
    name: person.name,
    role: person.role,
    company: company?.name ?? null,
    sellsToCompanies: company?.sells ?? false,
    twoFactor: person.twoFactor,
  };
};

const byEmail = (data: Data, email: string) =>
  data.people.find((person) => person.email === email.trim().toLowerCase());

function checkCode(code: string): void {
  if (code !== CODE) {
    throw new Refusal(401, 'INVALID_CODE');
  }
}

/** Any password works, except these two: there has to be a way to see what happens. */
function checkPassword(password: string): void {
  if (password === 'mal') {
    throw new Refusal(401, 'BAD_CREDENTIALS');
  }
  if (password === 'muchas') {
    throw new Refusal(429, 'TOO_MANY_REQUESTS', {}, 14 * 60);
  }
}

export const ACCOUNTS: Operation[] = [
  {
    method: 'GET',
    path: '/session',
    roles: [...TEAM, 'PLATFORM_ADMIN'],
    run: ({ data, me }) => describe(data, me),
  },
  {
    method: 'POST',
    path: '/session',
    run: ({ data, body }) => {
      const person = byEmail(data, body.email);
      checkPassword(body.password);
      if (!person?.active) {
        throw new Refusal(401, 'BAD_CREDENTIALS');
      }
      if (!person.confirmed) {
        throw new Refusal(403, 'EMAIL_NOT_CONFIRMED');
      }
      if (data.companies.find(({ id }) => id === person.companyId)?.suspended) {
        throw new Refusal(403, 'COMPANY_SUSPENDED');
      }
      if (person.twoFactor) {
        data.halfSignedIn = person.id;
        return { codeRequired: true };
      }
      data.signedIn = person.id;
      return describe(data, person);
    },
  },
  {
    method: 'POST',
    path: '/session/code',
    run: ({ data, body }) => {
      const person = data.people.find(({ id }) => id === data.halfSignedIn);
      if (!person) {
        throw new Refusal(401, 'INVALID_CODE');
      }
      checkCode(body.code);
      data.signedIn = person.id;
      data.halfSignedIn = null;
      return describe(data, person);
    },
  },
  {
    method: 'POST',
    path: '/session/code/resend',
    run: ({ data }) => {
      if (!data.halfSignedIn) {
        throw new Refusal(401, 'SESSION_REQUIRED');
      }
      return ACCEPTED;
    },
  },
  {
    method: 'DELETE',
    path: '/session',
    roles: [...TEAM, 'PLATFORM_ADMIN'],
    run: ({ data }) => {
      data.signedIn = null;
      return NO_CONTENT;
    },
  },
  {
    method: 'PUT',
    path: '/session/two-factor',
    roles: [...TEAM, 'PLATFORM_ADMIN'],
    run: ({ me, body }) => {
      if (!body.enabled) {
        if (!body.password) {
          throw wrong('password', 'Escribí tu contraseña.');
        }
        checkPassword(body.password);
      }
      me.twoFactor = body.enabled;
      return NO_CONTENT;
    },
  },
  {
    method: 'POST',
    path: '/registrations',
    run: ({ data, body: { company, person } }) => {
      const same = byEmail(data, person.email);
      const replaced = same?.confirmed ? undefined : same;
      const owner = data.companies.find(({ cuit }) => cuit === company.cuit);
      if (owner && owner.id !== replaced?.companyId) {
        throw new Refusal(409, 'CUIT_TAKEN');
      }
      // The same answer, so nobody can find out who already has an account.
      if (same?.confirmed) {
        return ACCEPTED;
      }
      data.people = data.people.filter((other) => other !== replaced);
      data.companies = data.companies.filter(({ id }) => id !== replaced?.companyId);
      const sells = company.type !== 'RETAILER';
      const companyId = nextId(data);
      data.companies.push({
        ...{ id: companyId, ...company, sells, delivers: sells },
        ...{ suspended: false, suspensionReason: null, createdAt: new Date().toISOString() },
      });
      data.people.push({
        ...{ id: nextId(data), companyId, name: person.name },
        ...{ email: person.email.trim().toLowerCase(), role: 'ADMIN' },
        ...{ confirmed: false, active: true, twoFactor: false },
      });
      return ACCEPTED;
    },
  },
  {
    method: 'POST',
    path: '/email-confirmations',
    run: ({ data, body }) => {
      checkCode(body.code);
      const person = byEmail(data, body.email);
      if (!person || person.confirmed) {
        throw new Refusal(401, 'INVALID_CODE');
      }
      person.confirmed = true;
      return NO_CONTENT;
    },
  },
  { method: 'POST', path: '/email-confirmations/resend', run: () => ACCEPTED },
  { method: 'POST', path: '/password-resets', run: () => ACCEPTED },
  {
    method: 'POST',
    path: '/password-resets/confirmations',
    run: ({ data, body }) => {
      // Before the code, so that a short password does not use it up.
      if (body.password.length < 12) {
        throw wrong('password', 'Tiene que tener 12 caracteres o más.');
      }
      checkCode(body.code);
      const person = byEmail(data, body.email);
      const company = data.companies.find(({ id }) => id === person?.companyId);
      // One answer for all, so nobody can find out who has an account.
      if (!person?.active || !person.confirmed || company?.suspended) {
        throw new Refusal(401, 'INVALID_CODE');
      }
      data.signedIn = data.signedIn === person.id ? null : data.signedIn;
      data.halfSignedIn = data.halfSignedIn === person.id ? null : data.halfSignedIn;
      return NO_CONTENT;
    },
  },
  {
    method: 'POST',
    path: '/invitations/check',
    run: ({ data, body }) => {
      const invitation = data.invitations.find(
        ({ token, expiresAt }) => token === body.token && new Date(expiresAt) > new Date(),
      );
      if (!invitation) {
        throw new Refusal(404, 'INVALID_INVITATION');
      }
      const company = data.companies.find(({ id }) => id === invitation.companyId)!;
      return { company: company.name, email: invitation.email };
    },
  },
  {
    method: 'POST',
    path: '/invitations/accept',
    run: ({ data, body }) => {
      const invitation = data.invitations.find(
        ({ token, expiresAt }) => token === body.token && new Date(expiresAt) > new Date(),
      );
      if (!invitation || byEmail(data, invitation.email)) {
        throw new Refusal(404, 'INVALID_INVITATION');
      }
      data.invitations = data.invitations.filter((other) => other !== invitation);
      data.people.push({
        ...{ id: nextId(data), companyId: invitation.companyId, name: body.name },
        ...{ email: invitation.email, role: invitation.role },
        ...{ confirmed: true, active: true, twoFactor: false },
      });
      return NO_CONTENT;
    },
  },
];
