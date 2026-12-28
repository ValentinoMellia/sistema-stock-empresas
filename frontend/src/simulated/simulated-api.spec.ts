import {
  HttpClient,
  HttpErrorResponse,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { forgetEverything, network, simulatedApi } from './simulated-api';

/** The screens are tried against this, so it has to refuse what the real server would refuse. */
describe('simulatedApi', () => {
  let http: HttpClient;

  beforeEach(() => {
    network.wait = 0;
    forgetEverything();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(withInterceptors([simulatedApi]))],
    });
    http = TestBed.inject(HttpClient);
  });

  const ask = <T = unknown>(method: string, path: string, body?: object, key?: string) =>
    firstValueFrom(
      http.request<T>(method, `/api/v1${path}`, {
        body,
        headers: key ? { 'Idempotency-Key': key } : {},
      }),
    );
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

  it('takes out the stock once for each key, and never what is reserved', async () => {
    await signIn('operador@distribuidora.example');
    const sell = (quantity: number, key?: string) =>
      ask('POST', '/products/10/movements', { type: 'OUTBOUND', quantity, reason: null }, key);

    await sell(6, 'a');
    await sell(6, 'a');
    expect(await ask('GET', '/products/10')).toMatchObject({ stock: 294, available: 284 });
    expect(await refused(sell(7, 'a'))).toEqual([422, 'KEY_REUSED']);
    expect(await refused(sell(6))).toEqual([400, 'VALIDATION_ERROR']);
    expect(await refused(sell(285, 'b'))).toEqual([409, 'NOT_ENOUGH_STOCK']);
  });

  it('lets only some correct the stock, and only the one they saw', async () => {
    const correct = (seenStock: number, newStock: number, key: string) => {
      const body = { newStock, seenStock, reason: 'conteo', version: 0 };
      return ask('POST', '/products/10/corrections', body, key);
    };
    await signIn('operador@distribuidora.example');
    expect(await refused(correct(300, 298, 'a'))).toEqual([403, 'NOT_ALLOWED']);

    await signIn('supervisor@distribuidora.example');
    expect(await refused(correct(299, 298, 'b'))).toEqual([409, 'STOCK_CHANGED']);
    expect(await refused(correct(300, 9, 'c'))).toEqual([409, 'BELOW_RESERVED']);
    await correct(300, 298, 'd');
    expect(await ask('GET', '/products/10/movements')).toMatchObject({
      content: [{ type: 'CORRECTION', quantity: -2, resultingStock: 298 }, {}, {}, {}],
    });
  });

  it('does not offer a product without a price, nor from a company that does not sell', async () => {
    const publish = (id: number) =>
      ask('PUT', `/products/${id}/publication`, { published: true, version: 0 });
    await signIn('operador@distribuidora.example');
    expect(await refused(publish(12))).toEqual([409, 'PRICE_REQUIRED']);

    await signIn('admin@kiosco.example');
    expect(await refused(publish(20))).toEqual([403, 'COMPANY_DOES_NOT_SELL']);
  });

  it('never creates nor loses stock between two companies', async () => {
    const stockOf = async (id: number) =>
      (await ask<{ stock: number }>('GET', `/products/${id}`)).stock;
    await signIn('operador@distribuidora.example');
    const [seller, buyer] = ['operador@distribuidora.example', 'admin@kiosco.example'];
    const before = await stockOf(10);
    const body = { destinationId: 2, lines: [{ productId: 10, quantity: 10 }] };
    const { id, lines } = await ask<{ id: number; lines: { id: number }[] }>(
      ...(['POST', '/shipments', body, 'x'] as const),
    );
    expect(await stockOf(10)).toBe(before - 10);
    const accept = () => ask('POST', `/shipments/${id}/accept-difference`, { version: 1 });
    expect(await refused(accept())).toEqual([409, 'VERSION_CONFLICT']);

    await signIn(buyer);
    const mine = await stockOf(20);
    const counted = [{ lineId: lines[0].id, quantity: 8, reason: 'DAMAGED' }];
    await ask('POST', `/shipments/${id}/count`, { version: 0, lines: counted });
    expect(await stockOf(20)).toBe(mine);
    expect(await refused(accept())).toEqual([403, 'NOT_ALLOWED']);

    await signIn(seller);
    await accept();
    expect(await stockOf(10)).toBe(before - 8);
    await signIn(buyer);
    expect(await stockOf(20)).toBe(mine + 8);

    await signIn('admin@almacen.example');
    expect(await refused(ask('GET', `/shipments/${id}`))).toEqual([404, 'NOT_FOUND']);
  });
});
