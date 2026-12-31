import { Location } from '@angular/common';
import { TestBed } from '@angular/core/testing';
import { OTHER_SUSPENDED_MESSAGE } from '../core/error-messages';
import { emptyStates } from '../../testing/screen';
import { CONFLICT, CREATED, openScreen, pageOf, paramsOf } from '../../testing/screen';
import { COMPANY_ROUTES, PURCHASE_ROUTES } from './purchase.routes';

const ROUTES = [
  { path: 'companies', children: COMPANY_ROUTES },
  { path: 'purchases', children: PURCHASE_ROUTES },
];
const KIOSK = { company: 'Kiosco Don Pepe', sells: false };
const NORTH = { id: 1, name: 'Distribuidora Norte', type: 'DISTRIBUTOR', delivers: true };
const SODA: { id: number; name: string; barcode: string | null; price: number } = {
  id: 7,
  name: 'Gaseosa cola',
  barcode: '7791234500062',
  price: 1500,
};
const SWEET = { id: 8, name: 'Alfajor triple', barcode: null, price: 800 };
const line = (id: number, { id: productId, name, barcode, price }: typeof SODA, asked: number) => ({
  ...{ id, productId, name, barcode, unitPrice: price },
  ...{ requestedQuantity: asked, acceptedQuantity: null as number | null },
});
const SENT = {
  id: 128,
  side: 'BOUGHT',
  buyer: KIOSK.company,
  supplier: NORTH.name,
  supplierId: 1,
  status: 'SENT',
  shipment: null as object | null,
  total: 34200,
  createdAt: '2026-01-10T12:00:00Z',
  version: 2,
  actions: ['lines', 'cancel'],
  lines: [line(1, SWEET, 24), line(2, SODA, 10)],
  events: [
    {
      ...{ id: 1, type: 'SENT', user: 'Pepe García', reason: null as string | null },
      createdAt: '2026-01-10T12:00:00Z',
    },
  ],
};
const PURCHASE = '/api/v1/purchases/128';

const NOT_FOUND = { status: 404, statusText: 'Not Found' };
const pastTheEnd = {
  content: [],
  page: { number: 98, size: 20, totalElements: 3, totalPages: 1 },
};

describe('Choosing who to buy from', () => {
  it('only lists the companies that sell', async () => {
    const { asked, text, press, router, stable } = await openScreen(ROUTES, '/companies', KIOSK);
    const companies = await asked('/api/v1/companies');
    expect(paramsOf(companies)).toEqual({ sells: 'true', page: '0' });
    companies.flush(pageOf([NORTH]));
    await stable();
    expect(text()).toContain('Distribuidor');
    expect(text()).toContain('Lleva la mercadería');

    press('Distribuidora Norte');
    await vi.waitFor(() => expect(router.url).toBe('/companies/1'));
  });

  it.each([
    ['30-71234567-1', '30712345671'],
    ['30 71234567 1', '30712345671'],
    ['Norte - Sur 2', 'Norte - Sur 2'],
    ['1234-5678', '1234-5678'],
  ])('searches "%s" as "%s"', async (written, sent) => {
    const address = `/companies?q=${encodeURIComponent(written)}`;
    const { asked, box } = await openScreen(ROUTES, address, KIOSK);
    const companies = await asked('/api/v1/companies');

    expect(paramsOf(companies)).toEqual({ q: sent, sells: 'true', page: '0' });
    expect(box('Buscar por nombre o CUIT').value).toBe(written);
  });

  it('offers the first page, and not a search, after the last one', async () => {
    const { asked, text, has, press, router } = await openScreen(
      ROUTES,
      '/companies?page=99',
      KIOSK,
    );
    (await asked('/api/v1/companies')).flush(pastTheEnd);
    await vi.waitFor(() => expect(text()).toContain('No queda nada en esta página.'));
    expect(text()).not.toContain('No encontramos');
    expect(has('Limpiar búsqueda')).toBe(false);

    press('Ver la primera página');
    await vi.waitFor(() => expect(router.url).toBe('/companies'));
    (await asked('/api/v1/companies')).flush(pageOf([NORTH]));
    await vi.waitFor(() => expect(text()).toContain(NORTH.name));
    expect(document.activeElement?.textContent?.trim()).toBe('1 a 1 de 1');
  });

  it.each([
    ['/companies', '/companies'],
    ['/companies?q=norte&page=2', '/companies?q=norte&page=2'],
  ])('goes back from the catalog to %s as it was', async (address, back) => {
    const { asked, press, write, router, stable } = await openScreen(ROUTES, address, KIOSK);
    (await asked('/api/v1/companies')).flush(pageOf([NORTH]));
    await stable();
    press('Distribuidora Norte');
    (await asked('/api/v1/companies/1')).flush(NORTH);
    const catalog = await asked('/api/v1/companies/1/catalog');
    expect(paramsOf(catalog)).toEqual({ sort: 'name,asc', page: '0' });
    catalog.flush(pageOf([SODA]));
    await stable();
    write('Buscar por nombre o código de barras', 'cola');
    await vi.waitFor(() => expect(router.url).toContain('q=cola'));

    press('Empresas');
    await vi.waitFor(() => expect(router.url).toBe(back));
  });
});

describe('Making a purchase', () => {
  async function openCatalog(address = '/companies/1') {
    const screen = await openScreen(ROUTES, address, KIOSK);
    if (address.startsWith('/purchases')) {
      (await screen.asked(PURCHASE)).flush(SENT);
    }
    (await screen.asked('/api/v1/companies/1')).flush(NORTH);
    (await screen.asked('/api/v1/companies/1/catalog')).flush(pageOf([SWEET, SODA]));
    await screen.stable();
    return screen;
  }

  async function openReview() {
    const screen = await openCatalog();
    screen.write('Cantidad de Alfajor triple', '24');
    screen.write('Cantidad de Gaseosa cola', '10');
    screen.press('Revisar pedido');
    await screen.stable();
    return screen;
  }

  const LIMITED = [
    { code: 'TOO_MANY_REQUESTS' },
    { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '200' } },
  ] as const;

  it('reads again with one touch everything that failed', async () => {
    const { asked, press, text, stable } = await openScreen(ROUTES, '/companies/1', KIOSK);
    (await asked('/api/v1/companies/1')).flush(...LIMITED);
    (await asked('/api/v1/companies/1/catalog')).flush(...LIMITED);
    await stable();
    expect(text()).toContain('Probá de nuevo en 4 minutos.');

    press('Probar de nuevo');
    (await asked('/api/v1/companies/1')).flush(NORTH);
    (await asked('/api/v1/companies/1/catalog')).flush(pageOf([SODA]));
    await stable();

    expect(text()).toContain('Gaseosa cola');
  });

  it('does not ask again for what did not fail', async () => {
    const { asked, press, server, stable } = await openScreen(ROUTES, '/companies/1', KIOSK);
    (await asked('/api/v1/companies/1/catalog')).flush(pageOf([SODA]));
    (await asked('/api/v1/companies/1')).flush(...LIMITED);
    await stable();

    press('Probar de nuevo');
    (await asked('/api/v1/companies/1')).flush(NORTH);
    await stable();

    server.expectNone((request) => request.url === '/api/v1/companies/1/catalog');
  });

  /** One of each of so many products. */
  async function reviewOneOfEach(count: number) {
    const screen = await openScreen(ROUTES, '/companies/1', KIOSK);
    (await screen.asked('/api/v1/companies/1')).flush(NORTH);
    const products = Array.from({ length: count }, (_, i) => ({ ...SODA, id: i + 1 }));
    (await screen.asked('/api/v1/companies/1/catalog')).flush(pageOf(products));
    await screen.stable();
    // At once: drawing the list after each one takes too long.
    screen
      .element()
      .querySelectorAll<HTMLInputElement>('td input')
      .forEach((input) => {
        input.value = '1';
        input.dispatchEvent(new Event('input'));
      });
    screen.press('Revisar pedido');
    await screen.stable();
    return screen;
  }

  it('does not go on to review more than 100 products', async () => {
    const { text, has } = await reviewOneOfEach(101);

    expect(text()).toContain('Un pedido puede tener hasta 100 productos. Sacá algunos.');
    expect(has('Mandar pedido')).toBe(false);
  });

  it('sends exactly 100 products', async () => {
    const { press, asked } = await reviewOneOfEach(100);
    press('Mandar pedido');

    expect((await asked('/api/v1/purchases', 'POST')).request.body.lines).toHaveLength(100);
  });

  it('shows the total before sending, and sends it once', async () => {
    const { text, press, asked, server, router } = await openReview();
    expect(text()).toContain('$ 19.200');
    expect(text()).toContain('Total: $ 34.200');

    press('Mandar pedido');
    press('Mandar pedido');
    const request = await asked('/api/v1/purchases', 'POST');
    expect(request.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
    expect(request.request.body).toEqual({
      supplierId: 1,
      lines: [
        { productId: 8, quantity: 24, seenPrice: 800 },
        { productId: 7, quantity: 10, seenPrice: 1500 },
      ],
    });
    request.flush(SENT, CREATED);
    await vi.waitFor(() => expect(router.url).toBe('/purchases/128'));
    server.expectNone({ method: 'POST', url: '/api/v1/purchases' });
    (await asked(PURCHASE)).flush(SENT);
    await vi.waitFor(() => expect(text()).toContain('Mandamos tu pedido'));
  });

  it('goes back to the catalog with the button of the browser', async () => {
    const { box, has } = await openReview();
    TestBed.inject(Location).back();

    await vi.waitFor(() => expect(has('Revisar pedido')).toBe(true));
    expect(box('Cantidad de Alfajor triple').value).toBe('24');
  });

  it('does not jump to the review while the quantity is being written', async () => {
    const { write, has, stable } = await openCatalog('/companies/1?reviewing=true');
    write('Cantidad de Alfajor triple', '2');
    await stable();

    expect(has('Mandar pedido')).toBe(false);
  });

  it('does not go forward to the review with something wrong', async () => {
    const { write, has, router, stable } = await openReview();
    TestBed.inject(Location).back();
    await vi.waitFor(() => expect(has('Revisar pedido')).toBe(true));
    write('Cantidad de Gaseosa cola', '1,5');
    TestBed.inject(Location).forward();
    await vi.waitFor(() => expect(router.url).toContain('reviewing'));
    await stable();

    expect(has('Mandar pedido')).toBe(false);
  });

  it('does not offer to send an empty purchase', async () => {
    const { write, press, asked, element, has, router, stable } = await openCatalog();
    write('Cantidad de Gaseosa cola', '10');
    press('Revisar pedido');
    await stable();
    press('Mandar pedido');
    const refused = { code: 'PRODUCT_UNAVAILABLE', data: { productIds: [7] } };
    (await asked('/api/v1/purchases', 'POST')).flush(refused, CONFLICT);
    (await asked('/api/v1/companies/1/catalog')).flush(pageOf([SWEET]));
    await vi.waitFor(() => expect(element().querySelector('[role=alert]')).toBeTruthy());
    press('Quitar del pedido');
    await vi.waitFor(() => expect(has('Revisar pedido')).toBe(true));
    TestBed.inject(Location).back();
    await vi.waitFor(() => expect(router.url).toContain('reviewing'));
    await stable();

    expect(has('Mandar pedido')).toBe(false);
  });

  it('says that nothing was found, and lets clean the search', async () => {
    const { asked, element, press, router } = await openScreen(ROUTES, '/companies/1?q=x', KIOSK);
    (await asked('/api/v1/companies/1')).flush(NORTH);
    (await asked('/api/v1/companies/1/catalog')).flush(pageOf([]));
    await vi.waitFor(() =>
      expect(element().querySelector('[role=status]')?.textContent).toContain('No encontramos'),
    );

    press('Limpiar búsqueda');
    await vi.waitFor(() => expect(router.url).toBe('/companies/1'));
  });

  it('offers the first page of the catalog, and not a search, after the last one', async () => {
    const { asked, text, press, router } = await openScreen(ROUTES, '/companies/1?page=99', KIOSK);
    (await asked('/api/v1/companies/1')).flush(NORTH);
    (await asked('/api/v1/companies/1/catalog')).flush(pastTheEnd);
    await vi.waitFor(() => expect(text()).toContain('No queda nada en esta página.'));
    expect(text()).not.toContain('No encontramos');
    expect(text()).not.toContain('todavía no publicó');

    press('Ver la primera página');
    await vi.waitFor(() => expect(router.url).toBe('/companies/1'));
    (await asked('/api/v1/companies/1/catalog')).flush(pageOf([SODA]));
    await vi.waitFor(() => expect(text()).toContain(SODA.name));
    expect(document.activeElement?.textContent?.trim()).toBe('1 a 1 de 1');
  });

  it('says that the supplier is not there when the search cannot find it', async () => {
    const { write, asked, text, has } = await openCatalog();
    write('Buscar por nombre', 'cola');
    (await asked('/api/v1/companies/1/catalog')).flush({ code: 'NOT_FOUND' }, NOT_FOUND);

    await vi.waitFor(() => expect(text()).toContain('No encontramos lo que buscás.'));
    expect(has('Probar de nuevo')).toBe(false);
    expect(has('Revisar pedido')).toBe(false);
  });

  it('still goes back to the list as it was after reviewing', async () => {
    const { write, press, element, router, stable } = await openCatalog(
      '/companies/1?listQ=norte&listPage=2',
    );
    write('Cantidad de Alfajor triple', '24');
    press('Revisar pedido');
    await vi.waitFor(() => expect(element().querySelector('app-priced-lines')).toBeTruthy());
    press('Seguir eligiendo');
    await stable();
    press('Empresas');
    await vi.waitFor(() => expect(router.url).toBe('/companies?q=norte&page=2'));
  });

  it('lets the keyboard reach the lines, which can scroll sideways', async () => {
    const { element } = await openReview();
    const lines = element().querySelector<HTMLElement>('app-priced-lines')!;
    lines.focus();
    expect(document.activeElement).toBe(lines);
    expect(lines.getAttribute('role')).toBe('region');
    expect(lines.getAttribute('aria-label')).toBe('Productos');
  });

  it('keeps what was chosen when going back to the catalog', async () => {
    const { press, box, stable } = await openReview();
    press('Seguir eligiendo');
    await stable();

    expect(box('Cantidad de Alfajor triple').value).toBe('24');
    expect(document.activeElement).toBe(box('Buscar por nombre'));
  });

  it.each([
    ['', 'al menos un producto'],
    ['1,5', '«Gaseosa cola»'],
    ['-1', '«Gaseosa cola»'],
    ['1000001', '«Gaseosa cola»'],
  ])('does not go on with "%s"', async (quantity, message) => {
    const { write, press, element, has, stable } = await openCatalog();
    write('Cantidad de Gaseosa cola', quantity);
    press('Revisar pedido');
    await stable();

    expect(element().querySelector('[role=alert]')?.textContent).toContain(message);
    expect(has('Mandar pedido')).toBe(false);
  });

  it('shows the new price before sending again', async () => {
    const { press, asked, text, element, stable } = await openReview();
    press('Mandar pedido');
    const data = { prices: [{ productId: 7, seenPrice: 1500, currentPrice: 1650 }] };
    (await asked('/api/v1/purchases', 'POST')).flush({ code: 'PRICE_CHANGED', data }, CONFLICT);
    const now = pageOf([SWEET, { ...SODA, price: 1650 }]);
    (await asked('/api/v1/companies/1/catalog')).flush(now);
    await vi.waitFor(() => expect(element().querySelector('[role=alert]')).toBeTruthy());
    await stable();
    const alert = element().querySelector('[role=alert]');
    expect(alert?.textContent).toContain('«Gaseosa cola» ahora sale $\u00a01.650');
    expect(document.activeElement).toBe(alert);
    expect(text()).toContain('Total: $ 35.700');

    press('Mandar pedido');
    const { request } = await asked('/api/v1/purchases', 'POST');
    expect(request.body.lines[1]).toEqual({ productId: 7, quantity: 10, seenPrice: 1650 });
  });

  it('does not bring the old price back when choosing again', async () => {
    const { press, asked, write, text, stable } = await openReview();
    press('Mandar pedido');
    const data = { prices: [{ productId: 7, seenPrice: 1500, currentPrice: 1650 }] };
    (await asked('/api/v1/purchases', 'POST')).flush({ code: 'PRICE_CHANGED', data }, CONFLICT);
    const news = pageOf([SWEET, { ...SODA, price: 1650 }]);
    (await asked('/api/v1/companies/1/catalog')).flush(news);
    await stable();
    press('Seguir eligiendo');
    await stable();
    write('Cantidad de Gaseosa cola', '20');

    expect(text()).toContain('Total: $ 52.200');
  });

  it('can go on without a product that is no longer offered', async () => {
    const { press, asked, text, element, stable } = await openReview();
    press('Mandar pedido');
    const refused = { code: 'PRODUCT_UNAVAILABLE', data: { productIds: [7] } };
    (await asked('/api/v1/purchases', 'POST')).flush(refused, CONFLICT);
    (await asked('/api/v1/companies/1/catalog')).flush(pageOf([SWEET]));
    await vi.waitFor(() => expect(element().querySelector('[role=alert]')).toBeTruthy());
    await stable();
    expect(element().querySelector('[role=alert]')?.textContent).toContain('«Gaseosa cola»');

    press('Quitar del pedido');
    await stable();
    expect(text()).toContain('Total: $ 19.200');
  });

  it('can be sent again without repeating it when the answer is lost', async () => {
    const { press, asked, element, stable } = await openReview();
    press('Mandar pedido');
    const first = await asked('/api/v1/purchases', 'POST');
    first.error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(element().querySelector('[role=alert]')).toBeTruthy());
    await stable();
    expect(element().querySelector('[role=alert]')?.textContent).toContain('No sabemos si');

    press('Mandar pedido');
    const second = await asked('/api/v1/purchases', 'POST');
    expect(second.request.headers.get('Idempotency-Key')).toBe(
      first.request.headers.get('Idempotency-Key'),
    );
  });

  const DOUBT = 'No sabemos si el pedido salió. Mandalo de nuevo sin cambiarlo: no se repite.';

  /** Sends, and the answer never arrives. */
  async function loseTheAnswer() {
    const screen = await openReview();
    screen.press('Mandar pedido');
    const first = await screen.asked('/api/v1/purchases', 'POST');
    first.error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(screen.text()).toContain(DOUBT));
    await screen.stable();
    return { ...screen, first };
  }

  it.each(['BUSY', 'SOMETHING_NEW'])(
    'keeps saying that it may have left when the retry gets %s',
    async (code) => {
      const { press, asked, element, stable, first } = await loseTheAnswer();
      press('Mandar pedido');
      (await asked('/api/v1/purchases', 'POST')).flush({ code }, CONFLICT);
      await stable();

      await vi.waitFor(() =>
        expect(element().querySelector('[role=alert]')?.textContent?.trim()).toBe(DOUBT),
      );
      press('Mandar pedido');
      const third = await asked('/api/v1/purchases', 'POST');
      expect(third.request.headers.get('Idempotency-Key')).toBe(
        first.request.headers.get('Idempotency-Key'),
      );
    },
  );

  it.each([['TOO_MANY_REQUESTS', 'Esperá un momento y probá de nuevo.']])(
    'says the doubt and then what to do about %s',
    async (code, what) => {
      const { press, asked, element } = await loseTheAnswer();
      press('Mandar pedido');
      (await asked('/api/v1/purchases', 'POST')).flush({ code }, CONFLICT);

      await vi.waitFor(() =>
        expect(element().querySelector('[role=alert]')?.textContent?.trim()).toBe(
          `${DOUBT} ${what}`,
        ),
      );
    },
  );

  it.each(['INVALID_CSRF', 'KEY_REUSED'])(
    'does not ask to reload and repeat it when in doubt the retry gets %s',
    async (code) => {
      const { press, asked, element } = await loseTheAnswer();
      press('Mandar pedido');
      (await asked('/api/v1/purchases', 'POST')).flush({ code }, CONFLICT);

      await vi.waitFor(() =>
        expect(element().querySelector('[role=alert]')?.textContent?.trim()).toBe(
          'Puede que el pedido haya salido. ' +
            'Actualizá la página y fijate en Pedidos antes de mandarlo de nuevo.',
        ),
      );
      expect(element().textContent).not.toContain('no se repite');
    },
  );

  it('ends the doubt when the retry is refused for sure', async () => {
    const { press, asked, text, stable } = await loseTheAnswer();
    press('Mandar pedido');
    const data = { prices: [{ productId: 7, seenPrice: 1500, currentPrice: 1650 }] };
    (await asked('/api/v1/purchases', 'POST')).flush({ code: 'PRICE_CHANGED', data }, CONFLICT);
    (await asked('/api/v1/companies/1/catalog')).flush(pageOf([SWEET, { ...SODA, price: 1650 }]));
    await vi.waitFor(() => expect(text()).toContain('ahora sale'));
    await stable();

    press('Mandar pedido');
    (await asked('/api/v1/purchases', 'POST')).flush({ code: 'BUSY' }, CONFLICT);
    await vi.waitFor(() => expect(text()).toContain('no se guardó nada'));
    expect(text()).not.toContain(DOUBT);
  });

  const DEARER = pageOf([SWEET, { ...SODA, price: 1650 }]);

  /** The answer is lost, and the catalog is searched again after a price went up. */
  async function seeANewPriceInDoubt() {
    const screen = await loseTheAnswer();
    screen.press('Seguir eligiendo');
    await screen.stable();
    screen.write('Buscar por nombre', 'a');
    (await screen.asked('/api/v1/companies/1/catalog')).flush(DEARER);
    await screen.stable();
    return screen;
  }

  async function sendAgain(screen: Awaited<ReturnType<typeof seeANewPriceInDoubt>>) {
    screen.press('Revisar pedido');
    await screen.stable();
    screen.press('Mandar pedido');
    return (await screen.asked('/api/v1/purchases', 'POST')).request;
  }

  it('sends the same again, with the total it shows, though a price went up', async () => {
    const screen = await seeANewPriceInDoubt();
    expect(screen.text()).toContain('Total: $ 34.200');
    screen.press('Revisar pedido');
    await screen.stable();
    expect(screen.text()).toContain('Total: $ 34.200');
    expect(screen.text()).not.toContain('$ 35.700');

    screen.press('Mandar pedido');
    const { request } = await screen.asked('/api/v1/purchases', 'POST');
    expect(request.body).toEqual(screen.first.request.body);
    expect(request.headers.get('Idempotency-Key')).toBe(
      screen.first.request.headers.get('Idempotency-Key'),
    );
  });

  it('is another purchase, at the new prices, once a quantity changes', async () => {
    const screen = await seeANewPriceInDoubt();
    screen.write('Cantidad de Gaseosa cola', '20');
    await screen.stable();
    expect(screen.text()).toContain('Total: $ 52.200');

    const request = await sendAgain(screen);
    expect(request.body.lines[1]).toEqual({ productId: 7, quantity: 20, seenPrice: 1650 });
    expect(request.headers.get('Idempotency-Key')).not.toBe(
      screen.first.request.headers.get('Idempotency-Key'),
    );
  });

  it('is the same purchase again when the quantity goes back to what it was', async () => {
    const screen = await seeANewPriceInDoubt();
    screen.write('Cantidad de Gaseosa cola', '20');
    screen.write('Cantidad de Gaseosa cola', '10');

    expect((await sendAgain(screen)).body).toEqual(screen.first.request.body);
  });

  it('takes the new prices once the server says that nothing was saved', async () => {
    const screen = await seeANewPriceInDoubt();
    screen.press('Revisar pedido');
    await screen.stable();
    screen.press('Mandar pedido');
    const data = { prices: [{ productId: 7, seenPrice: 1500, currentPrice: 1650 }] };
    const refused = await screen.asked('/api/v1/purchases', 'POST');
    refused.flush({ code: 'PRICE_CHANGED', data }, CONFLICT);
    (await screen.asked('/api/v1/companies/1/catalog')).flush(DEARER);
    await vi.waitFor(() => expect(screen.text()).toContain('ahora sale'));
    await screen.stable();
    expect(screen.text()).toContain('Total: $ 35.700');

    screen.press('Mandar pedido');
    const { request } = await screen.asked('/api/v1/purchases', 'POST');
    expect(request.body.lines[1]).toEqual({ productId: 7, quantity: 10, seenPrice: 1650 });
  });

  it('still holds the first one when another quantity is refused', async () => {
    const screen = await seeANewPriceInDoubt();
    screen.write('Cantidad de Gaseosa cola', '20');
    screen.press('Revisar pedido');
    await screen.stable();
    screen.press('Mandar pedido');
    const refused = await screen.asked('/api/v1/purchases', 'POST');
    refused.flush({ code: 'PRODUCT_UNAVAILABLE', data: { productIds: [8] } }, CONFLICT);
    (await screen.asked('/api/v1/companies/1/catalog')).flush(DEARER);
    await screen.stable();
    screen.press('Seguir eligiendo');
    await screen.stable();
    screen.write('Cantidad de Gaseosa cola', '10');

    expect((await sendAgain(screen)).body).toEqual(screen.first.request.body);
  });

  const EARLIER =
    'Puede que el pedido anterior haya salido. Fijate en Pedidos antes de mandar este.';

  /** After a lost answer, asks for something else. */
  async function sendAnother() {
    const screen = await loseTheAnswer();
    screen.press('Seguir eligiendo');
    await screen.stable();
    screen.write('Cantidad de Gaseosa cola', '20');
    screen.press('Revisar pedido');
    await screen.stable();
    screen.press('Mandar pedido');
    const another = await screen.asked('/api/v1/purchases', 'POST');
    const alert = () => screen.element().querySelector('[role=alert]')?.textContent?.trim();
    return { ...screen, another, alert };
  }

  it.each(['BUSY', 'SOMETHING_NEW'])(
    'warns about the first one when another gets %s',
    async (code) => {
      const { another, alert } = await sendAnother();
      another.flush({ code }, CONFLICT);

      await vi.waitFor(() => expect(alert()).toBe(EARLIER));
    },
  );

  it('warns about both when the answer to another is lost too', async () => {
    const both =
      'Puede que este pedido y el anterior hayan salido. ' +
      'Fijate en Pedidos antes de mandar de nuevo.';
    const { another, alert, press, asked, stable } = await sendAnother();
    another.error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(alert()).toBe(both));
    await stable();

    press('Mandar pedido');
    (await asked('/api/v1/purchases', 'POST')).flush({ code: 'BUSY' }, CONFLICT);
    await stable();
    await vi.waitFor(() => expect(alert()).toBe(both));
  });

  it('warns about the first one and says why another was refused', async () => {
    const { another, alert, asked } = await sendAnother();
    another.flush({ code: 'PRODUCT_UNAVAILABLE', data: { productIds: [8] } }, CONFLICT);
    (await asked('/api/v1/companies/1/catalog')).flush(pageOf([SODA]));

    await vi.waitFor(() =>
      expect(alert()).toContain(`${EARLIER} «Alfajor triple» ya no está a la venta.`),
    );
  });

  const GONE = 'Esta empresa ya no está recibiendo pedidos.';

  it.each([
    [{ code: 'NOT_FOUND' }, NOT_FOUND],
    [
      { code: 'VALIDATION_ERROR', errors: [{ field: 'supplierId', message: 'No vende' }] },
      { status: 400, statusText: 'Bad Request' },
    ],
  ])('says that the supplier stopped taking purchases for %j', async (body, status) => {
    const { press, asked, element } = await openReview();
    press('Mandar pedido');
    (await asked('/api/v1/purchases', 'POST')).flush(body, status);

    await vi.waitFor(() =>
      expect(element().querySelector('[role=alert]')?.textContent?.trim()).toBe(GONE),
    );
  });

  it('does not blame the supplier for another refused field', async () => {
    const { press, asked, element } = await openReview();
    press('Mandar pedido');
    const body = { code: 'VALIDATION_ERROR', errors: [{ field: 'lines', message: 'Revisá' }] };
    (await asked('/api/v1/purchases', 'POST')).flush(body, { status: 400, statusText: 'Bad' });

    await vi.waitFor(() =>
      expect(element().querySelector('[role=alert]')?.textContent).toContain('Hay datos'),
    );
    expect(element().textContent).not.toContain(GONE);
  });

  it.each(['/companies/1', '/purchases/128/edit'])(
    'does not take a refused search as a supplier that left, in %s',
    async (address) => {
      const { write, asked, text, has } = await openCatalog(address);
      write('Buscar por nombre', 'cola');
      const refused = { code: 'VALIDATION_ERROR', errors: [{ field: 'q', message: 'Texto' }] };
      (await asked('/api/v1/companies/1/catalog')).flush(refused, {
        status: 400,
        statusText: 'Bad Request',
      });

      await vi.waitFor(() => expect(text()).toContain('Hay datos para corregir.'));
      expect(text()).not.toContain('No encontramos lo que buscás.');
      expect(text()).not.toContain('no está recibiendo pedidos');
      expect(has('Revisar pedido')).toBe(true);
    },
  );

  it('starts from what was asked when it is changed', async () => {
    const { box, write, press, asked, router, stable } = await openCatalog('/purchases/128/edit');
    expect(box('Cantidad de Alfajor triple').value).toBe('24');
    write('Cantidad de Alfajor triple', '');
    write('Cantidad de Gaseosa cola', '6');
    press('Revisar pedido');
    await stable();
    press('Mandar pedido');

    const request = await asked(`${PURCHASE}/lines`, 'PUT');
    const lines = [{ productId: 7, quantity: 6, seenPrice: 1500 }];
    expect(request.request.body).toEqual({ lines, version: 2 });
    request.flush(SENT);
    await vi.waitFor(() => expect(router.url).toBe('/purchases/128'));
  });

  it('says that it was accepted while it was being changed', async () => {
    const { press, asked, router, text, element, stable } =
      await openCatalog('/purchases/128/edit');
    press('Revisar pedido');
    await stable();
    press('Mandar pedido');
    (await asked(`${PURCHASE}/lines`, 'PUT')).flush({ code: 'INVALID_STATUS' }, CONFLICT);
    const accepted = { ...SENT, status: 'ACCEPTED', actions: ['cancel'] };
    (await asked(PURCHASE)).flush(accepted);
    await vi.waitFor(() => expect(router.url).toBe('/purchases/128'));
    (await asked(PURCHASE)).flush(accepted);
    await stable();

    expect(element().querySelector('[role=alert]')?.textContent).toContain('Mirá cómo quedó');
    expect(text()).toContain('Aceptado');
  });

  /** Presses until sending, from the purchase as it was. */
  async function sendTheChange() {
    const screen = await openCatalog('/purchases/128/edit');
    screen.write('Cantidad de Alfajor triple', '30');
    screen.press('Revisar pedido');
    await screen.stable();
    screen.press('Mandar pedido');
    return { ...screen, request: await screen.asked(`${PURCHASE}/lines`, 'PUT') };
  }

  it('keeps what was written when somebody else of the company changed it', async () => {
    const { request, asked, press, text, has } = await sendTheChange();
    request.flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    (await asked(PURCHASE)).flush({ ...SENT, version: 3 });
    await vi.waitFor(() => expect(text()).toContain('Otra persona cambió este pedido'));
    expect(has('Ver cómo quedó')).toBe(true);

    press('Mandar pedido');
    const { body } = (await asked(`${PURCHASE}/lines`, 'PUT')).request;
    expect(body).toMatchObject({ version: 3, lines: [{ quantity: 30 }, {}] });
  });

  it('goes to the purchase when the conflict is that it was already accepted', async () => {
    const { request, asked, router } = await sendTheChange();
    request.flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    (await asked(PURCHASE)).flush({ ...SENT, status: 'ACCEPTED', actions: ['cancel'] });

    await vi.waitFor(() => expect(router.url).toBe('/purchases/128'));
  });

  it('does not blame others when the lost answer had saved the change', async () => {
    const { request, asked, press, text } = await sendTheChange();
    request.error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(text()).toContain('No sabemos si se guardó el cambio'));

    press('Mandar pedido');
    const again = await asked(`${PURCHASE}/lines`, 'PUT');
    again.flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    (await asked(PURCHASE)).flush({ ...SENT, version: 3 });
    await vi.waitFor(() => expect(text()).toContain('Puede que ya se haya guardado'));
    expect(text()).not.toContain('Otra persona');
  });

  it('keeps a product of another page', async () => {
    const screen = await openScreen(ROUTES, '/purchases/128/edit', KIOSK);
    (await screen.asked(PURCHASE)).flush(SENT);
    (await screen.asked('/api/v1/companies/1')).flush(NORTH);
    (await screen.asked('/api/v1/companies/1/catalog')).flush(pageOf([SWEET]));
    await screen.stable();
    screen.press('Revisar pedido');
    await screen.stable();

    expect(screen.text()).toContain('Gaseosa cola');
    expect(screen.text()).toContain('Total: $ 34.200');
  });

  it('explains why it cannot be changed when the supplier is no longer there', async () => {
    const { asked, text } = await openScreen(ROUTES, '/purchases/128/edit', KIOSK);
    (await asked(PURCHASE)).flush(SENT);
    (await asked('/api/v1/companies/1')).flush({ code: 'NOT_FOUND' }, NOT_FOUND);
    (await asked('/api/v1/companies/1/catalog')).flush(pageOf([]));

    await vi.waitFor(() =>
      expect(text()).toContain('Distribuidora Norte no está recibiendo pedidos'),
    );
  });

  it('explains it too when only the search finds that the supplier left', async () => {
    const { write, asked, text, has } = await openCatalog('/purchases/128/edit');
    write('Buscar por nombre', 'cola');
    (await asked('/api/v1/companies/1/catalog')).flush({ code: 'NOT_FOUND' }, NOT_FOUND);

    await vi.waitFor(() =>
      expect(text()).toContain('Distribuidora Norte no está recibiendo pedidos'),
    );
    expect(has('Revisar pedido')).toBe(false);
  });

  it('is not changed when the server does not offer it', async () => {
    const { asked, text, has, stable } = await openScreen(ROUTES, '/purchases/128/edit', KIOSK);
    (await asked(PURCHASE)).flush({ ...SENT, status: 'ACCEPTED', actions: ['cancel'] });
    (await asked('/api/v1/companies/1')).flush(NORTH);
    (await asked('/api/v1/companies/1/catalog')).flush(pageOf([SODA]));
    await stable();

    expect(text()).toContain('Este pedido ya no se puede cambiar');
    expect(has('Revisar pedido')).toBe(false);
  });
});

describe('The list of purchases', () => {
  const summary = (id: number, status: string, shipmentStatus: string | null = null) => ({
    ...{ id, status, shipmentStatus, otherCompany: NORTH.name },
    ...{ total: 34200, createdAt: SENT.createdAt },
  });

  it('shows who does not sell what they asked for, and how each one is', async () => {
    const { asked, has, text, stable } = await openScreen(ROUTES, '/purchases', KIOSK);
    const request = await asked('/api/v1/purchases');
    expect(paramsOf(request)).toEqual({ sort: 'createdAt,desc', page: '0' });
    request.flush(pageOf([summary(127, 'ADJUSTED'), summary(121, 'DISPATCHED', 'RECEIVED')]));
    await stable();

    expect(has('Los que me hicieron')).toBe(false);
    ['Para confirmar', 'Recibido', '$ 34.200'].forEach((t) => expect(text()).toContain(t));
  });

  it('separates both sides for who sells', async () => {
    const { asked, press, text, router, stable } = await openScreen(ROUTES, '/purchases');
    const sold = await asked('/api/v1/purchases');
    expect(paramsOf(sold)['side']).toBe('SOLD');
    sold.flush(pageOf([summary(128, 'SENT')]));
    await stable();
    expect(text()).toContain('Para responder');

    press('Los que hice');
    expect(paramsOf(await asked('/api/v1/purchases'))['side']).toBe('BOUGHT');
    expect(router.url).toBe('/purchases?side=bought');
  });
});

describe('A purchase, for who buys', () => {
  async function openPurchase(purchase: object) {
    const screen = await openScreen(ROUTES, '/purchases/128', KIOSK);
    (await screen.asked(PURCHASE)).flush(purchase);
    await screen.stable();
    return screen;
  }

  it('can be changed or cancelled while nobody answered', async () => {
    const { text, has } = await openPurchase(SENT);

    ['Pedido 128 a Distribuidora Norte', 'Mandado', 'Pepe García', '$ 34.200'].forEach((part) =>
      expect(text()).toContain(part),
    );
    expect(has('Modificar pedido')).toBe(true);
    expect(has('Cancelar pedido')).toBe(true);
  });

  it.each([
    ['SENT', ['cancel']],
    ['SENT', ['cancel', 'lines']],
    ['ADJUSTED', ['cancel', 'confirm-adjustment']],
    ['ACCEPTED', ['cancel']],
    ['ON_HOLD', ['cancel']],
    ['ON_HOLD', ['cancel', 'lines']],
  ])('offers to cancel once when it is %s with %j', async (status, actions) => {
    const { element } = await openPurchase({ ...SENT, status, actions });

    const offered = [...element().querySelectorAll('button')].filter(
      (button) => button.textContent!.trim() === 'Cancelar pedido',
    );
    expect(offered).toHaveLength(1);
  });

  it('is cancelled with a reason', async () => {
    const { press, write, server, asked, text, stable } = await openPurchase(SENT);
    press('Cancelar pedido');
    press('Cancelar pedido');
    await stable();
    server.expectNone(`${PURCHASE}/cancel`);

    write('Motivo', 'Ya lo conseguimos');
    press('Cancelar pedido');
    const request = await asked(`${PURCHASE}/cancel`, 'POST');
    expect(request.request.body).toEqual({ reason: 'Ya lo conseguimos', version: 2 });
    request.flush({});
    (await asked(PURCHASE)).flush({ ...SENT, status: 'CANCELLED', actions: [] });
    await stable();
    expect(text()).toContain('Cancelaste el pedido');
  });

  it('shows what was asked next to what they can send, and confirms it', async () => {
    const lines = [{ ...SENT.lines[0], acceptedQuantity: 12 }];
    const adjusted = { ...SENT, status: 'ADJUSTED', lines, total: 9600 };
    const { text, press, asked, stable } = await openPurchase({
      ...adjusted,
      actions: ['confirm-adjustment', 'cancel'],
    });
    ['Pediste', 'Te mandan', '12', '$ 9.600'].forEach((t) => expect(text()).toContain(t));

    press('Confirmar el cambio');
    press('Confirmar el cambio');
    const request = await asked(`${PURCHASE}/confirm-adjustment`, 'POST');
    expect(request.request.body).toEqual({ version: 2 });
    request.flush({});
    (await asked(PURCHASE)).flush({ ...adjusted, status: 'ACCEPTED', actions: ['cancel'] });
    await stable();
    expect(text()).toContain('Confirmaste el cambio');
  });

  it('says why it was put on hold', async () => {
    const event = { ...SENT.events[0], id: 2, type: 'PUT_ON_HOLD', reason: 'Se rompieron 4' };
    const { element, has } = await openPurchase({
      ...{ ...SENT, status: 'ON_HOLD', events: [...SENT.events, event] },
    });

    const banner = element().querySelector('app-banner')?.textContent;
    expect(banner).toContain('Distribuidora Norte pausó tu pedido');
    expect(banner).toContain('Se rompieron 4');
    expect(has('Corregir y mandar')).toBe(true);
  });

  it.each(['SENT', 'ADJUSTED', 'ACCEPTED', 'ON_HOLD'])(
    'says that the other company is suspended when nothing is offered over a %s one',
    async (status) => {
      const event = { ...SENT.events[0], id: 2, type: 'PUT_ON_HOLD', reason: 'Se rompieron 4' };
      const events = [...SENT.events, ...(status === 'ON_HOLD' ? [event] : [])];
      const { text } = await openPurchase({ ...SENT, status, events, actions: [] });

      expect(text()).toContain(OTHER_SUSPENDED_MESSAGE);
      expect(text()).not.toContain('confirmalo');
      expect(text()).not.toContain('Corregilo');
      if (status === 'ON_HOLD') {
        expect(text()).toContain('Se rompieron 4');
      }
    },
  );

  it('does not say it over one that is finished', async () => {
    const { text } = await openPurchase({ ...SENT, status: 'CANCELLED', actions: [] });

    expect(text()).not.toContain(OTHER_SUSPENDED_MESSAGE);
  });

  it('follows the shipment after it left', async () => {
    const { text, has } = await openPurchase({
      ...{ ...SENT, status: 'DISPATCHED', actions: [] },
      shipment: { id: 57, status: 'IN_TRANSIT' },
    });

    expect(text()).toContain('En camino');
    expect(has('Ver envío')).toBe(true);
    expect(has('Cancelar pedido')).toBe(false);
  });
});

describe('A screen to buy with nothing', () => {
  const NO_MATCH = 'No encontramos nada con esos filtros';
  const MADE = 'Acá vas a ver los que hagas.';

  it.each([
    ['/purchases', true, 'Todavía no hay pedidos', 'Acá vas a ver los que te hagan.', ''],
    ['/purchases?side=bought', true, 'Todavía no hay pedidos', MADE, ''],
    ['/purchases', false, 'Todavía no hay pedidos', MADE, ''],
    ['/purchases?q=x', true, NO_MATCH, '', 'Limpiar filtros'],
  ])(
    'shows the empty state of the purchases in %s, selling: %s',
    async (address, sells, heading, explanation, action) => {
      const { asked, element, stable } = await openScreen(ROUTES, address, { sells });
      (await asked('/api/v1/purchases')).flush(pageOf([]));
      await stable();

      expect(emptyStates(element())).toEqual([[heading, explanation, action]]);
    },
  );

  it.each([
    [
      '/companies',
      'Todavía no hay empresas que vendan',
      'Cuando una empresa venda en el sistema, vas a poder pedirle desde acá.',
      '',
    ],
    [
      '/companies?q=x',
      'No encontramos ninguna empresa que venda con ese nombre',
      '',
      'Limpiar búsqueda',
    ],
  ])('shows the empty state in %s', async (address, heading, explanation, action) => {
    const { asked, element, stable } = await openScreen(ROUTES, address, KIOSK);
    (await asked('/api/v1/companies')).flush(pageOf([]));
    await stable();

    expect(emptyStates(element())).toEqual([[heading, explanation, action]]);
  });

  it.each([
    [
      '/companies/1',
      'Esta empresa todavía no publicó productos',
      'Cuando publique alguno, vas a poder pedirlo desde acá.',
      '',
    ],
    ['/companies/1?q=x', 'No encontramos nada con esa búsqueda', '', 'Limpiar búsqueda'],
  ])('shows the empty state in %s', async (address, heading, explanation, action) => {
    const { asked, element, stable } = await openScreen(ROUTES, address, KIOSK);
    (await asked('/api/v1/companies/1')).flush(NORTH);
    (await asked('/api/v1/companies/1/catalog')).flush(pageOf([]));
    await stable();

    expect(emptyStates(element())).toEqual([[heading, explanation, action]]);
  });
});
