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
      found.lastSeenId = Math.max(0, ...data.changes.map(({ id }) => id));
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
        .map((member) => {
          const { name, type } = companyOf(call.data, member.companyId);
          return { companyId: member.companyId, company: name, type, status: member.status };
        });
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
      const other = data.companies.find(({ id, suspended }) => id === body.companyId && !suspended);
      if (!other || other === company) {
        throw wrong('companyId', 'Elegí otra empresa.');
      }
      const same = data.members.find(
        (member) => member.networkId === networkId && member.companyId === other.id,
      );
      if (same && ['INVITED', 'ACTIVE'].includes(same.status)) {
        throw new Refusal(409, 'ALREADY_INVITED');
      }
      data.members = data.members.filter((member) => member !== same);
      data.members.push({
        ...{ networkId, companyId: other.id, status: 'INVITED', since: null, lastSeenId: 0 },
      });
      return new Answer(201);
    },
  },
  {
    method: 'DELETE',
    path: '/network/members/:id',
    roles: ['ADMIN'],
    run: (call) => {
      const { id } = mine(call);
      const before = call.data.members.length;
      call.data.members = call.data.members.filter(
        ({ networkId, companyId }) => networkId !== id || companyId !== call.ids[0],
      );
      if (call.data.members.length === before) {
        throw new Refusal(404, 'NOT_FOUND');
      }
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
      const rows = data.members
        .filter(({ companyId, status }) => companyId === company.id && status === 'ACTIVE')
        .flatMap(({ networkId, lastSeenId }) => {
          const supplier = companyOf(
            data,
            data.networks.find(({ id }) => id === networkId)!.companyId,
          );
          return data.changes
            .filter(({ companyId }) => companyId === supplier.id)
            .map(({ id, type, product, oldPrice, newPrice, createdAt }) => ({
              ...{ id, type, product, company: supplier.name, oldPrice, newPrice, createdAt },
              isNew: id > lastSeenId,
            }));
        })
        .sort((a, b) => b.id - a.id);
      return pageOf(rows, params);
    },
  },
  {
    method: 'PUT',
    path: '/news/seen',
    roles: TEAM,
    run: ({ data, company, body }) => {
      data.members
        .filter(({ companyId }) => companyId === company.id)
        .forEach((member) => (member.lastSeenId = Math.max(member.lastSeenId, body.lastSeenId)));
      return new Answer(204);
    },
  },
];
