import { emptyStates } from '../../testing/screen';
import { CONFLICT, CREATED, openScreen, pageOf, paramsOf } from '../../testing/screen';
import { DELIVERY_NOTE_ROUTES, SHIPMENT_ROUTES } from './shipment.routes';

const ROUTES = [
  { path: 'shipments/:id/note', children: DELIVERY_NOTE_ROUTES },
  { path: 'shipments', children: SHIPMENT_ROUTES },
];
const KIOSK = { name: 'Kiosco Don Pepe' };
const SUMMARY = {
  id: 57,
  otherCompany: 'Kiosco Don Pepe',
  status: 'WITH_DIFFERENCES',
  purchaseId: 128,
  total: 34200,
  createdAt: '2026-01-10T12:00:00Z',
};
const line = (id: number, name: string, unitPrice: number | null, sent: number, more = {}) => ({
  ...{ id, name, barcode: null, unitPrice, sentQuantity: sent },
  ...{ receivedQuantity: null, differenceReason: null, ownName: null, ...more },
});
const SENT = {
  id: 57,
  side: 'SENT',
  origin: 'Distribuidora Norte',
  destination: KIOSK.name,
  status: 'IN_TRANSIT',
  purchaseId: 128,
  total: 34200,
  createdAt: '2026-01-10T12:00:00Z',
  version: 3,
  actions: [] as string[],
  lines: [line(1, 'Alfajor triple', 800, 24), line(2, 'Gaseosa cola', 1500, 10)],
  events: [
    {
      id: 1,
      type: 'DISPATCHED',
      user: 'Diego Paz',
      reason: null,
      createdAt: '2026-01-10T12:00:00Z',
    },
  ],
};
const DIFFERENT = {
  ...SENT,
  status: 'WITH_DIFFERENCES',
  actions: ['accept-difference', 'reject-difference'],
  lines: [
    line(1, 'Alfajor triple', 800, 24, { receivedQuantity: 20, differenceReason: 'MISSING' }),
    line(2, 'Gaseosa cola', 1500, 10, { receivedQuantity: 10 }),
  ],
};

describe('The list of shipments', () => {
  it('starts with what a seller sends, and changes to what they receive', async () => {
    const { asked, press, text, router } = await openScreen(ROUTES, '/shipments');
    const sent = await asked('/api/v1/shipments');
    expect(paramsOf(sent)).toEqual({ side: 'SENT', sort: 'createdAt,desc', page: '0' });
    sent.flush(pageOf([SUMMARY]));
    await vi.waitFor(() => expect(text()).toContain('Kiosco Don Pepe'));
    ['57', '128', '$ 34.200', 'Con diferencias'].forEach((part) => expect(text()).toContain(part));

    press('Los que recibo');
    expect(paramsOf(await asked('/api/v1/shipments'))['side']).toBe('RECEIVED');
    expect(router.url).toBe('/shipments?side=received');
  });

  it('goes back to the same place of the list', async () => {
    const { asked, press, router, stable } = await openScreen(
      ROUTES,
      '/shipments?side=received&page=2',
    );
    (await asked('/api/v1/shipments')).flush(pageOf([SUMMARY]));
    await stable();
    press('Kiosco Don Pepe, envío 57');
    (await asked('/api/v1/shipments/57')).flush(SENT);
    await stable();
    press('Envíos');
    await asked('/api/v1/shipments');

    expect(router.url).toBe('/shipments?side=received&page=2');
  });

  it('shows a company that does not sell all of theirs, without tabs', async () => {
    const { asked, has } = await openScreen(ROUTES, '/shipments', { sells: false });

    expect(paramsOf(await asked('/api/v1/shipments'))['side']).toBeUndefined();
    expect(has('Los que mando')).toBe(false);
    expect(has('Envío sin pedido')).toBe(false);
  });

  it('asks for the status and the text of the address, and ignores what does not exist', async () => {
    const { asked, router } = await openScreen(
      ROUTES,
      '/shipments?status=IN_TRANSIT&q=pepe&page=2',
    );
    expect(paramsOf(await asked('/api/v1/shipments'))).toEqual({
      ...{ side: 'SENT', status: 'IN_TRANSIT', q: 'pepe', sort: 'createdAt,desc', page: '1' },
    });

    router.navigateByUrl('/shipments?status=ANY&side=other');
    expect(paramsOf(await asked('/api/v1/shipments'))).toEqual({
      ...{ side: 'SENT', sort: 'createdAt,desc', page: '0' },
    });
  });
});

describe('A shipment, for who sends it', () => {
  async function openShipment(shipment: object) {
    const screen = await openScreen(ROUTES, '/shipments/57');
    (await screen.asked('/api/v1/shipments/57')).flush(shipment);
    await screen.stable();
    return screen;
  }

  it('shows what travels and what happened until now', async () => {
    const { text, has } = await openShipment(SENT);

    ['Envío 57 a Kiosco Don Pepe', 'Pedido 128', 'En camino', '$ 19.200', '$ 34.200'].forEach(
      (part) => expect(text()).toContain(part),
    );
    expect(text()).toContain('Diego Paz');
    expect(has('Aceptar la diferencia')).toBe(false);
  });

  it('explains a difference before choosing', async () => {
    const { text } = await openShipment(DIFFERENT);

    expect(text()).toContain('Kiosco Don Pepe contó menos');
    expect(text()).toContain('Faltan 4');
    expect(text()).toContain('No llegaron');
    expect(text()).toContain('se le suman 30 unidades y a vos te vuelven 4');
    expect(text()).toContain('$ 31.000');
  });

  it('does not offer to answer a difference while the other company is suspended', async () => {
    const { text } = await openShipment({ ...DIFFERENT, actions: [] });

    expect(text()).toContain('La otra empresa está suspendida. Vas a poder seguir');
    expect(text()).toContain('Kiosco Don Pepe contó menos');
    expect(text()).not.toContain('Si aceptás');
    expect(text()).not.toContain('Si no aceptás');
  });

  it('says that the total is zero when nothing arrived', async () => {
    const lines = SENT.lines.map((l) => ({
      ...l,
      receivedQuantity: 0,
      differenceReason: 'MISSING',
    }));
    const { text } = await openShipment({ ...DIFFERENT, lines });

    expect(text()).toContain('El total queda en $ 0');
  });

  it('accepts the difference with the version that was seen', async () => {
    const { asked, press, dialog, text, stable } = await openShipment(DIFFERENT);
    press('Aceptar la diferencia');
    press('Aceptar la diferencia');

    const request = await asked('/api/v1/shipments/57/accept-difference', 'POST');
    expect(request.request.body).toEqual({ version: 3 });
    request.flush({ ...DIFFERENT, status: 'RECEIVED', actions: [] });
    (await asked('/api/v1/shipments/57')).flush({
      ...{ ...DIFFERENT, status: 'RECEIVED', actions: [], version: 4 },
    });
    await stable();

    expect(dialog()).toBeNull();
    expect(text()).toContain('Aceptaste la diferencia');
    expect(document.activeElement?.tagName).toBe('APP-BANNER');
    expect(text()).toContain('Recibido');
  });

  it('asks why when the difference is not accepted', async () => {
    const { asked, press, write, box, server, stable } = await openShipment(DIFFERENT);
    press('No acepto');
    press('Pedir otro conteo');
    await stable();
    expect(box('Por qué').getAttribute('aria-invalid')).toBe('true');
    server.expectNone('/api/v1/shipments/57/reject-difference');

    write('Por qué', ' Salieron 24 ');
    press('Pedir otro conteo');
    const request = await asked('/api/v1/shipments/57/reject-difference', 'POST');
    expect(request.request.body).toEqual({ reason: 'Salieron 24', version: 3 });
  });

  it.each(['VERSION_CONFLICT', 'INVALID_STATUS'])(
    'shows how it is now when another person was faster: %s',
    async (code) => {
      const { asked, press, dialog, element, has, stable } = await openShipment(DIFFERENT);
      press('Aceptar la diferencia');
      press('Aceptar la diferencia');
      (await asked('/api/v1/shipments/57/accept-difference', 'POST')).flush({ code }, CONFLICT);
      (await asked('/api/v1/shipments/57')).flush({ ...SENT, version: 4 });
      await stable();

      expect(dialog()).toBeNull();
      expect(element().querySelector('[role=alert]')?.textContent).toContain('Mirá cómo quedó');
      expect(has('Aceptar la diferencia')).toBe(false);
    },
  );

  it('says that a shipment of others does not exist', async () => {
    const { asked, text, stable } = await openScreen(ROUTES, '/shipments/99');
    (await asked('/api/v1/shipments/99')).flush(
      { code: 'NOT_FOUND' },
      { status: 404, statusText: 'Not Found' },
    );
    await stable();

    expect(text()).toContain('No encontramos lo que buscás');
  });

  it('has a note to print, with the prices of the shipment', async () => {
    const { asked, text, has, stable } = await openScreen(ROUTES, '/shipments/57/note');
    (await asked('/api/v1/shipments/57')).flush({
      ...SENT,
      lines: [...SENT.lines, line(3, 'Bolsa de regalo', null, 1)],
    });
    await stable();

    expect(text()).toContain('Remito del envío 57');
    expect(text()).toContain('Distribuidora Norte');
    expect(text()).toContain('$ 15.000');
    expect(text()).toContain('Sin precio');
    expect(text()).toContain('Total: $ 34.200');
    expect(has('Imprimir o guardar PDF')).toBe(true);
  });

  it('keeps the note as it left, even if less was received', async () => {
    const { asked, text, stable } = await openScreen(ROUTES, '/shipments/57/note');
    const received = { ...DIFFERENT, status: 'RECEIVED', total: 31000 };
    (await asked('/api/v1/shipments/57')).flush(received);
    await stable();

    expect(text()).toContain('Total: $ 34.200');
    expect(text()).not.toContain('$ 31.000');
  });
});

describe('A shipment without a purchase', () => {
  const product = (id: number, name: string, available: number, price: number | null) => ({
    ...{ id, code: `C-${id}`, name, barcode: null, stock: available, reserved: 0, available },
    ...{ price, published: true, version: 0 },
  });
  const PRODUCTS = [product(7, 'Gaseosa cola', 290, 1500), product(8, 'Agua mineral', 80, 700)];

  async function openNew() {
    const screen = await openScreen(ROUTES, '/shipments/new');
    const products = await screen.asked('/api/v1/products');
    expect(paramsOf(products)).toMatchObject({ withoutStock: 'false' });
    products.flush(pageOf(PRODUCTS));
    await screen.stable();
    return screen;
  }

  async function choose(screen: Awaited<ReturnType<typeof openNew>>) {
    screen.write('¿A quién le mandás?', 'esquina');
    const companies = await screen.asked('/api/v1/companies');
    expect(paramsOf(companies)['q']).toBe('esquina');
    companies.flush(pageOf([{ id: 3, name: 'La Esquina', type: 'RETAILER', delivers: false }]));
    await vi.waitFor(() => expect(screen.has('Elegir La Esquina')).toBe(true));
    screen.press('Elegir La Esquina');
  }

  it('dispatches what was written, once', async () => {
    const screen = await openNew();
    const { asked, press, write, text, dialog, router, server, stable } = screen;
    await choose(screen);
    write('Cantidad de Gaseosa cola', '12');
    write('Cantidad de Agua mineral', '6');
    expect(text()).toContain('2 productos, 18 unidades. Total: $ 22.200');
    press('Despachar');
    expect(dialog()?.textContent).toContain('¿Despachar 18 unidades a La Esquina?');

    const keys = [];
    for (let i = 0; i < 2; i++) {
      press('Despachar');
      const request = await asked('/api/v1/shipments', 'POST');
      expect(request.request.body).toEqual({
        destinationId: 3,
        lines: [
          { productId: 7, quantity: 12 },
          { productId: 8, quantity: 6 },
        ],
      });
      keys.push(request.request.headers.get('Idempotency-Key'));
      if (i === 0) {
        request.flush({ code: 'UNEXPECTED_ERROR' }, { status: 500, statusText: 'Error' });
        await vi.waitFor(() => expect(dialog()?.querySelector('[role=alert]')).toBeTruthy());
        await stable();
      } else {
        request.flush({ ...SENT, id: 60 }, CREATED);
      }
    }
    expect(keys[0]).toMatch(/^[0-9a-f-]{36}$/);
    expect(keys[1]).toBe(keys[0]);
    await vi.waitFor(() => expect(router.url).toBe('/shipments/60'));
    server.expectNone({ method: 'POST', url: '/api/v1/shipments' });
  });

  it('keeps the quantities while searching other products', async () => {
    const { asked, write, text, router, box } = await openNew();
    write('Cantidad de Gaseosa cola', '12');
    router.navigateByUrl('/shipments/new?q=agua');
    (await asked('/api/v1/products')).flush(pageOf([PRODUCTS[1]]));
    await vi.waitFor(() => expect(text()).not.toContain('C-7'));
    write('Cantidad de Agua mineral', '1');

    expect(text()).toContain('2 productos, 13 unidades');
    router.navigateByUrl('/shipments/new');
    (await asked('/api/v1/products')).flush(pageOf(PRODUCTS));
    await vi.waitFor(() => expect(box('Cantidad de Gaseosa cola')?.value).toBe('12'));
  });

  it.each(['291', '1,5', '-1', 'x'])('does not send %s units of 290', async (quantity) => {
    const screen = await openNew();
    await choose(screen);
    screen.write('Cantidad de Gaseosa cola', quantity);
    screen.press('Despachar');

    expect(screen.dialog()).toBeNull();
    expect(screen.box('Cantidad de Gaseosa cola').getAttribute('aria-invalid')).toBe('true');
    expect(screen.element().querySelector('[role=alert]')?.textContent).toContain('Gaseosa cola');
  });

  it('asks for the company and for some product', async () => {
    const screen = await openNew();
    screen.press('Despachar');
    expect(screen.element().querySelector('[role=alert]')?.textContent).toContain('a quién');

    await choose(screen);
    screen.press('Despachar');
    expect(screen.element().querySelector('[role=alert]')?.textContent).toContain('cantidad');
    expect(screen.dialog()).toBeNull();
  });

  it('warns that it may have left when the answer is lost', async () => {
    const screen = await openNew();
    const { asked, press, write, element, dialog, stable } = screen;
    await choose(screen);
    write('Cantidad de Gaseosa cola', '12');
    press('Despachar');
    press('Despachar');
    (await asked('/api/v1/shipments', 'POST')).error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(element().querySelector('[role=alert]')).toBeTruthy());
    await stable();
    press('Volver');
    (await asked('/api/v1/products')).flush(pageOf(PRODUCTS));
    await stable();
    expect(dialog()).toBeNull();

    const alert = element().querySelector('[role=alert]');
    expect(alert?.textContent).toContain('No sabemos si el envío salió');
    expect(document.activeElement).toBe(alert);
  });

  const shortOf = (...products: object[]) => ({ code: 'NOT_ENOUGH_STOCK', data: { products } });

  it('marks what the server says is short, asking only for the list again', async () => {
    const screen = await openNew();
    const { asked, press, write, element, text, dialog, box, router, server, stable } = screen;
    await choose(screen);
    write('Cantidad de Gaseosa cola', '12');
    write('Cantidad de Agua mineral', '6');
    router.navigateByUrl('/shipments/new?q=fiambre');
    (await asked('/api/v1/products')).flush(pageOf([product(9, 'Fiambre', 5, null)]));
    await vi.waitFor(() => expect(box('Cantidad de Fiambre')).toBeTruthy());
    write('Cantidad de Fiambre', '2');
    press('Despachar');
    press('Despachar');
    const sent = await asked('/api/v1/shipments', 'POST');
    write('Cantidad de Fiambre', '3');
    sent.flush(
      shortOf(
        { productId: 7, requested: 12, available: 4 },
        { productId: 8, requested: 6, available: 0 },
      ),
      CONFLICT,
    );
    const list = await asked('/api/v1/products');
    server.expectNone(() => true);
    list.flush(pageOf([product(9, 'Fiambre', 5, null)]));
    await stable();
    const alert = () => element().querySelector('[role=alert]')?.textContent;
    expect(alert()).toContain('«Gaseosa cola»: solo hay 4 unidades.');
    expect(box('Cantidad de Fiambre').value).toBe('3');
    expect(dialog()).toBeNull();

    press('Quitar del envío');
    expect(document.activeElement).toBe(box('Buscar en tu stock'));
    press('Despachar');
    expect(alert()).toContain('«Agua mineral»: no queda ninguna.');

    press('Quitar del envío');
    expect(text()).toContain('1 producto, 3 unidades');
    press('Despachar');
    expect(dialog()?.textContent).toContain('¿Despachar 3 unidades a La Esquina?');
  });

  it('does not take out a quantity written while the list arrives', async () => {
    const screen = await openNew();
    const { asked, press, write, text, dialog, box, stable } = screen;
    await choose(screen);
    write('Cantidad de Gaseosa cola', '12');
    press('Despachar');
    press('Despachar');
    (await asked('/api/v1/shipments', 'POST')).flush(
      shortOf({ productId: 7, requested: 12, available: 4 }),
      CONFLICT,
    );
    const list = await asked('/api/v1/products');
    write('Cantidad de Gaseosa cola', '3');
    list.flush(pageOf([product(7, 'Gaseosa cola', 4, 1500)]));
    await stable();

    expect(box('Cantidad de Gaseosa cola').value).toBe('3');
    expect(text()).toContain('1 producto, 3 unidades');
    press('Despachar');
    expect(dialog()?.textContent).toContain('¿Despachar 3 unidades a La Esquina?');
  });

  it.each([
    ['nothing', undefined],
    ['null', null],
    ['another shape', { products: 'none' }],
    ['rows without numbers', { products: [null, { productId: '7' }] }],
  ])('says it in general when the answer brings %s', async (_name, data) => {
    const screen = await openNew();
    const { asked, press, write, element, server, stable } = screen;
    await choose(screen);
    write('Cantidad de Gaseosa cola', '12');
    press('Despachar');
    press('Despachar');
    (await asked('/api/v1/shipments', 'POST')).flush({ code: 'NOT_ENOUGH_STOCK', data }, CONFLICT);
    const list = await asked('/api/v1/products');
    server.expectNone(() => true);
    list.flush(pageOf(PRODUCTS));
    await stable();

    expect(element().querySelector('[role=alert]')?.textContent).toContain('No alcanza el stock.');
  });

  it('does not say a total when nothing has a price', async () => {
    const { asked, write, text, stable } = await openScreen(ROUTES, '/shipments/new');
    (await asked('/api/v1/products')).flush(pageOf([product(9, 'Fiambre', 5, null)]));
    await stable();
    write('Cantidad de Fiambre', '2');

    expect(text()).toContain('1 producto, 2 unidades');
    expect(text()).not.toContain('Total');
  });

  it('is not for a company that does not sell', async () => {
    const { text, has, server } = await openScreen(ROUTES, '/shipments/new', { sells: false });

    expect(text()).toContain('no tiene activada la venta');
    expect(has('Despachar')).toBe(false);
    server.expectNone(() => true);
  });

  it('starts the search again when the company is changed', async () => {
    const screen = await openNew();
    await choose(screen);
    screen.press('Cambiar empresa');
    await screen.stable();

    expect(screen.has('Elegir La Esquina')).toBe(false);
    expect(document.activeElement).toBe(screen.box('¿A quién le mandás?'));
  });
});

describe('A list of shipments with nothing', () => {
  const NONE = 'Todavía no hay envíos';
  const INCOMING = 'Acá vas a ver los que recibas.';

  it.each([
    ['/shipments', true, NONE, 'Acá vas a ver los que mandes.', ''],
    ['/shipments?side=received', true, NONE, INCOMING, ''],
    ['/shipments', false, NONE, INCOMING, ''],
    ['/shipments?q=x', true, 'No encontramos nada con esos filtros', '', 'Limpiar filtros'],
  ])(
    'shows the empty state in %s, selling: %s',
    async (address, sells, heading, explanation, action) => {
      const { asked, element, stable } = await openScreen(ROUTES, address, { sells });
      (await asked('/api/v1/shipments')).flush(pageOf([]));
      await stable();

      expect(emptyStates(element())).toEqual([[heading, explanation, action]]);
    },
  );
});
