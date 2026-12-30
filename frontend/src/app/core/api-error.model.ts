import { HttpErrorResponse } from '@angular/common/http';

/** The only error format of the API. */
export interface ApiError {
  code: string;
  traceId: string;
  /** Which fields are wrong. Only comes with a 400. */
  errors?: { field: string; message: string }[];
  /** What is needed to go on, such as the new prices. Each code has its own. */
  data?: unknown;
}

/** Gives nothing when the answer is not from the API: no connection, or nginx without the server. */
export function apiErrorOf(error: unknown): ApiError | undefined {
  const body: unknown = error instanceof HttpErrorResponse ? error.error : undefined;
  const fromTheApi =
    typeof body === 'object' && body !== null && 'code' in body && typeof body.code === 'string';
  return fromTheApi ? (body as ApiError) : undefined;
}

/** What is left of a product that NOT_ENOUGH_STOCK did not reach for. */
export interface Shortage {
  productId: number;
  available: number;
}

/** Gives nothing when "data" does not come, or comes in another way. */
export function shortagesOf(error: unknown): Shortage[] {
  const data = apiErrorOf(error)?.data as { products?: Partial<Shortage>[] } | null | undefined;
  const products = Array.isArray(data?.products) ? data.products : [];
  return products.filter(
    (product): product is Shortage =>
      typeof product?.productId === 'number' && typeof product.available === 'number',
  );
}

/** The products that BARCODE_REQUIRED names. None if "data" does not come, or comes in another way. */
export function productIdsOf(error: unknown): number[] {
  const data = apiErrorOf(error)?.data as { productIds?: unknown } | null | undefined;
  const ids = Array.isArray(data?.productIds) ? data.productIds : [];
  return ids.filter((id): id is number => typeof id === 'number');
}

const statusOf = (error: unknown) => (error instanceof HttpErrorResponse ? error.status : 0);

/** A longer wait than this one is not believed: the limits of the API count by the hour. */
const LONGEST_WAIT = 24 * 60 * 60;

/** How long a 429 asks to wait, from its Retry-After in seconds. Nothing if it does not say. */
export function minutesToWait(error: unknown): number | undefined {
  const header = error instanceof HttpErrorResponse ? error.headers.get('Retry-After') : null;
  const seconds = Number(header);
  return seconds > 0 && seconds <= LONGEST_WAIT ? Math.ceil(seconds / 60) : undefined;
}

/** An address that is not a number gives a 400: for the person it is the same, it does not exist. */
export const doesNotExist = (error: unknown): boolean => [400, 404].includes(statusOf(error));

/** True if it is not there any more. For who wanted to take it out, that is done. */
export const isGone = (error: unknown): boolean => statusOf(error) === 404;

/**
 * True if nobody knows whether something was done: the answer was lost, or the server broke.
 * With BUSY the API guarantees that nothing was saved.
 */
export const mayBeDone = (error: unknown): boolean =>
  apiErrorOf(error)?.code !== 'BUSY' && (!statusOf(error) || statusOf(error) >= 500);
