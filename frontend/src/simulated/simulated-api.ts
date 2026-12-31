import {
  HttpErrorResponse,
  HttpHeaders,
  HttpInterceptorFn,
  HttpRequest,
  HttpResponse,
} from '@angular/common/http';
import { delay, dematerialize, materialize, of, throwError } from 'rxjs';
import { ACCOUNTS } from './accounts';
import { ACTIVITY } from './activity';
import { COMPANIES } from './companies';
import { Company, Data, Person, initialData } from './data';
import { NETWORK } from './network';
import { PLATFORM } from './platform';
import { PRODUCTS } from './products';
import { Answer, Operation, Refusal } from './server';
import { PURCHASES } from './purchases';
import { SHIPMENTS } from './shipments';
import { TEAM_OPERATIONS } from './team';

const OPERATIONS: Operation[] = [
  ...ACCOUNTS,
  ...COMPANIES,
  ...PRODUCTS,
  ...SHIPMENTS,
  ...PURCHASES,
  ...TEAM_OPERATIONS,
  ...PLATFORM,
  ...NETWORK,
  ...ACTIVITY,
];
const API = '/api/v1';
const STORED = 'simulated-api-7';
/** Long enough to see a button working. */
export const network = { wait: 350 };

const read = (): Data => JSON.parse(localStorage.getItem(STORED) ?? 'null') ?? initialData();

/** Starts again with the first data. */
export function forgetEverything(): void {
  localStorage.removeItem(STORED);
}

/**
 * Answers as the contract says the server will, to try the screens whose operations do not exist
 * yet. It never goes in the real web, and it proves nothing about the real server.
 */
export const simulatedApi: HttpInterceptorFn = (request, next) => {
  if (!request.url.startsWith(API)) {
    return next(request);
  }
  const data = read();
  try {
    const { status, body } = answer(request, data);
    localStorage.setItem(STORED, JSON.stringify(data));
    // What travels is a copy, as in a real answer.
    return of(new HttpResponse({ status, body: structuredClone(body), url: request.url })).pipe(
      delay(network.wait),
    );
  } catch (error) {
    if (!(error instanceof Refusal)) {
      throw error;
    }
    const { status, code, extra, retryAfter } = error;
    const body = { status, code, traceId: 'simulated', data: null, ...extra };
    const headers = new HttpHeaders(retryAfter ? { 'Retry-After': `${retryAfter}` } : {});
    return throwError(
      () =>
        new HttpErrorResponse({ status, statusText: code, url: request.url, headers, error: body }),
    ).pipe(materialize(), delay(network.wait), dematerialize());
  }
};

function answer(request: HttpRequest<unknown>, data: Data): Answer {
  const path = request.url.slice(API.length);
  for (const operation of OPERATIONS) {
    const found =
      operation.method === request.method &&
      new RegExp(`^${operation.path.replaceAll(/:\w+/g, '(\\d+)')}$`).exec(path);
    if (found) {
      const me = data.people.find(({ id, active }) => id === data.signedIn && active);
      const company = data.companies.find(({ id }) => id === me?.companyId);
      allow(operation, me, company);
      const key = operation.key && `${company?.id} ${request.headers.get('Idempotency-Key')}`;
      const sent = JSON.stringify([path, request.body]);
      if (operation.key && !request.headers.has('Idempotency-Key')) {
        throw new Refusal(400, 'VALIDATION_ERROR');
      }
      const before = key && data.answered[key];
      if (before) {
        if (before.sent !== sent) {
          throw new Refusal(422, 'KEY_REUSED');
        }
        return new Answer(before.status, before.body);
      }
      const result = operation.run({
        data,
        me: me!,
        company: company!,
        ids: found.slice(1).map(Number),
        body: request.body,
        params: new URLSearchParams(request.params.toString()),
      });
      const given = result instanceof Answer ? result : new Answer(200, result ?? null);
      if (key) {
        data.answered[key] = { sent, status: given.status, body: given.body };
      }
      return given;
    }
  }
  // An operation out of the contract, or one that nobody simulated yet.
  throw new Refusal(404, 'NOT_FOUND');
}

function allow({ roles, sells }: Operation, me?: Person, company?: Company): void {
  if (!roles) {
    return;
  }
  if (!me) {
    throw new Refusal(401, 'SESSION_REQUIRED');
  }
  if (!roles.includes(me.role)) {
    throw new Refusal(403, 'NOT_ALLOWED');
  }
  if (sells && !company?.sells) {
    throw new Refusal(403, 'COMPANY_DOES_NOT_SELL');
  }
}
