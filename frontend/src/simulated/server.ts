import { Role } from '../app/core/session';
import { Company, Data, Person } from './data';

export interface Call {
  data: Data;
  /** Whoever is signed in. Only operations open to anyone can find nobody. */
  me: Person;
  company: Company;
  ids: number[];
  // The body and the filters of any operation: each one knows its own.
  body: any;
  params: URLSearchParams;
}

export interface Operation {
  method: string;
  /** Each :id becomes a number of "ids". */
  path: string;
  /** Without roles, it is open to anyone. */
  roles?: Role[];
  sells?: boolean;
  /** Needs an Idempotency-Key, and repeats the same answer to the same key. */
  key?: boolean;
  run: (call: Call) => Answer | object | void;
}

export class Answer {
  constructor(
    readonly status: number,
    readonly body: unknown = null,
  ) {}
}

/** An error of the contract, with the same format as the real ones. */
export class Refusal extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    readonly extra: { errors?: { field: string; message: string }[]; data?: unknown } = {},
    /** In seconds. */
    readonly retryAfter?: number,
  ) {
    super(code);
  }
}

export const wrong = (field: string, message: string) =>
  new Refusal(400, 'VALIDATION_ERROR', { errors: [{ field, message }] });

export const TEAM: Role[] = ['OPERATOR', 'SUPERVISOR', 'ADMIN'];
export const MANAGERS: Role[] = ['SUPERVISOR', 'ADMIN'];

export function nextId(data: Data): number {
  return ++data.lastId;
}

/** Who did it, as a company sees it: of the people of another one, only which company it is. */
export function seenBy<T extends { user: string }>({ data, company }: Call, row: T) {
  const { companyId } = data.people.find(({ name }) => name === row.user)!;
  const other = data.companies.find(({ id }) => id === companyId)!;
  return companyId === company.id
    ? { ...row, otherCompany: null }
    : { ...row, user: null, otherCompany: other.name };
}

/** The page of the contract: 20 rows, and the first one is the 0. */
export function pageOf<T>(rows: T[], params: URLSearchParams): object {
  const number = Number(params.get('page') ?? 0);
  const size = Number(params.get('size') ?? 20);
  return {
    content: rows.slice(number * size, (number + 1) * size),
    page: {
      ...{ number, size },
      totalElements: rows.length,
      totalPages: Math.ceil(rows.length / size),
    },
  };
}
