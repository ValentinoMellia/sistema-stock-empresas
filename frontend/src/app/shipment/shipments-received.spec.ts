import { CONFLICT, openScreen, pageOf } from '../../testing/screen';
import { Home } from '../home/home';
import { DELIVERY_NOTE_ROUTES, SHIPMENT_ROUTES } from './shipment.routes';

const ROUTES = [
  { path: 'shipments/:id/note', children: DELIVERY_NOTE_ROUTES },
  { path: 'shipments', children: SHIPMENT_ROUTES },
];
const KIOSK = { role: 'OPERATOR' as const, company: 'Kiosco Don Pepe', sells: false };
const COUNT = '/api/v1/shipments/57/count';
const line = (id: number, name: string, ownName: string | null, sentQuantity: number) => ({
  ...{ id, name, ownName, sentQuantity, barcode: null, unitPrice: 800 },
  ...{ receivedQuantity: null, differenceReason: null },
});
const LEFT = {
  ...{ id: 1, type: 'DISPATCHED', user: 'Diego Paz', reason: null },
  createdAt: '2026-01-10T12:00:00Z',
};
const ON_ITS_WAY = {
  id: 57,
  side: 'RECEIVED',
  origin: 'Distribuidora Norte',
  destination: 'Kiosco Don Pepe',
  status: 'IN_TRANSIT',
  purchaseId: 128,
  total: 27200,
  createdAt: '2026-01-10T12:00:00Z',
  version: 3,
  actions: ['count', 'reject'],
  lines: [line(1, 'Alfajor triple', null, 24), line(2, 'Gaseosa cola', 'Coca grande', 10)],
  events: [LEFT],
};
const CLOSED = { ...ON_ITS_WAY, status: 'RECEIVED', actions: [], version: 4 };
const SUSPENDED = 'La otra empresa está suspendida. Vas a poder seguir cuando la reactiven.';

/** Lets the screen ask for what it is going to ask. Waiting to be stable would wait for the answer. */
const askedByNow = () => new Promise((resolve) => setTimeout(resolve, 20));

/** jsdom does not animate: the dialog takes to leave what the test decides, as in a browser. */
function slowExit(dialog: HTMLDialogElement): () => Promise<void> {
  let finish!: () => void;
  const finished = new Promise<void>((resolve) => (finish = resolve));
  dialog.getAnimations = () => [{ finished } as unknown as Animation];
  return async () => {
    finish();
    await new Promise((resolve) => setTimeout(resolve));
  };
}

/** The answer to reading again is lost, if something was asked. */
async function failReading(screen: Awaited<ReturnType<typeof open>>) {
  await askedByNow();
  screen.server
    .match('/api/v1/shipments/57')
    .forEach((request) => request.error(new ProgressEvent('error')));
  await screen.stable();
}

async function open(address: string, shipment: object = ON_ITS_WAY) {
  const screen = await openScreen(ROUTES, address, KIOSK);
  (await screen.asked('/api/v1/shipments/57')).flush(shipment);
  await screen.stable();
  return screen;
}

describe('A shipment, for who receives it', () => {
  it('can be counted or rejected, without saying how much was sent', async () => {
    const { text, has } = await open('/shipments/57');

    expect(text()).toContain('Envío 57 de Distribuidora Norte');
    expect(text()).toContain('Coca grande');
    ['24', '27.200'].forEach((secret) => expect(text()).not.toContain(secret));
    expect(has('Contar lo que llegó')).toBe(true);
    expect(has('Rechazar todo')).toBe(true);
  });

  it('says how much was sent once it is rejected: there is nothing left to count', async () => {
    const { text } = await open('/shipments/57', {
      ...{ ...ON_ITS_WAY, status: 'REJECTED', actions: [] },
    });

    ['Cantidad', '24', 'Total: $ 27.200'].forEach((part) => expect(text()).toContain(part));
  });

  it('is not changed by buttons that the server does not offer', async () => {
    const { has } = await open('/shipments/57', CLOSED);

    expect(has('Contar lo que llegó')).toBe(false);
    expect(has('Rechazar todo')).toBe(false);
  });

  it.each([
    ['count', 'Contar lo que llegó', 'Rechazar todo'],
    ['reject', 'Rechazar todo', 'Contar lo que llegó'],
  ])('offers only what the server offers: %s', async (action, offered, missing) => {
    const { has } = await open('/shipments/57', { ...ON_ITS_WAY, actions: [action] });

    expect(has(offered)).toBe(true);
    expect(has(missing)).toBe(false);
  });

  it('says why nothing can be done while the other company is suspended', async () => {
    const { text, has } = await open('/shipments/57', { ...ON_ITS_WAY, actions: [] });

    expect(text()).toContain(SUSPENDED);
    expect(has('Contar lo que llegó')).toBe(false);
  });

  it('has no bar, nor its note, once it is closed', async () => {
    const { text, element } = await open('/shipments/57', CLOSED);

    expect(element().querySelector('app-action-bar')).toBeNull();
    expect(text()).not.toContain('Tu stock cambia recién');
    expect(text()).not.toContain(SUSPENDED);
  });

  it('is rejected with a reason', async () => {
    const { press, write, box, server, asked, text, stable } = await open('/shipments/57');
    press('Rechazar todo');
    press('Rechazar el envío');
    await stable();
    expect(box('Motivo').getAttribute('aria-invalid')).toBe('true');
    server.expectNone('/api/v1/shipments/57/reject');

    write('Motivo', 'Llegó en mal estado');
    press('Rechazar el envío');
    const request = await asked('/api/v1/shipments/57/reject', 'POST');
    expect(request.request.body).toEqual({ reason: 'Llegó en mal estado', version: 3 });
    // Only the version protects it from being done twice: the server asks for no key.
    expect(request.request.headers.has('Idempotency-Key')).toBe(false);
    request.flush({});
    const rejected = { ...ON_ITS_WAY, status: 'REJECTED', actions: [] };
    (await asked('/api/v1/shipments/57')).flush(rejected);
    await stable();
    expect(text()).toContain('Rechazaste el envío');
  });

  it('shows how it is now when it could not be rejected', async () => {
    const { press, write, asked, element, has, stable } = await open('/shipments/57');
    press('Rechazar todo');
    write('Motivo', 'Llegó en mal estado');
    press('Rechazar el envío');
    const request = await asked('/api/v1/shipments/57/reject', 'POST');
    request.flush({ code: 'INVALID_STATUS' }, CONFLICT);
    (await asked('/api/v1/shipments/57')).flush(CLOSED);
    await stable();

    expect(element().querySelector('[role=alert]')?.textContent).toContain('Mirá cómo quedó');
    expect(has('Rechazar todo')).toBe(false);
  });

  it('reads again after rejecting only when the dialog is out of sight, and once', async () => {
    const { press, write, asked, server, dialog, stable } = await open('/shipments/57');
    press('Rechazar todo');
    write('Motivo', 'Llegó en mal estado');
    press('Rechazar el envío');
    const request = await asked('/api/v1/shipments/57/reject', 'POST');
    const leave = slowExit(dialog()!);
    request.flush({});
    await askedByNow();
    server.expectNone('/api/v1/shipments/57');

    await leave();
    (await asked('/api/v1/shipments/57')).flush({ ...ON_ITS_WAY, status: 'REJECTED', actions: [] });
    await stable();
    server.expectNone('/api/v1/shipments/57');
    expect(dialog()).toBeNull();
  });

  it.each([
    ['rejected', 200],
    ['changed by another person', 409],
  ])('does not bring back the dialog when %s and reading again fails', async (_, status) => {
    const screen = await open('/shipments/57');
    const { press, write, asked, dialog, stable } = screen;
    press('Rechazar todo');
    write('Motivo', 'Llegó en mal estado');
    press('Rechazar el envío');
    const request = await asked('/api/v1/shipments/57/reject', 'POST');
    const leave = slowExit(dialog()!);
    request.flush(status === 200 ? {} : { code: 'INVALID_STATUS' }, { status, statusText: 'x' });
    await failReading(screen);
    await leave();
    await failReading(screen);

    press('Probar de nuevo');
    (await asked('/api/v1/shipments/57')).flush(ON_ITS_WAY);
    await stable();

    expect(dialog()).toBeNull();
  });

  it('says why they are asked to count again', async () => {
    const again = {
      ...{ ...LEFT, id: 3, type: 'DIFFERENCE_REJECTED', reason: 'Salieron 24 cajas' },
    };
    const { element } = await open('/shipments/57', { ...ON_ITS_WAY, events: [LEFT, again] });

    const banner = element().querySelector('app-banner');
    expect(banner?.textContent).toContain('pide que cuentes de nuevo');
    expect(banner?.textContent).toContain('Salieron 24 cajas');
  });

  it('waits for the other company when there is a difference', async () => {
    const { text } = await open('/shipments/57', {
      ...{ ...ON_ITS_WAY, status: 'WITH_DIFFERENCES', actions: [] },
      lines: [{ ...ON_ITS_WAY.lines[0], receivedQuantity: 20, differenceReason: 'MISSING' }],
    });

    expect(text()).toContain('Falta que Distribuidora Norte acepte la diferencia');
  });
});

describe('The delivery note, for who receives it', () => {
  const NOTE = '/shipments/57/note';
  const LATER = 'Las cantidades aparecen después de contar lo que llegó.';
  const lines = [{ ...line(1, 'Alfajor triple', null, 24), barcode: '7791234567898' }];

  it('says what comes, and not how much, until it is counted', async () => {
    const { text, element, has } = await open(NOTE, { ...ON_ITS_WAY, lines });

    ['Remito del envío 57', 'Alfajor triple', '7791234567898', LATER].forEach((part) =>
      expect(text()).toContain(part),
    );
    expect([...element().querySelectorAll('th')].map((th) => th.textContent)).toEqual([
      ...['Producto', 'Código de barras'],
    ]);
    // Neither the units, nor 800 x 24, nor the total of the shipment.
    ['24', '19.200', '27.200', 'Total', '$'].forEach((secret) =>
      expect(text()).not.toContain(secret),
    );
    expect(has('Imprimir o guardar PDF')).toBe(true);
  });

  it.each(['WITH_DIFFERENCES', 'RECEIVED', 'REJECTED'])(
    'is whole when it is %s',
    async (status) => {
      const { text } = await open(NOTE, { ...ON_ITS_WAY, status, actions: [], lines });

      ['Cantidad', '24', 'Total: $ 19.200'].forEach((part) => expect(text()).toContain(part));
      expect(text()).not.toContain(LATER);
    },
  );
});

describe('Counting from the home', () => {
  it('takes to the screen that counts that shipment', async () => {
    const routes = [{ path: 'home', component: Home }, ...ROUTES];
    const screen = await openScreen(routes, '/home', KIOSK);
    const waiting = { id: 57, otherCompany: 'Distribuidora Norte', total: 27200 };
    screen.server
      .match(() => true)
      .forEach((request) => {
        const { url, params } = request.request;
        const mine = url === '/api/v1/shipments' && params.get('status') === 'IN_TRANSIT';
        request.flush(pageOf(mine ? [{ ...waiting, createdAt: ON_ITS_WAY.createdAt }] : []));
      });
    await screen.stable();

    screen.press('Contar, Envío 57 de Distribuidora Norte');
    (await screen.asked('/api/v1/shipments/57')).flush(ON_ITS_WAY);
    await screen.stable();

    expect(screen.router.url).toBe('/shipments/57/count');
    expect(screen.text()).toContain('Contá lo que llegó');
  });
});

describe('Counting what arrived', () => {
  it('starts empty and does not say how much was sent', async () => {
    const { text, box } = await open('/shipments/57/count');

    expect(box('Cuántas llegaron de Alfajor').value).toBe('');
    expect(text()).toContain('Coca grande');
    expect(text()).toContain('Nuevo: se agrega a tu stock');
    expect(text()).not.toContain('24');
  });

  it('says that the other company is suspended, not that somebody else did it', async () => {
    const { text, has } = await open('/shipments/57/count', { ...ON_ITS_WAY, actions: [] });

    expect(text()).toContain(SUSPENDED);
    expect(text()).not.toContain('otra persona');
    expect(has('Revisar lo contado')).toBe(false);
  });

  it('asks for all the products, where a zero is not the same as nothing', async () => {
    const { press, write, box, text, stable } = await open('/shipments/57/count');
    write('Cuántas llegaron de Alfajor', '0');
    press('Revisar lo contado');
    await stable();

    expect(box('Cuántas llegaron de Alfajor').getAttribute('aria-invalid')).toBeNull();
    expect(box('Cuántas llegaron de Gaseosa').getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(box('Cuántas llegaron de Gaseosa'));
    expect(text()).toContain('Si no llegó ninguna, poné 0');
  });

  it.each(['25', '1,5', '-1'])('does not accept %s, and keeps what was sent secret', async (q) => {
    const { press, write, box, text, stable } = await open('/shipments/57/count');
    write('Cuántas llegaron de Alfajor', q);
    write('Cuántas llegaron de Gaseosa', '10');
    press('Revisar lo contado');
    await stable();

    expect(box('Cuántas llegaron de Alfajor').getAttribute('aria-invalid')).toBe('true');
    expect(text()).not.toContain('24');
  });

  it('adds it to the stock when everything matches', async () => {
    const { press, write, asked, dialog, text, router, stable } = await open('/shipments/57/count');
    write('Cuántas llegaron de Alfajor', '24');
    write('Cuántas llegaron de Gaseosa', '10');
    press('Revisar lo contado');
    expect(dialog()?.textContent).toContain('¿Sumar 34 unidades a tu stock?');
    press('Recibir y sumar');

    const request = await asked(COUNT, 'POST');
    expect(request.request.body).toEqual({
      lines: [
        { lineId: 1, quantity: 24 },
        { lineId: 2, quantity: 10 },
      ],
      version: 3,
    });
    expect(request.request.headers.has('Idempotency-Key')).toBe(false);
    request.flush({ ...CLOSED });
    (await asked('/api/v1/shipments/57')).flush(CLOSED);
    await stable();
    expect(router.url).toBe('/shipments/57');
    expect(text()).toContain('Se sumaron 34 unidades a tu stock');
    expect(text()).toContain('Agregamos a tu lista: Alfajor triple');
  });

  it('asks what happened with each difference before telling the other company', async () => {
    const { press, write, asked, box, text, server, element, stable } =
      await open('/shipments/57/count');
    write('Cuántas llegaron de Alfajor', '20');
    write('Cuántas llegaron de Gaseosa', '10');
    press('Revisar lo contado');
    await stable();
    ['Hay una diferencia', 'Faltan 4', 'Coincide'].forEach((t) => expect(text()).toContain(t));

    press('Avisar la diferencia');
    await stable();
    server.expectNone(COUNT);
    const reason = element().querySelector('select')!;
    expect(reason.getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(reason);
    reason.value = 'DAMAGED';
    reason.dispatchEvent(new Event('change'));

    press('Avisar la diferencia');
    press('Avisar la diferencia');
    const request = await asked(COUNT, 'POST');
    expect(request.request.body.lines).toEqual([
      { lineId: 1, quantity: 20, reason: 'DAMAGED' },
      { lineId: 2, quantity: 10 },
    ]);
    request.flush({});
    (await asked('/api/v1/shipments/57')).flush({ ...ON_ITS_WAY, status: 'WITH_DIFFERENCES' });
    await stable();
    expect(text()).toContain('Tu stock no cambia hasta que');
    expect(box('Cuántas')).toBeNull();
  });

  it('does not bring back the dialog when another person counted and reading fails', async () => {
    const screen = await open('/shipments/57/count');
    const { press, write, asked, dialog, server, stable } = screen;
    write('Cuántas llegaron de Alfajor', '24');
    write('Cuántas llegaron de Gaseosa', '10');
    press('Revisar lo contado');
    press('Recibir y sumar');
    const request = await asked(COUNT, 'POST');
    const leave = slowExit(dialog()!);
    request.flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    await askedByNow();
    server.expectNone('/api/v1/shipments/57');
    await leave();
    await failReading(screen);

    press('Probar de nuevo');
    (await asked('/api/v1/shipments/57')).flush(ON_ITS_WAY);
    await stable();

    expect(dialog()).toBeNull();
  });

  it('keeps what was counted when going back to count', async () => {
    const { press, write, box, stable } = await open('/shipments/57/count');
    write('Cuántas llegaron de Alfajor', '20');
    write('Cuántas llegaron de Gaseosa', '10');
    press('Revisar lo contado');
    press('Volver a contar');
    await stable();

    expect(box('Cuántas llegaron de Alfajor').value).toBe('20');
  });

  it('stops when another person already counted it', async () => {
    const { press, write, asked, has, text, stable } = await open('/shipments/57/count');
    write('Cuántas llegaron de Alfajor', '24');
    write('Cuántas llegaron de Gaseosa', '10');
    press('Revisar lo contado');
    press('Recibir y sumar');
    (await asked(COUNT, 'POST')).flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    (await asked('/api/v1/shipments/57')).flush(CLOSED);
    await stable();

    expect(text()).toContain('Este envío ya no se puede contar');
    expect(text()).toContain('otra persona lo haya contado o rechazado');
    expect(text()).not.toContain(SUSPENDED);
    expect(has('Revisar lo contado')).toBe(false);
    expect(has('Ver cómo quedó')).toBe(true);
  });

  it('does not help to guess how much was sent', async () => {
    const { press, write, box, text, stable } = await open('/shipments/57/count');
    write('Cuántas llegaron de Alfajor', '25');
    press('Revisar lo contado');
    await stable();
    expect(text()).not.toContain('Es más de lo que mandaron');

    write('Cuántas llegaron de Gaseosa', '10');
    press('Revisar lo contado');
    await stable();
    expect(text()).toContain('Es más de lo que mandaron');
    write('Cuántas llegaron de Alfajor', '26');
    await stable();
    expect(box('Cuántas llegaron de Alfajor').getAttribute('aria-invalid')).toBeNull();
  });

  it('forgets why some were missing when they are counted again', async () => {
    const { press, write, box, element, stable } = await open('/shipments/57/count');
    write('Cuántas llegaron de Alfajor', '20');
    write('Cuántas llegaron de Gaseosa', '10');
    press('Revisar lo contado');
    await stable();
    element().querySelector('select')!.value = 'DAMAGED';
    element().querySelector('select')!.dispatchEvent(new Event('change'));
    press('Volver a contar');
    await stable();
    expect(document.activeElement).toBe(box('Cuántas llegaron de Alfajor'));

    write('Cuántas llegaron de Alfajor', '23');
    press('Revisar lo contado');
    await stable();
    expect(element().querySelector('select')!.value).toBe('');
  });

  it('does not bring the missing reason to the quantities', async () => {
    const { press, write, box, stable } = await open('/shipments/57/count');
    write('Cuántas llegaron de Alfajor', '20');
    write('Cuántas llegaron de Gaseosa', '10');
    press('Revisar lo contado');
    await stable();
    press('Avisar la diferencia');
    await stable();
    press('Volver a contar');
    await stable();

    expect(box('Cuántas llegaron de Alfajor').getAttribute('aria-invalid')).toBeNull();
  });

  async function countEverything() {
    const screen = await open('/shipments/57/count');
    screen.write('Cuántas llegaron de Alfajor', '24');
    screen.write('Cuántas llegaron de Gaseosa', '10');
    screen.press('Revisar lo contado');
    screen.press('Recibir y sumar');
    return { ...screen, request: await screen.asked(COUNT, 'POST') };
  }

  it('keeps what was counted when it changed but can still be counted', async () => {
    const { request, asked, press, box, text, stable } = await countEverything();
    request.flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    (await asked('/api/v1/shipments/57')).flush({ ...ON_ITS_WAY, version: 5 });
    await stable();
    expect(text()).toContain('Mirá cómo quedó');
    expect(box('Cuántas llegaron de Alfajor').value).toBe('24');

    press('Revisar lo contado');
    press('Recibir y sumar');
    expect((await asked(COUNT, 'POST')).request.body.version).toBe(5);
    expect(text()).not.toContain('Mirá cómo quedó');
  });

  it('looks how it is now when the answer is lost', async () => {
    const { request, asked, press, element, text, stable } = await countEverything();
    request.error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(element().querySelector('[role=alert]')).toBeTruthy());
    await stable();
    press('Volver');
    (await asked('/api/v1/shipments/57')).flush(CLOSED);
    await stable();

    expect(text()).toContain('Puede que tu conteo se haya guardado');
  });
});
