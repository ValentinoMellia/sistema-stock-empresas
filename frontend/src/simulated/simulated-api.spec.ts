import {
  HttpClient,
  HttpErrorResponse,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { Data } from './data';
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
      ...{
        name: 'Pepe',
        role: 'ADMIN',
        company: 'Don Pepe',
        sellsToCompanies: false,
        twoFactor: false,
      },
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

  it('asks for the password only to turn the double check off', async () => {
    await signIn('operador@distribuidora.example');
    const change = (body: object) => ask('PUT', '/session/two-factor', body);
    const twoFactor = async () => (await ask<{ twoFactor: boolean }>('GET', '/session')).twoFactor;
    await change({ enabled: true });
    expect(await twoFactor()).toBe(true);

    expect(await refused(change({ enabled: false }))).toEqual([400, 'VALIDATION_ERROR']);
    const off = (password: string) => change({ enabled: false, password });
    expect(await refused(off('mal'))).toEqual([401, 'BAD_CREDENTIALS']);
    expect(await refused(off('muchas'))).toEqual([429, 'TOO_MANY_REQUESTS']);
    expect(await twoFactor()).toBe(true);
    await off('a made-up password');
    expect(await twoFactor()).toBe(false);
  });

  it('does not send another code to who did not start to sign in', async () => {
    const resend = () => ask('POST', '/session/code/resend');
    expect(await refused(resend())).toEqual([401, 'SESSION_REQUIRED']);
    expect(await refused(ask('POST', '/session/code', { code: '123456' }))).toEqual([
      ...[401, 'INVALID_CODE'],
    ]);

    await signIn('codigo@distribuidora.example');
    await resend();
  });

  it('does not create nor edit a product without a barcode', async () => {
    await signIn('operador@distribuidora.example');
    const product = { code: 'N-1', name: 'Gaseosa', version: 0 };
    const before = await ask('GET', '/products');

    for (const barcode of [undefined, null, '', '   ']) {
      for (const [method, path] of [
        ['POST', '/products'],
        ['PUT', '/products/10'],
      ]) {
        await expect(ask(method, path, { ...product, barcode })).rejects.toMatchObject({
          status: 400,
          error: {
            code: 'VALIDATION_ERROR',
            errors: [{ field: 'barcode', message: 'Falta el código de barras' }],
          },
        });
      }
    }
    expect(await ask('GET', '/products')).toEqual(before);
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

  it('says what is left of each product that does not reach', async () => {
    await signIn('operador@distribuidora.example');
    const body = { destinationId: 3, lines: [{ productId: 10, quantity: 291 }] };

    await expect(ask('POST', '/shipments', body, 'a')).rejects.toMatchObject({
      error: {
        code: 'NOT_ENOUGH_STOCK',
        data: { products: [{ productId: 10, requested: 291, available: 290 }] },
      },
    });
  });

  it('looks at whose each product is, then at its barcode, then at its stock', async () => {
    await signIn('operador@distribuidora.example');
    const send = (key: string, ...wanted: [productId: number, quantity: number][]) => {
      const lines = wanted.map(([productId, quantity]) => ({ productId, quantity }));
      return ask('POST', '/shipments', { destinationId: 2, lines }, key);
    };
    const before = await ask('GET', '/products/10');

    // Of another company, next to one without a barcode: nothing is said about the barcode.
    expect(await refused(send('a', [20, 1], [12, 1]))).toEqual([404, 'NOT_FOUND']);
    // Without stock nor barcode, and in the order of the server: all of them, by id.
    await expect(send('b', [50, 5], [10, 1], [12, 99])).rejects.toMatchObject({
      status: 409,
      error: { code: 'BARCODE_REQUIRED', data: { productIds: [12, 50] } },
    });
    expect(await ask('GET', '/products/10')).toEqual(before);

    const { version } = await ask<{ version: number }>('GET', '/products/12');
    const fixed = { code: 'F-10', name: 'Fiambre por kilo', barcode: '7791234500116', version };
    await ask('PUT', '/products/12', fixed);
    await send('b', [12, 1]);
  });

  it('takes no more than 100 products in a shipment, nor one of them twice', async () => {
    await signIn('operador@distribuidora.example');
    const send = (lines: object[], key: string) =>
      ask('POST', '/shipments', { destinationId: 2, lines }, key);
    const many = (count: number) =>
      Array.from({ length: count }, (_, i) => ({ productId: i, quantity: 1 }));

    expect(await refused(send(many(101), 'a'))).toEqual([400, 'VALIDATION_ERROR']);
    // Exactly 100 get to the products, and there they are not found.
    expect(await refused(send(many(100), 'b'))).toEqual([404, 'NOT_FOUND']);
    const twice = { productId: 10, quantity: 1 };
    expect(await refused(send([twice, twice], 'c'))).toEqual([400, 'VALIDATION_ERROR']);
  });

  it('takes from 1 to 1.000.000 of each product in a shipment, without decimals', async () => {
    await signIn('operador@distribuidora.example');
    const send = (quantity: number, key: string) =>
      ask('POST', '/shipments', { destinationId: 2, lines: [{ productId: 10, quantity }] }, key);

    for (const [i, quantity] of [0, 1.5, 1_000_001].entries()) {
      expect(await refused(send(quantity, `a${i}`))).toEqual([400, 'VALIDATION_ERROR']);
    }
    expect(await refused(send(1_000_000, 'b'))).toEqual([409, 'NOT_ENOUGH_STOCK']);
  });

  it('does not find who to send to, nor what to send, when it is not there for you', async () => {
    await signIn('plataforma@example.com');
    await ask('POST', '/platform/companies/3/suspend', { reason: 'No paga' });
    await signIn('operador@distribuidora.example');
    const send = (destinationId: number, productId: number, key: string) =>
      ask('POST', '/shipments', { destinationId, lines: [{ productId, quantity: 1 }] }, key);

    expect(await refused(send(999, 10, 'a'))).toEqual([404, 'NOT_FOUND']);
    expect(await refused(send(3, 10, 'b'))).toEqual([404, 'NOT_FOUND']);
    expect(await refused(send(2, 20, 'c'))).toEqual([404, 'NOT_FOUND']);
    expect(await refused(send(1, 10, 'd'))).toEqual([400, 'VALIDATION_ERROR']);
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

  it('names in the stock history the other company, and not its people', async () => {
    await signIn('admin@kiosco.example');
    await ask('POST', '/shipments/57/reject', { reason: 'No lo pedimos', version: 0 });
    await signIn('operador@distribuidora.example');

    const { content } = await ask<{ content: object[] }>('GET', '/products/10/movements');
    expect(content[0]).toMatchObject({ type: 'SHIPMENT_RETURNED', user: null });
    expect(content[0]).toMatchObject({ otherCompany: 'Kiosco La Esquina' });
    expect(content[1]).toMatchObject({ user: 'Lucía Ejemplo', otherCompany: null });
  });

  it('counts and rejects nothing of a suspended company, after looking who asks', async () => {
    await signIn('plataforma@example.com');
    await ask('POST', '/platform/companies/1/suspend', { reason: 'No paga' });
    const other = [409, 'OTHER_COMPANY_SUSPENDED'];
    const count = (version: number, ...lines: object[]) =>
      ask('POST', '/shipments/57/count', { version, lines });
    const written = { lineId: 1, quantity: 24 };
    const reject = (reason: string, version = 0) =>
      ask('POST', '/shipments/57/reject', { reason, version });

    await signIn('admin@almacen.example');
    expect(await refused(count(0, written))).toEqual([404, 'NOT_FOUND']);
    await signIn('admin@kiosco.example');
    // Before the version and the lines, which are not looked at.
    expect(await refused(count(7, written))).toEqual(other);
    expect(await refused(reject('Ya no', 7))).toEqual(other);
    // A badly written request is refused before looking anything up.
    const badly = [400, 'VALIDATION_ERROR'];
    expect(await refused(reject(' '))).toEqual(badly);
    expect(await refused(count(0))).toEqual(badly);
    for (const quantity of [null, -1]) {
      expect(await refused(count(0, { lineId: 1, quantity }))).toEqual(badly);
    }
    expect(await ask('GET', '/shipments/57')).toMatchObject({ status: 'IN_TRANSIT', actions: [] });
  });

  it('answers no difference of a suspended company', async () => {
    await signIn('plataforma@example.com');
    await ask('POST', '/platform/companies/3/suspend', { reason: 'No paga' });
    await signIn('operador@distribuidora.example');
    const answer = (action: string, body: object) =>
      ask('POST', `/shipments/54/${action}`, { version: 1, ...body });
    const other = [409, 'OTHER_COMPANY_SUSPENDED'];

    expect(await refused(answer('accept-difference', {}))).toEqual(other);
    expect(await refused(answer('reject-difference', { reason: 'Salieron 24' }))).toEqual(other);
    expect(await refused(answer('reject-difference', { reason: ' ' }))).toEqual([
      ...[400, 'VALIDATION_ERROR'],
    ]);
    expect(await ask('GET', '/shipments/54')).toMatchObject({
      status: 'WITH_DIFFERENCES',
      actions: [],
    });
  });

  it('reserves, releases and takes out the stock of a purchase', async () => {
    const [seller, buyer] = ['operador@distribuidora.example', 'admin@kiosco.example'];
    const as = async <T = { id: number; version: number; actions: string[] }>(
      email: string,
      ...question: Parameters<typeof ask>
    ) => {
      await signIn(email);
      return ask<T>(...question);
    };
    const stock = () => as<{ stock: number; available: number }>(seller, 'GET', '/products/10');
    const start = await stock();
    const lines = [{ productId: 10, quantity: 20, seenPrice: 1500 }];
    const wanted = { supplierId: 1, lines };
    const sent = await as(buyer, 'POST', '/purchases', wanted, 'one');
    expect((await as(buyer, 'POST', '/purchases', wanted, 'one')).id).toBe(sent.id);
    const address = `/purchases/${sent.id}`;
    expect(await stock()).toEqual(start);
    const linesFor = async (email: string) =>
      (await as<{ lines: object[] }>(email, 'GET', address)).lines;
    expect(await linesFor(seller)).toMatchObject([{ available: start.available }]);
    expect(await linesFor(buyer)).toMatchObject([{ stock: null, available: null }]);

    const cheap = { ...wanted, lines: [{ ...lines[0], seenPrice: 1 }] };
    expect(await refused(as(buyer, 'POST', '/purchases', cheap, 'two'))).toEqual([
      ...[409, 'PRICE_CHANGED'],
    ]);
    const hidden = { ...wanted, lines: [{ ...lines[0], productId: 12 }] };
    expect(await refused(as(buyer, 'POST', '/purchases', hidden, 'three'))).toEqual([
      ...[409, 'PRODUCT_UNAVAILABLE'],
    ]);
    const accept = (email: string, version: number) =>
      as(email, 'POST', `${address}/accept`, { version });
    expect(await refused(accept(buyer, 0))).toEqual([403, 'COMPANY_DOES_NOT_SELL']);
    expect(await refused(as('admin@almacen.example', 'GET', address))).toEqual([404, 'NOT_FOUND']);

    await accept(seller, 0);
    expect(await stock()).toMatchObject({
      ...{ stock: start.stock, available: start.available - 20 },
    });
    await as(seller, 'POST', `${address}/hold`, { version: 1 });
    expect(await stock()).toMatchObject({ available: start.available });
    const change = { version: 2, lines: [{ ...lines[0], quantity: 15 }] };
    expect((await as(buyer, 'PUT', `${address}/lines`, change)).actions).toEqual([
      ...['lines', 'cancel'],
    ]);
    const adjust = (quantity: number) => {
      const body = { version: 3, lines: [{ productId: 10, quantity }] };
      return as(seller, 'POST', `${address}/adjust`, body);
    };
    expect(await refused(adjust(0))).toEqual([400, 'VALIDATION_ERROR']);
    await adjust(12);
    expect(await stock()).toMatchObject({ available: start.available - 12 });
    await as(buyer, 'POST', `${address}/confirm-adjustment`, { version: 4 });
    await as(seller, 'POST', `${address}/dispatch`, { version: 5 }, 'four');
    expect(await stock()).toMatchObject({
      ...{ stock: start.stock - 12, available: start.available - 12 },
    });
    const cancel = { version: 6, reason: 'Ya no' };
    expect(await refused(as(buyer, 'POST', `${address}/cancel`, cancel))).toEqual([
      ...[409, 'INVALID_STATUS'],
    ]);
  });

  it('does not find a suspended supplier to send a purchase to', async () => {
    await signIn('plataforma@example.com');
    await ask('POST', '/platform/companies/1/suspend', { reason: 'No paga' });
    await signIn('admin@kiosco.example');
    const lines = [{ productId: 10, quantity: 1, seenPrice: 1500 }];
    const send = (supplierId: number) =>
      ask('POST', '/purchases', { supplierId, lines }, `to ${supplierId}`);

    expect(await refused(send(1))).toEqual([404, 'NOT_FOUND']);
    expect(await refused(send(999))).toEqual([404, 'NOT_FOUND']);
  });

  it.each(['admin@kiosco.example', 'operador@distribuidora.example'])(
    'lets %s cancel a purchase that nobody answered',
    async (email) => {
      await signIn(email);
      const { actions, status } = await ask<{ actions: string[]; status: string }>(
        ...['GET', '/purchases/128'],
      );
      expect(status).toBe('SENT');
      expect(actions).toContain('cancel');

      const cancel = { version: 0, reason: 'Ya no' };
      expect(await ask('POST', '/purchases/128/cancel', cancel)).toMatchObject({
        status: 'CANCELLED',
      });
    },
  );

  it.each([
    ['admin@kiosco.example', 1],
    ['operador@distribuidora.example', 2],
  ])('offers %s nothing while the other company is suspended', async (email, other) => {
    await signIn('plataforma@example.com');
    await ask('POST', `/platform/companies/${other}/suspend`, { reason: 'No paga' });
    await signIn(email);

    expect(await ask('GET', '/purchases/128')).toMatchObject({ actions: [] });
  });

  it('dispatches a purchase only as it was seen, and repeats it for the same key', async () => {
    await signIn('operador@distribuidora.example');
    await ask('POST', '/purchases/128/accept', { version: 0 });
    const dispatch = (version: number, key: string) =>
      ask<{ id: number }>('POST', '/purchases/128/dispatch', { version }, key);

    expect(await refused(dispatch(0, 'old'))).toEqual([409, 'VERSION_CONFLICT']);
    const { id } = await dispatch(1, 'seen');
    // The key is looked at first: the purchase is not in that version any more.
    expect((await dispatch(1, 'seen')).id).toBe(id);
    expect(await refused(dispatch(1, 'another'))).toEqual([409, 'VERSION_CONFLICT']);
  });

  it('keeps one administrator, and the team closed to the rest', async () => {
    await signIn('operador@distribuidora.example');
    expect(await refused(ask('GET', '/users'))).toEqual([403, 'NOT_ALLOWED']);
    await signIn('supervisor@distribuidora.example');
    expect(await refused(ask('GET', '/invitations'))).toEqual([403, 'NOT_ALLOWED']);

    await signIn('admin@distribuidora.example');
    expect(await refused(ask('PUT', '/users/1/role', { role: 'OPERATOR' }))).toEqual([
      ...[409, 'LAST_ADMIN'],
    ]);
    expect(await refused(ask('POST', '/users/1/deactivate'))).toEqual([409, 'LAST_ADMIN']);
    // Somebody of another company.
    expect(await refused(ask('POST', '/users/5/deactivate'))).toEqual([404, 'NOT_FOUND']);
    expect(await refused(ask('PUT', '/users/3/role', { role: 'PLATFORM_ADMIN' }))).toEqual([
      ...[400, 'VALIDATION_ERROR'],
    ]);
    await ask('PUT', '/users/3/role', { role: 'ADMIN' });
    await ask('POST', '/users/1/deactivate');
    expect(await refused(ask('GET', '/users'))).toEqual([401, 'SESSION_REQUIRED']);
  });

  it('does not stop selling with purchases without finishing', async () => {
    await signIn('admin@distribuidora.example');
    const body = { type: 'DISTRIBUTOR', sellsToCompanies: false, delivers: true };

    expect(await refused(ask('PUT', '/company/settings', body))).toEqual([409, 'OPEN_PURCHASES']);
  });

  it('stops a company, and only the platform can', async () => {
    await signIn('admin@distribuidora.example');
    const stop = (reason: string) => ask('POST', '/platform/companies/2/suspend', { reason });
    expect(await refused(stop('Datos falsos'))).toEqual([403, 'NOT_ALLOWED']);

    await signIn('plataforma@example.com');
    expect(await refused(stop(' '))).toEqual([400, 'VALIDATION_ERROR']);
    await stop('Datos falsos');
    expect(await refused(stop('Otra vez'))).toEqual([409, 'INVALID_STATUS']);
    expect(await refused(ask('GET', '/purchases'))).toEqual([403, 'NOT_ALLOWED']);
    expect(await refused(signIn('admin@kiosco.example'))).toEqual([403, 'COMPANY_SUSPENDED']);
  });

  it('says that the other company is suspended with its own code', async () => {
    await signIn('plataforma@example.com');
    await ask('POST', '/platform/companies/1/suspend', { reason: 'No paga' });
    await signIn('admin@kiosco.example');
    const lines = [{ productId: 10, quantity: 1, seenPrice: 1500 }];
    const other = [409, 'OTHER_COMPANY_SUSPENDED'];

    expect(await refused(ask('POST', '/purchases', { supplierId: 1, lines }, 'a'))).toEqual([
      ...[404, 'NOT_FOUND'],
    ]);
    const cancel = { version: 0, reason: 'Ya no' };
    expect(await refused(ask('POST', '/purchases/128/cancel', cancel))).toEqual(other);
  });

  it('does not tell in the list of invitations who already has an account', async () => {
    await signIn('admin@distribuidora.example');
    await ask('POST', '/invitations', { email: 'admin@kiosco.example', role: 'OPERATOR' });

    const { content } = await ask<{ content: object[] }>('GET', '/invitations');
    expect(content).toEqual([expect.objectContaining({ email: 'admin@kiosco.example' })]);
  });

  it('tells the changes only to who joined, and never of what is not published', async () => {
    const news = async (email: string) => {
      await signIn(email);
      const { content } = await ask<{ content: { product: string; isNew: boolean }[] }>(
        ...(['GET', '/news'] as const),
      );
      return content;
    };
    await signIn('admin@distribuidora.example');
    const { version } = await ask<{ version: number }>('GET', '/products/12');
    await ask('PUT', '/products/12/price', { price: 900, version });

    const seen = await news('admin@kiosco.example');
    expect(seen.map(({ product }) => product)).not.toContain('Fiambre por kilo');
    // Invited to that one, but they did not accept yet.
    expect(seen.map(({ product }) => product)).not.toContain('Yerba 1 kg');
    await ask('POST', '/memberships/61/accept');
    expect((await news('admin@kiosco.example')).map(({ product }) => product)).toContain(
      'Yerba 1 kg',
    );
    expect(await refused(ask('POST', '/memberships/61/accept'))).toEqual([409, 'INVALID_STATUS']);
    await signIn('admin@almacen.example');
    expect(await refused(ask('POST', '/memberships/61/accept'))).toEqual([404, 'NOT_FOUND']);
    expect(await refused(ask('POST', '/network', { name: 'Red' }))).toEqual([
      ...[403, 'COMPANY_DOES_NOT_SELL'],
    ]);
  });

  it('shows the activity of the company to who can see it, and only theirs', async () => {
    interface Row {
      type: string;
      user: string | null;
      otherCompany: string | null;
    }
    const activity = async (params: Record<string, string> = {}) =>
      (await firstValueFrom(http.get<{ content: Row[] }>('/api/v1/activity', { params }))).content;
    await signIn('operador@distribuidora.example');
    expect(await refused(activity())).toEqual([403, 'NOT_ALLOWED']);

    await signIn('supervisor@distribuidora.example');
    const rows = await activity();
    const others = rows.filter(({ otherCompany }) => otherCompany);
    expect(others.length).toBeGreaterThan(0);
    expect(others.every(({ user }) => user === null)).toBe(true);
    const mine = await activity({ userId: '2' });
    expect(new Set(mine.map(({ user }) => user))).toEqual(new Set(['Martín Ficticio']));
    // Somebody of another company is not a filter.
    expect(await activity({ userId: '5' })).toEqual([]);
    const long = { from: '2026-01-01T00:00:00Z', to: '2026-06-01T00:00:00Z' };
    expect(await refused(activity(long))).toEqual([400, 'VALIDATION_ERROR']);

    await signIn('admin@kiosco.example');
    const theirs = await activity();
    expect(theirs.map(({ otherCompany }) => otherCompany)).toContain('Distribuidora del Centro');
    expect(theirs.map(({ otherCompany }) => otherCompany)).not.toContain('Almacén Don Pepe');
  });

  it('changes a forgotten password only with the code, and says nothing about the account', async () => {
    const reset = (email: string, code = '123456', password = 'another made-up one') =>
      ask('POST', '/password-resets/confirmations', { email, code, password });
    await ask('POST', '/password-resets', { email: 'nobody@example.com' });
    const person = { name: 'Pepe', email: 'pepe@example.com', phone: '3515550134', password: 'x' };
    const company = { name: 'Don Pepe', cuit: '20123456786', type: 'RETAILER' };
    await ask('POST', '/registrations', { company, person });

    // No account, and one that nobody confirmed.
    expect(await refused(reset('nobody@example.com'))).toEqual([401, 'INVALID_CODE']);
    expect(await refused(reset(person.email))).toEqual([401, 'INVALID_CODE']);
    const email = 'admin@kiosco.example';
    expect(await refused(reset(email, '000000'))).toEqual([401, 'INVALID_CODE']);
    expect(await refused(reset(email, '123456', 'short'))).toEqual([400, 'VALIDATION_ERROR']);
    await reset(email);
    expect(JSON.stringify({ ...localStorage })).not.toContain('another made-up one');
  });

  it('forgets a half done sign in when the password changes', async () => {
    const email = 'codigo@distribuidora.example';
    await signIn(email);
    const password = 'another made-up one';
    await ask('POST', '/password-resets/confirmations', { email, code: '123456', password });

    expect(await refused(ask('POST', '/session/code', { code: '123456' }))).toEqual([
      ...[401, 'INVALID_CODE'],
    ]);
  });

  it('does not change the password of who left, nor of a suspended company', async () => {
    const email = 'admin@kiosco.example';
    const reset = () =>
      ask('POST', '/password-resets/confirmations', {
        email,
        code: '123456',
        password: 'another made-up one',
      });
    await reset();
    const stored = Object.keys(localStorage)[0];
    const change = (edit: (data: Data) => void) => {
      const data: Data = JSON.parse(localStorage.getItem(stored)!);
      edit(data);
      localStorage.setItem(stored, JSON.stringify(data));
    };
    const person = (data: Data) => data.people.find((other) => other.email === email)!;

    change((data) => (person(data).active = false));
    expect(await refused(reset())).toEqual([401, 'INVALID_CODE']);
    change((data) => {
      person(data).active = true;
      data.companies.find(({ id }) => id === person(data).companyId)!.suspended = true;
    });
    expect(await refused(reset())).toEqual([401, 'INVALID_CODE']);
  });
});
