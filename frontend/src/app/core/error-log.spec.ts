import {
  HttpClient,
  HttpErrorResponse,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ErrorHandler } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { SafeErrorHandler, logApiErrors } from './error-log';

describe('the console', () => {
  let http: HttpClient;
  let server: HttpTestingController;
  const written = vi.spyOn(console, 'error').mockImplementation(() => undefined);

  beforeEach(() => {
    written.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([logApiErrors])),
        provideHttpClientTesting(),
        { provide: ErrorHandler, useClass: SafeErrorHandler },
      ],
    });
    http = TestBed.inject(HttpClient);
    server = TestBed.inject(HttpTestingController);
  });

  afterAll(() => written.mockRestore());

  it('only gets the operation, the code and the trace of a failed request', () => {
    const failed = vi.fn();
    http
      .post('/api/v1/session?email=ana@kiosco.example', { password: 'secret-password' })
      .subscribe({ error: failed });

    server
      .expectOne(() => true)
      .flush(
        {
          code: 'BAD_CREDENTIALS',
          traceId: 'abc123',
          detail: 'internal detail',
          data: { cuit: '20-1' },
        },
        { status: 401, statusText: 'Unauthorized' },
      );

    expect(written.mock.calls).toEqual([
      [
        'API error',
        { operation: 'POST /api/v1/session', code: 'BAD_CREDENTIALS', traceId: 'abc123' },
      ],
    ]);
    expect(failed).toHaveBeenCalledOnce();
  });

  it('does not copy an answer that is not from the API', () => {
    http.get('/api/v1/products', { params: { q: 'ana' } }).subscribe({ error: () => undefined });

    server
      .expectOne(() => true)
      .flush('<html>internal host</html>', {
        status: 502,
        statusText: 'Bad Gateway',
      });

    expect(written.mock.calls).toEqual([
      ['API error', { operation: 'GET /api/v1/products', code: undefined, traceId: undefined }],
    ]);
  });

  it('does not get the whole answer when a screen forgets to handle the error', () => {
    let error: unknown;
    http.get('/api/v1/users').subscribe({ error: (e) => (error = e) });
    server
      .expectOne(() => true)
      .flush(
        { code: 'UNEXPECTED_ERROR', detail: 'internal detail' },
        { status: 500, statusText: 'Error' },
      );
    written.mockClear();

    TestBed.inject(ErrorHandler).handleError(error);

    expect(written).not.toHaveBeenCalled();
  });

  it('does not get the answer hidden inside another error, as httpResource does', () => {
    const answer = new HttpErrorResponse({ status: 409, error: { detail: 'internal detail' } });
    const wrapped = new Error('Resource', { cause: new Error('again', { cause: answer }) });

    TestBed.inject(ErrorHandler).handleError(wrapped);

    expect(written).not.toHaveBeenCalled();
  });

  it('still gets the bugs of the web', () => {
    TestBed.inject(ErrorHandler).handleError(new Error('a bug'));

    expect(written).toHaveBeenCalledOnce();
  });
});
