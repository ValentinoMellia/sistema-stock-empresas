import { Company, Data, Member, Network } from './data';
import { Answer, Call, Operation, Refusal, TEAM, nextId, pageOf, wrong } from './server';

const networkOf = (data: Data, company: Company) =>
  data.networks.find(({ companyId }) => companyId === company.id);

function mine({ data, company }: Call): Network {
  const network = networkOf(data, company);
  if (!network) {
    throw new Refusal(404, 'NOT_FOUND');
  }
  return network;
}

const companyOf = (data: Data, id: number) => data.companies.find((other) => other.id === id)!;

function membershipOf(data: Data, { networkId, status, since }: Member) {
  const { name, companyId } = data.networks.find(({ id }) => id === networkId)!;
  return {
    ...{ networkId, network: name, company: companyOf(data, companyId).name },
    ...{ status, since },
  };
}

function memberRow(data: Data, { companyId, status }: Member) {
  const { name, type } = companyOf(data, companyId);
  return { companyId, company: name, type, status };
}

/** The last change that there is, from anybody. */
const lastChange = (data: Data) => Math.max(0, ...data.changes.map(({ id }) => id));

/**
 * The networks of this company whose news are shown today, each with its supplier: the ones it
 * joined, of who sells and is not suspended. The same rule as the catalog.
 */
const shownTo = (data: Data, company: Company) =>
  data.members
    .filter(({ companyId, status }) => companyId === company.id && status === 'ACTIVE')
    .map((member) => {
      const { companyId } = data.networks.find(({ id }) => id === member.networkId)!;
      return { member, supplier: companyOf(data, companyId) };
    })
    .filter(({ supplier }) => supplier.sells && !supplier.suspended);

/** Changes a membership of this company, if it is as expected. */
const answer = (end: string, before: Member['status'], after: Member['status']): Operation => ({
  method: 'POST',
  path: `/memberships/:id/${end}`,
  roles: ['ADMIN'],
  run: ({ data, company, ids }) => {
    const found = data.members.find(
      ({ networkId, companyId }) => networkId === ids[0] && companyId === company.id,
    );
    if (!found) {
      throw new Refusal(404, 'NOT_FOUND');
    }
    if (found.status !== before) {
      throw new Refusal(409, 'INVALID_STATUS');
    }
    found.status = after;
    if (after === 'ACTIVE') {
      found.since = new Date().toISOString();
      // What happened before joining is not new.
      found.lastSeenId = lastChange(data);
    }
    return membershipOf(data, found);
  },
});

export const NETWORK: Operation[] = [
  {
    method: 'GET',
    path: '/network',
    roles: TEAM,
    run: (call) => {
      const { id, name } = mine(call);
      return { id, name };
    },
  },
  {
    method: 'POST',
    path: '/network',
    roles: ['ADMIN'],
    sells: true,
    run: ({ data, company, body }) => {
      const name = String(body.name ?? '').trim();
      if (!name) {
        throw wrong('name', 'Escribí un nombre.');
      }
      if (networkOf(data, company)) {
        throw new Refusal(409, 'NETWORK_EXISTS');
      }
      const network = { id: nextId(data), companyId: company.id, name };
      data.networks.push(network);
      return new Answer(201, { id: network.id, name });
    },
  },
  {
    method: 'GET',
    path: '/network/members',
    roles: TEAM,
    run: (call) => {
      const { id } = mine(call);
      const status = call.params.get('status');
      const rows = call.data.members
        .filter(({ networkId }) => networkId === id)
        .filter((member) => !status || member.status === status)
        .map((member) => memberRow(call.data, member));
      return pageOf(rows, call.params);
    },
  },
  {
    method: 'POST',
    path: '/network/members',
    roles: ['ADMIN'],
    sells: true,
    run: (call) => {
      const { data, company, body } = call;
      const { id: networkId } = mine(call);
      if (!body.companyId || body.companyId === company.id) {
        throw wrong('companyId', 'Elegí otra empresa.');
      }
      const other = data.companies.find(({ id, suspended }) => id === body.companyId && !suspended);
      if (!other) {
        throw new Refusal(404, 'NOT_FOUND');
      }
      const same = data.members.find(
        (member) => member.networkId === networkId && member.companyId === other.id,
      );
      if (same && ['INVITED', 'ACTIVE'].includes(same.status)) {
        throw new Refusal(409, 'ALREADY_INVITED');
      }
      data.members = data.members.filter((member) => member !== same);
      const invited: Member = {
        ...{ networkId, companyId: other.id, status: 'INVITED', since: null, lastSeenId: 0 },
      };
      // The newest invitation goes first.
      data.members.unshift(invited);
      return new Answer(201, memberRow(data, invited));
    },
  },
  {
    method: 'DELETE',
    path: '/network/members/:id',
    roles: ['ADMIN'],
    run: (call) => {
      // What the person saw: an invitation and a member are not taken out the same way.
      const status = call.params.get('status');
      if (status !== 'INVITED' && status !== 'ACTIVE') {
        throw wrong('status', 'Elegí el estado.');
      }
      const { id } = mine(call);
      const found = call.data.members.find(
        ({ networkId, companyId }) => networkId === id && companyId === call.ids[0],
      );
      if (!found) {
        throw new Refusal(404, 'NOT_FOUND');
      }
      if (found.status !== status) {
        throw new Refusal(409, 'INVALID_STATUS');
      }
      call.data.members = call.data.members.filter((member) => member !== found);
      return new Answer(204);
    },
  },
  {
    method: 'GET',
    path: '/memberships',
    roles: TEAM,
    run: ({ data, company, params }) => {
      const status = params.get('status');
      const rows = data.members
        .filter(({ companyId }) => companyId === company.id)
        .filter((member) => !status || member.status === status)
        .map((member) => membershipOf(data, member));
      return pageOf(rows, params);
    },
  },
  answer('accept', 'INVITED', 'ACTIVE'),
  answer('reject', 'INVITED', 'REJECTED'),
  answer('leave', 'ACTIVE', 'LEFT'),
  {
    method: 'GET',
    path: '/news',
    roles: TEAM,
    run: ({ data, company, params }) => {
      const only = params.get('networkId');
      // Of a network it is in, even if today nothing of it is shown.
      const joined = data.members.some(
        ({ networkId, companyId, status }) =>
          networkId === Number(only) && companyId === company.id && status === 'ACTIVE',
      );
      if (only && !joined) {
        throw new Refusal(404, 'NOT_FOUND');
      }
      const rows = shownTo(data, company)
        .filter(({ member }) => !only || member.networkId === Number(only))
        .flatMap(({ member: { lastSeenId }, supplier }) =>
          data.changes
            .filter(({ companyId }) => companyId === supplier.id)
            .map(({ id, type, product, oldPrice, newPrice, createdAt }) => ({
              ...{ id, type, product, company: supplier.name, oldPrice, newPrice, createdAt },
              isNew: id > lastSeenId,
            })),
        )
        .sort((a, b) => b.id - a.id);
      return pageOf(rows, params);
    },
  },
  {
    method: 'PUT',
    path: '/news/seen',
    roles: TEAM,
    run: ({ data, company, body }) => {
      // A huge number would hide what did not happen yet.
      const seen = Math.min(body.lastSeenId, lastChange(data));
      // What is not shown today stays as it was: if it comes back, it is still new.
      shownTo(data, company).forEach(
        ({ member }) => (member.lastSeenId = Math.max(member.lastSeenId, seen)),
      );
      return new Answer(204);
    },
  },
];
