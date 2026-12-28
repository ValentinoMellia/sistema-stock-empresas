import {
  HttpClient,
  HttpErrorResponse,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { forgetEverything, simulatedApi } from './simulated-api';

/** The screens are tried against this, so it has to refuse what the real server would refuse. */
describe('simulatedApi', () => {
  let http: HttpClient;

  beforeEach(() => {
    forgetEverything();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(withInterceptors([simulatedApi]))],
    });
    http = TestBed.inject(HttpClient);
  });

  const ask = <T = unknown>(method: string, path: string, body?: object) =>
    firstValueFrom(http.request<T>(method, `/api/v1${path}`, { body }));
  const signIn = (email: string) =>
    ask<{ name: string }>('POST', '/session', { email, password: 'a made-up password' });
  const refused = async (question: Promise<unknown>) => {
    const error: HttpErrorResponse = await question.then(
      () => {
        throw new Error('It was accepted');
      },
      (refusal) => refusal,
    );
    return [error.status, error.error.code];
  };

  it('registers a company that enters only after confirming', async () => {
    const person = { name: 'Pepe', email: 'pepe@example.com', phone: '3515550134', password: 'x' };
    const company = { name: 'Don Pepe', cuit: '20123456786', type: 'RETAILER' };
    await ask('POST', '/registrations', { company, person });

    expect(await refused(signIn(person.email))).toEqual([403, 'EMAIL_NOT_CONFIRMED']);
    const { email, password } = person;
    const confirm = (code: string) =>
      ask('POST', '/email-confirmations', { email, password, code });
    expect(await refused(confirm('000000'))).toEqual([401, 'INVALID_CODE']);
    await confirm('123456');
    expect(await signIn(email)).toEqual({
      ...{ name: 'Pepe', role: 'ADMIN', company: 'Don Pepe', sellsToCompanies: false },
    });
  });

  it('lets a company register again while nobody confirmed it', async () => {
    const person = { name: 'Pepe', email: 'pepe@example.com', phone: '3515550134', password: 'x' };
    const company = { name: 'Don Pepe', cuit: '20123456786', type: 'RETAILER' };
    await ask('POST', '/registrations', { company, person });

    await ask('POST', '/registrations', { company, person });
    expect(
      await refused(
        ask('POST', '/registrations', { company: { ...company, cuit: '30710000022' }, person }),
      ),
    ).toEqual([409, 'CUIT_TAKEN']);
  });

  it('keeps each company in its own products', async () => {
    expect(await refused(ask('GET', '/products'))).toEqual([401, 'SESSION_REQUIRED']);
    await signIn('admin@kiosco.example');

    expect(await refused(ask('GET', '/products/10'))).toEqual([404, 'NOT_FOUND']);
    expect(await ask('GET', '/products/20')).toMatchObject({ name: 'Coca grande', available: 14 });
  });

  it('never keeps a password', async () => {
    const password = 'a made-up password';
    const person = { name: 'Pepe', email: 'pepe@example.com', phone: '3515550134', password };
    const company = { name: 'Don Pepe', cuit: '20123456786', type: 'RETAILER' };
    await ask('POST', '/registrations', { company, person });
    await ask('POST', '/email-confirmations', { email: person.email, password, code: '123456' });
    await ask('POST', '/invitations/accept', { token: 'demo', ...person });
    await signIn(person.email);

    const kept = JSON.stringify({ ...localStorage });
    expect(kept).toContain('pepe@example.com');
    expect(kept).not.toContain(password);
  });
});
