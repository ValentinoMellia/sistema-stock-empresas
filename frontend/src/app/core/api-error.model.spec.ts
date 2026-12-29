import { HttpErrorResponse } from '@angular/common/http';
import { mayBeDone } from './api-error.model';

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
