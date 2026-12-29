import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { minutesToWait, mayBeDone } from './api-error.model';

const answer = (code: string, status: number) =>
  new HttpErrorResponse({ status, error: { code, traceId: 'abc' } });

describe('mayBeDone', () => {
  it('is sure that nothing was saved when the product is busy', () => {
    expect(mayBeDone(answer('BUSY', 503))).toBe(false);
  });

  it('does not know after a mail that could not be sent: something was saved', () => {
    expect(mayBeDone(answer('MAIL_UNAVAILABLE', 503))).toBe(true);
  });

  it('does not know after a server that broke', () => {
    expect(mayBeDone(answer('UNEXPECTED_ERROR', 500))).toBe(true);
  });
});

describe('minutesToWait', () => {
  const waiting = (headers: Record<string, string>) =>
    new HttpErrorResponse({ status: 429, headers: new HttpHeaders(headers) });

  it.each([
    ['1', 1],
    ['60', 1],
    ['61', 2],
    ['3268', 55],
  ])('reads Retry-After %s as minutes, rounded up', (seconds, minutes) => {
    expect(minutesToWait(waiting({ 'Retry-After': seconds }))).toBe(minutes);
  });

  it.each(['', '0', '-5', 'later', 'Infinity', '999999999'])('does not believe "%s"', (wait) => {
    expect(minutesToWait(waiting({ 'Retry-After': wait }))).toBeUndefined();
  });

  it('gives nothing without the header', () => {
    expect(minutesToWait(waiting({}))).toBeUndefined();
  });
});
