import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { GENERAL_MESSAGE, errorMessage } from './error-messages';

const answer = (code: string, status = 409) =>
  new HttpErrorResponse({ status, error: { code, traceId: 'abc', detail: 'server detail' } });

/** Every code of the contract of the API (plan/06-api.md). */
const CODES = [
  'ALREADY_INVITED',
  'BAD_CREDENTIALS',
  'BARCODE_REQUIRED',
  'BARCODE_TAKEN',
  'BELOW_RESERVED',
  'BUSY',
  'CODE_TAKEN',
  'COMPANY_DOES_NOT_SELL',
  'COMPANY_SUSPENDED',
  'CUIT_TAKEN',
  'EMAIL_NOT_CONFIRMED',
  'INVALID_CODE',
  'INVALID_CSRF',
  'INVALID_INVITATION',
  'INVALID_STATUS',
  'KEY_REUSED',
  'LAST_ADMIN',
  'MAIL_UNAVAILABLE',
  'NETWORK_EXISTS',
  'NOT_ALLOWED',
  'NOT_ENOUGH_STOCK',
  'NOT_FOUND',
  'OPEN_PURCHASES',
  'OTHER_COMPANY_LIMIT',
  'OTHER_COMPANY_SUSPENDED',
  'PRICE_CHANGED',
  'PRICE_REQUIRED',
  'PRODUCT_UNAVAILABLE',
  'SESSION_REQUIRED',
  'STOCK_CHANGED',
  'TOO_MANY_REQUESTS',
  'VALIDATION_ERROR',
  'VERSION_CONFLICT',
];

describe('errorMessage', () => {
  it.each(CODES)('has its own message for %s', (code) => {
    const message = errorMessage(answer(code));

    expect(message).not.toBe(GENERAL_MESSAGE);
    expect(message).not.toContain(code);
  });

  it.each(['UNEXPECTED_ERROR', 'A_NEW_CODE', 'constructor'])(
    'says the general one for %s',
    (code) => {
      expect(errorMessage(answer(code, 500))).toBe(GENERAL_MESSAGE);
    },
  );

  it('says the general one when the answer does not come from the API', () => {
    const fromNginx = new HttpErrorResponse({ status: 502, error: '<html>502 Bad Gateway</html>' });
    const offline = new HttpErrorResponse({ status: 0, error: new ProgressEvent('error') });

    expect(errorMessage(fromNginx)).toBe(GENERAL_MESSAGE);
    expect(errorMessage(offline)).toBe(GENERAL_MESSAGE);
    expect(errorMessage(new Error('a bug'))).toBe(GENERAL_MESSAGE);
  });

  it('says that nothing was saved when another operation is under way', () => {
    expect(errorMessage(answer('BUSY', 503))).toBe(
      'Otra operación está en curso y no se guardó nada. Probá de nuevo.',
    );
  });

  const tooMany = (wait: string) =>
    new HttpErrorResponse({
      status: 429,
      error: { code: 'TOO_MANY_REQUESTS', traceId: 'abc' },
      headers: new HttpHeaders({ 'Retry-After': wait }),
    });

  it.each([
    ['61', 'Probá de nuevo en 2 minutos.'],
    ['3268', 'Probá de nuevo en 55 minutos.'],
  ])('says how long is left when it is more than a minute: %s seconds', (wait, message) => {
    expect(errorMessage(tooMany(wait))).toBe(message);
  });

  it.each(['1', '60', 'later', 'Infinity'])('asks to wait a moment with Retry-After %s', (wait) => {
    expect(errorMessage(tooMany(wait))).toBe('Esperá un momento y probá de nuevo.');
  });

  it('does not ask to try again when the other company cannot take more', () => {
    expect(errorMessage(answer('OTHER_COMPANY_LIMIT'))).toBe(
      'No pudimos completar la operación. Hablalo con la otra empresa.',
    );
  });

  it('tells my suspended company from the other one by the code', () => {
    expect(errorMessage(answer('COMPANY_SUSPENDED', 403))).toBe('Tu empresa está suspendida.');
    expect(errorMessage(answer('OTHER_COMPANY_SUSPENDED'))).toBe(
      'La otra empresa está suspendida. Vas a poder seguir cuando la reactiven.',
    );
  });
});
