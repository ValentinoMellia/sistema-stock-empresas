import { CONFLICT, CREATED, openScreen } from '../../testing/screen';
import { PURCHASE_ROUTES } from './purchase.routes';

const ROUTES = [
  { path: 'purchases', children: PURCHASE_ROUTES },
  { path: 'shipments/:id', children: [] },
];
const PURCHASE = '/api/v1/purchases/128';
const line = (id: number, name: string, unitPrice: number, asked: number, available: number) => ({
  ...{ id, productId: id + 100, name, barcode: null, unitPrice, requestedQuantity: asked },
  ...{ acceptedQuantity: null as number | null, stock: available + 10, available },
});
const SENT = {
  ...{ id: 128, side: 'SOLD', buyer: 'Kiosco Don Pepe', supplier: 'Distribuidora Norte' },
  ...{ supplierId: 1, status: 'SENT', shipment: null, total: 34200, version: 2 },
  createdAt: '2026-01-10T12:00:00Z',
  actions: ['accept', 'adjust', 'reject'],
  lines: [line(1, 'Alfajor triple', 800, 24, 260), line(2, 'Gaseosa cola', 1500, 10, 290)],
  events: [{ id: 1, type: 'SENT', user: 'Pepe', reason: null, createdAt: '2026-01-10T12:00:00Z' }],
};
const ACCEPTED = {
  ...{ ...SENT, status: 'ACCEPTED', version: 3, actions: ['dispatch', 'hold', 'cancel'] },
  lines: SENT.lines.map((l) => ({ ...l, acceptedQuantity: l.requestedQuantity })),
};

async function open(purchase: object = SENT) {
  const screen = await openScreen(ROUTES, '/purchases/128');
  (await screen.asked(PURCHASE)).flush(purchase);
  await screen.stable();
  return screen;
}

describe('Answering a purchase', () => {
  it('is accepted as it was asked, once', async () => {
    const { box, press, asked, server, text, stable } = await open();
    expect(box('Vas a mandar de Alfajor triple').value).toBe('24');
    ['260', '$ 34.200'].forEach((part) => expect(text()).toContain(part));

    press('Aceptar pedido');
    press('Aceptar pedido');
    const request = await asked(`${PURCHASE}/accept`, 'POST');
    expect(request.request.body).toEqual({ version: 2 });
    request.flush({});
    (await asked(PURCHASE)).flush(ACCEPTED);
    await stable();
    server.expectNone(`${PURCHASE}/accept`);
    expect(text()).toContain('La mercadería quedó reservada');
  });

  it('sends the lower quantities so the buyer confirms them', async () => {
    const { write, press, has, asked, text, stable } = await open();
    write('Vas a mandar de Alfajor triple', '12');
    expect(has('Aceptar pedido')).toBe(false);
    expect(text()).toContain('$ 24.600');

    press('Aceptar con menos');
    const request = await asked(`${PURCHASE}/adjust`, 'POST');
    expect(request.request.body).toEqual({
      lines: [
        { productId: 101, quantity: 12 },
        { productId: 102, quantity: 10 },
      ],
      version: 2,
    });
    request.flush({});
    (await asked(PURCHASE)).flush({ ...SENT, status: 'ADJUSTED', actions: ['cancel'] });
    await stable();
    expect(text()).toContain('Kiosco Don Pepe lo tiene que confirmar');
  });

  it('says how many there are of each product when it is not enough', async () => {
    const lines = [line(1, 'Alfajor triple', 800, 24, 5), line(2, 'Gaseosa cola', 1500, 10, 0)];
    const { text, press, box, server } = await open({ ...SENT, lines });
    expect(text()).toContain('Solo hay 5 unidades');
    expect(text()).toContain('No queda ninguna');

    press('Aceptar pedido');
    await vi.waitFor(() =>
      expect(document.activeElement).toBe(box('Vas a mandar de Alfajor triple')),
    );
    server.expectNone(`${PURCHASE}/accept`);
  });

  it.each([
    ['', 'Si no mandás ninguna, poné 0'],
    ['1,5', 'número entero'],
    ['25', 'Te pidieron 24 unidades'],
  ])('does not send "%s"', async (quantity, message) => {
    const { write, press, text, server } = await open();
    write('Vas a mandar de Alfajor triple', quantity);
    press('Aceptar con menos');

    expect(text()).toContain(message);
    server.expectNone(`${PURCHASE}/adjust`);
  });

  it('is rejected, and not lowered, when nothing can be sent', async () => {
    const { write, press, asked, element, text, server, stable } = await open();
    write('Vas a mandar de Alfajor triple', '0');
    write('Vas a mandar de Gaseosa cola', '0');
    press('Aceptar con menos');
    await stable();
    expect(element().querySelector('[role=alert]')?.textContent).toContain('rechazá el pedido');
    server.expectNone(`${PURCHASE}/adjust`);

    press('Rechazar');
    write('Motivo', 'No tenemos stock');
    press('Rechazar pedido');
    const request = await asked(`${PURCHASE}/reject`, 'POST');
    expect(request.request.body).toEqual({ reason: 'No tenemos stock', version: 2 });
    request.flush({});
    (await asked(PURCHASE)).flush({ ...SENT, status: 'REJECTED', actions: [] });
    await stable();
    expect(text()).toContain('Rechazaste el pedido');
  });

  it('keeps what was written when the buyer changes the purchase', async () => {
    const { write, press, asked, box, text, has, stable } = await open();
    write('Vas a mandar de Alfajor triple', '12');
    press('Aceptar con menos');
    const request = await asked(`${PURCHASE}/adjust`, 'POST');
    request.flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    // The server may write the lines again, with other numbers.
    const lines = SENT.lines.map((l) => ({ ...l, id: l.id + 50, requestedQuantity: 30 }));
    (await asked(PURCHASE)).flush({ ...SENT, version: 3, lines });
    await stable();

    expect(text()).toContain('Mirá cómo quedó');
    expect(box('Vas a mandar de Alfajor triple').value).toBe('12');
    expect(box('Vas a mandar de Gaseosa cola').value).toBe('30');
    expect(has('Aceptar pedido')).toBe(false);
  });

  it('keeps what was written when there is no connection', async () => {
    const { write, press, asked, box, has, stable } = await open();
    write('Vas a mandar de Alfajor triple', '12');
    press('Aceptar con menos');
    (await asked(`${PURCHASE}/adjust`, 'POST')).error(new ProgressEvent('error'));
    (await asked(PURCHASE)).error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(has('Probar de nuevo')).toBe(true));
    press('Probar de nuevo');
    (await asked(PURCHASE)).flush(SENT);
    await stable();

    expect(box('Vas a mandar de Alfajor triple').value).toBe('12');
  });

  it('does not take what was written to another purchase', async () => {
    const { write, router, asked, box, stable } = await open();
    write('Vas a mandar de Alfajor triple', '12');
    router.navigateByUrl('/purchases/127');
    (await asked('/api/v1/purchases/127')).flush({ ...SENT, id: 127 });
    await stable();

    expect(box('Vas a mandar de Alfajor triple').value).toBe('24');
  });

  it('cannot be changed nor rejected while the answer is on its way', async () => {
    const { write, press, asked, box, dialog, stable } = await open();
    write('Vas a mandar de Alfajor triple', '12');
    press('Aceptar con menos');
    await asked(`${PURCHASE}/adjust`, 'POST');
    write('Vas a mandar de Alfajor triple', '15');
    press('Rechazar');

    expect(dialog()).toBeNull();
    expect(box('Vas a mandar de Alfajor triple').disabled).toBe(true);
  });

  it('only rejects what was in sight when the dialog was opened', async () => {
    const { press, write, asked, stable } = await open();
    press('Aceptar pedido');
    const refused = await asked(`${PURCHASE}/accept`, 'POST');
    refused.flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    const reading = await asked(PURCHASE);
    press('Rechazar');
    reading.flush({ ...SENT, version: 3 });
    await stable();
    write('Motivo', 'No tenemos stock');
    press('Rechazar pedido');

    const { body } = (await asked(`${PURCHASE}/reject`, 'POST')).request;
    expect(body.version).toBe(2);
  });

  it('shows how much is left when others sold it first', async () => {
    const { press, asked, text, element, stable } = await open();
    press('Aceptar pedido');
    const refused = await asked(`${PURCHASE}/accept`, 'POST');
    refused.flush({ code: 'NOT_ENOUGH_STOCK' }, CONFLICT);
    const lines = [SENT.lines[0], line(2, 'Gaseosa cola', 1500, 10, 4)];
    (await asked(PURCHASE)).flush({ ...SENT, lines });
    await stable();

    expect(element().querySelector('[role=alert]')?.textContent).toContain('No alcanza el stock');
    expect(text()).toContain('Solo hay 4');
  });

  it('looks how it is now when the answer is lost', async () => {
    const { press, asked, text, stable } = await open();
    press('Aceptar pedido');
    (await asked(`${PURCHASE}/accept`, 'POST')).error(new ProgressEvent('error'));
    (await asked(PURCHASE)).flush(ACCEPTED);
    await stable();

    expect(text()).toContain('Mirá cómo está el pedido');
    expect(text()).toContain('Sale ahora');
  });
});

describe('Dispatching a purchase', () => {
  it('shows what is left, and leaves only once', async () => {
    const { text, press, asked, server, router } = await open(ACCEPTED);
    ['En stock', '270', '246', '$ 34.200'].forEach((part) => expect(text()).toContain(part));

    press('Despachar');
    expect(text()).toContain('¿Despachar 34 unidades?');
    press('Despachar');
    press('Despachar');
    const request = await asked(`${PURCHASE}/dispatch`, 'POST');
    expect(request.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
    expect(request.request.body).toEqual({ version: 3 });
    request.flush({ id: 57 }, CREATED);
    await vi.waitFor(() => expect(router.url).toBe('/shipments/57'));
    server.expectNone(`${PURCHASE}/dispatch`);
  });

  it('repeats the same key when the answer is lost', async () => {
    const { press, asked, element } = await open(ACCEPTED);
    press('Despachar');
    press('Despachar');
    const first = await asked(`${PURCHASE}/dispatch`, 'POST');
    first.error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(element().querySelector('dialog [role=alert]')).toBeTruthy());
    press('Despachar');

    const second = await asked(`${PURCHASE}/dispatch`, 'POST');
    expect(second.request.headers.get('Idempotency-Key')).toBe(
      first.request.headers.get('Idempotency-Key'),
    );
  });

  it('keeps the key when it is tried again over a newer version', async () => {
    const { press, asked, element, stable } = await open(ACCEPTED);
    press('Despachar');
    press('Despachar');
    const first = await asked(`${PURCHASE}/dispatch`, 'POST');
    first.error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(element().querySelector('dialog [role=alert]')).toBeTruthy());
    press('Volver');
    (await asked(PURCHASE)).flush({ ...ACCEPTED, version: 4 });
    await stable();
    press('Despachar');
    press('Despachar');

    const second = await asked(`${PURCHASE}/dispatch`, 'POST');
    expect(second.request.body).toEqual({ version: 4 });
    expect(second.request.headers.get('Idempotency-Key')).toBe(
      first.request.headers.get('Idempotency-Key'),
    );
  });

  it('only dispatches what was in sight when the dialog was opened', async () => {
    const { press, asked, stable } = await open(ACCEPTED);
    press('Pausar pedido');
    press('Pausar pedido');
    (await asked(`${PURCHASE}/hold`, 'POST')).flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    const reading = await asked(PURCHASE);
    press('Despachar');
    reading.flush({ ...ACCEPTED, version: 4 });
    await stable();
    press('Despachar');

    const { body } = (await asked(`${PURCHASE}/dispatch`, 'POST')).request;
    expect(body).toEqual({ version: 3 });
  });

  it('can be put on hold without saying why', async () => {
    const { press, asked, text, has, stable } = await open(ACCEPTED);
    press('Pausar pedido');
    press('Pausar pedido');
    const request = await asked(`${PURCHASE}/hold`, 'POST');
    expect(request.request.body).toEqual({ reason: null, version: 3 });
    request.flush({});
    (await asked(PURCHASE)).flush({ ...SENT, status: 'ON_HOLD', actions: ['cancel'] });
    await stable();

    expect(text()).toContain('Kiosco Don Pepe lo tiene que corregir');
    expect(text()).toContain('ya no está reservada');
    expect(has('Despachar')).toBe(false);
  });

  it('says why it was put on hold, when they write it', async () => {
    const { press, write, asked } = await open(ACCEPTED);
    press('Pausar pedido');
    write('Motivo (opcional)', 'Se rompieron 4');
    press('Pausar pedido');

    const { body } = (await asked(`${PURCHASE}/hold`, 'POST')).request;
    expect(body).toEqual({ reason: 'Se rompieron 4', version: 3 });
  });

  it('shows how it is now when it can no longer be dispatched', async () => {
    const { press, asked, has, element, stable } = await open(ACCEPTED);
    press('Despachar');
    press('Despachar');
    const refused = await asked(`${PURCHASE}/dispatch`, 'POST');
    refused.flush({ code: 'INVALID_STATUS' }, CONFLICT);
    (await asked(PURCHASE)).flush({ ...SENT, status: 'CANCELLED', actions: [] });
    await stable();

    expect(element().querySelector('[role=alert]')?.textContent).toContain('Mirá cómo quedó');
    expect(has('Despachar')).toBe(false);
  });

  async function refuseForBarcode(productIds?: number[]) {
    const screen = await open(ACCEPTED);
    screen.press('Despachar');
    screen.press('Despachar');
    const refused = { code: 'BARCODE_REQUIRED', data: productIds && { productIds } };
    (await screen.asked(`${PURCHASE}/dispatch`, 'POST')).flush(refused, CONFLICT);
    await screen.stable();
    await vi.waitFor(() => expect(screen.dialog()).toBeNull());
    return screen;
  }
  const links = (element: Element) =>
    [...element.querySelectorAll<HTMLAnchorElement>('app-banner a')].map((a) => ({
      text: a.textContent!.replace(/\s+/g, ' ').trim(),
      href: a.getAttribute('href'),
      target: a.target,
    }));
  const linkTo = (id: number, name: string) => ({
    text: `Cargar el código de ${name} (se abre en otra pestaña)`,
    href: `/stock/${id}/edit`,
    target: '_blank',
  });

  it('names the product without a barcode, with a link to load it', async () => {
    const { element, text, router } = await refuseForBarcode([102]);

    expect(text()).toContain(
      '«Gaseosa cola» no tiene código de barras. Cargáselo antes de mandarlo.',
    );
    expect(links(element())).toEqual([linkTo(102, 'Gaseosa cola')]);
    expect(document.activeElement?.tagName).toBe('APP-BANNER');
    expect(router.url).toBe('/purchases/128');
  });

  it('names all the products without a barcode', async () => {
    const { element, text } = await refuseForBarcode([101, 102]);

    expect(text()).toContain(
      '«Alfajor triple» y «Gaseosa cola» no tienen código de barras. ' +
        'Cargáselos antes de mandarlos.',
    );
    expect(links(element())).toEqual([linkTo(101, 'Alfajor triple'), linkTo(102, 'Gaseosa cola')]);
  });

  it.each([[[]], [undefined]])(
    'says the general message of the code when the products are %j',
    async (productIds) => {
      const { element, text } = await refuseForBarcode(productIds);

      expect(text()).toContain('Cargale el código de barras antes de mandarlo.');
      expect(links(element())).toEqual([]);
    },
  );

  it('forgets the missing barcode when it is tried again, with the same key', async () => {
    const screen = await open(ACCEPTED);
    const { press, asked, text, router } = screen;
    press('Despachar');
    press('Despachar');
    const first = await asked(`${PURCHASE}/dispatch`, 'POST');
    first.flush({ code: 'BARCODE_REQUIRED', data: { productIds: [102] } }, CONFLICT);
    await vi.waitFor(() => expect(text()).toContain('no tiene código de barras'));

    press('Despachar');
    await screen.stable();
    expect(text()).not.toContain('no tiene código de barras');
    press('Despachar');
    const second = await asked(`${PURCHASE}/dispatch`, 'POST');
    expect(second.request.headers.get('Idempotency-Key')).toBe(
      first.request.headers.get('Idempotency-Key'),
    );
    second.flush({ id: 57 }, CREATED);
    await vi.waitFor(() => expect(router.url).toBe('/shipments/57'));
  });

  it('does not offer what the server does not', async () => {
    const { has, text } = await open({ ...ACCEPTED, actions: [] });

    ['Despachar', 'Pausar pedido', 'Cancelar pedido', 'Aceptar pedido'].forEach((name) =>
      expect(has(name)).toBe(false),
    );
    expect(text()).toContain('Alfajor triple');
  });
});

describe('Cancelling a purchase, for who sells', () => {
  // What the server offers to who sells; "hold" is what it will add to an accepted one.
  it.each([
    ['SENT', ['accept', 'adjust', 'cancel', 'reject']],
    ['SENT', ['cancel']],
    ['ADJUSTED', ['cancel']],
    ['ON_HOLD', ['cancel']],
    ['ACCEPTED', ['cancel', 'dispatch']],
    ['ACCEPTED', ['cancel']],
    ['ACCEPTED', ['cancel', 'dispatch', 'hold']],
    ['ACCEPTED', ['cancel', 'hold']],
  ])('is offered once when it is %s with %j', async (status, actions) => {
    const { element } = await open({ ...(status === 'SENT' ? SENT : ACCEPTED), status, actions });

    const offered = [...element().querySelectorAll('button')].filter(
      (button) => button.textContent!.trim() === 'Cancelar pedido',
    );
    expect(offered).toHaveLength(1);
    element()
      .querySelectorAll('app-action-bar')
      .forEach((bar) => expect(bar.querySelector('button, a')).toBeTruthy());
  });

  it('is done with a reason over an accepted one', async () => {
    const { press, write, asked } = await open({ ...ACCEPTED, actions: ['cancel', 'dispatch'] });
    press('Cancelar pedido');
    write('Motivo', 'Se rompieron');
    press('Cancelar pedido');

    const { body } = (await asked(`${PURCHASE}/cancel`, 'POST')).request;
    expect(body).toEqual({ reason: 'Se rompieron', version: 3 });
  });
});
