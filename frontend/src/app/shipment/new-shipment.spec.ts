import { emptyStates } from '../../testing/screen';
import { CONFLICT, CREATED, openScreen, pageOf } from '../../testing/screen';
import { SHIPMENT_ROUTES } from './shipment.routes';

const ROUTES = [{ path: 'shipments', children: SHIPMENT_ROUTES }];
const KIOSK = { id: 2, name: 'Kiosco La Esquina', type: 'RETAILER' };
const GROCERY = { id: 3, name: 'Almacén Don Pepe', type: 'RETAILER' };

const product = (id: number, available = 2_000_000) => ({
  ...{ id, code: `P-${id}`, name: `Producto ${id}`, barcode: null, price: 100 },
  available,
});
const productsUpTo = (count: number) => Array.from({ length: count }, (_, i) => product(i + 1));

async function openNewShipment(products: object[]) {
  const screen = await openScreen(ROUTES, '/shipments/new');
  (await screen.asked('/api/v1/products')).flush(pageOf(products));
  await screen.stable();

  async function choose(company: { name: string }) {
    screen.write('¿A quién le mandás?', company.name);
    (await screen.asked('/api/v1/companies')).flush(pageOf([company]));
    await screen.stable();
    screen.press(`Elegir ${company.name}`);
  }

  /** Writes the quantity of each product, in order, and asks to dispatch. */
  async function review(...quantities: string[]) {
    quantities.forEach((quantity, i) => screen.write(`Cantidad de Producto ${i + 1}`, quantity));
    screen.press('Despachar');
    await screen.stable();
  }

  async function send() {
    screen.press('Despachar');
    return screen.asked('/api/v1/shipments', 'POST');
  }

  /** The same, for many products at once: drawing the list after each one takes too long. */
  async function reviewOneOfEach() {
    screen
      .element()
      .querySelectorAll<HTMLInputElement>('td input')
      .forEach((input) => {
        input.value = '1';
        input.dispatchEvent(new Event('input'));
      });
    await review();
  }

  await choose(KIOSK);
  return { ...screen, choose, review, reviewOneOfEach, send };
}

describe('A shipment without a purchase', () => {
  it('does not ask to confirm more than 100 products', async () => {
    const { reviewOneOfEach, dialog, text, server } = await openNewShipment(productsUpTo(101));

    await reviewOneOfEach();

    expect(text()).toContain('Un envío puede tener hasta 100 productos. Sacá algunos.');
    expect(dialog()).toBeNull();
    server.expectNone('/api/v1/shipments');
  });

  it('sends exactly 100 products', async () => {
    const { reviewOneOfEach, send } = await openNewShipment(productsUpTo(100));

    await reviewOneOfEach();

    expect((await send()).request.body.lines).toHaveLength(100);
  });

  it('says next to the quantity that more than 1.000.000 cannot be sent', async () => {
    const { review, dialog, element, server } = await openNewShipment([product(1)]);

    await review('1000001');

    expect(element().querySelector('td.answer')?.textContent ?? '').toContain(
      'Se pueden mandar hasta 1.000.000.',
    );
    expect(dialog()).toBeNull();
    server.expectNone('/api/v1/shipments');
  });

  it('sends exactly 1.000.000 of a product', async () => {
    const { review, send } = await openNewShipment([product(1)]);

    await review('1000000');

    expect((await send()).request.body.lines).toEqual([{ productId: 1, quantity: 1_000_000 }]);
  });

  it('says how much there is when the stock is what does not reach', async () => {
    const { review, element } = await openNewShipment([product(1, 5)]);

    await review('1000001');

    expect(element().querySelector('td.answer')?.textContent ?? '').toContain(
      'Solo hay 5 unidades.',
    );
  });

  it('lets another company be chosen when the chosen one is gone', async () => {
    const { review, send, choose, dialog, element, text, box, stable, router } =
      await openNewShipment([product(1)]);
    await review('7');

    (await send()).flush({ code: 'NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
    await stable();

    await vi.waitFor(() => expect(dialog()).toBeNull());
    expect(text()).toContain('Esa empresa ya no está disponible. Elegí otra.');
    expect(document.activeElement?.tagName).toBe('APP-BANNER');
    expect(element().querySelector('.destination')).toBeNull();
    expect(box('Cantidad de Producto 1').value).toBe('7');

    await choose(GROCERY);
    await review('7');
    const request = await send();
    expect(request.request.body).toEqual({
      destinationId: GROCERY.id,
      lines: [{ productId: 1, quantity: 7 }],
    });
    request.flush({ id: 57 }, CREATED);
    await vi.waitFor(() => expect(router.url).toBe('/shipments/57'));
  });

  it('tries again with the same key after a lost answer', async () => {
    const { review, send, text } = await openNewShipment([product(1)]);
    await review('7');
    const first = await send();
    first.error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(text()).toContain('No pudimos completar la operación.'));

    const second = await send();

    expect(second.request.headers.get('Idempotency-Key')).toBe(
      first.request.headers.get('Idempotency-Key'),
    );
  });

  it('says that the company is gone when the retry of a lost answer finds it so', async () => {
    const { review, send, dialog, element, text, box } = await openNewShipment([product(1)]);
    await review('7');
    const first = await send();
    first.error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(text()).toContain('No pudimos completar la operación.'));

    const second = await send();
    expect(second.request.headers.get('Idempotency-Key')).toBe(
      first.request.headers.get('Idempotency-Key'),
    );
    // The server looks at the key before the company: a 404 says that nothing was sent.
    second.flush({ code: 'NOT_FOUND' }, { status: 404, statusText: 'Not Found' });

    await vi.waitFor(() => expect(dialog()).toBeNull());
    expect(text()).toContain('Esa empresa ya no está disponible. Elegí otra.');
    expect(text()).not.toContain('No sabemos si el envío salió');
    expect(element().querySelector('.destination')).toBeNull();
    expect(box('Cantidad de Producto 1').value).toBe('7');
  });
});

describe('A shipment with a product without a barcode', () => {
  const refused = (productIds?: number[]) => ({
    code: 'BARCODE_REQUIRED',
    data: productIds && { productIds },
  });
  const links = (element: Element) =>
    [...element.querySelectorAll<HTMLAnchorElement>('app-banner a')].map((a) => ({
      text: a.textContent!.replace(/\s+/g, ' ').trim(),
      href: a.getAttribute('href'),
      target: a.target,
    }));
  const linkTo = (id: number) => ({
    text: `Cargar el código de Producto ${id} (se abre en otra pestaña)`,
    href: `/stock/${id}/edit`,
    target: '_blank',
  });

  async function refuse(productIds?: number[]) {
    const screen = await openNewShipment([product(1), product(2), product(3)]);
    await screen.review('7', '2');
    (await screen.send()).flush(refused(productIds), CONFLICT);
    await screen.stable();
    await vi.waitFor(() => expect(screen.dialog()).toBeNull());
    return screen;
  }

  it('names it, links to load its barcode and lets it be taken out', async () => {
    const { element, text, has } = await refuse([2]);

    expect(text()).toContain(
      '«Producto 2» no tiene código de barras. Cargáselo antes de mandarlo.',
    );
    expect(links(element())).toEqual([linkTo(2)]);
    expect(has('Quitar del envío')).toBe(true);
    expect(document.activeElement?.tagName).toBe('APP-BANNER');
  });

  it('names all of them, with a link for each one', async () => {
    const { element, text, has } = await refuse([1, 2]);

    expect(text()).toContain(
      '«Producto 1» y «Producto 2» no tienen código de barras. Cargáselos antes de mandarlos.',
    );
    expect(links(element())).toEqual([linkTo(1), linkTo(2)]);
    expect(has('Quitar del envío')).toBe(false);
  });

  it.each([[[]], [undefined]])(
    'says the general message of the code when the products are %j',
    async (productIds) => {
      const { element, text, has } = await refuse(productIds);

      expect(text()).toContain('Cargale el código de barras antes de mandarlo.');
      expect(links(element())).toEqual([]);
      expect(has('Quitar del envío')).toBe(false);
    },
  );

  it('keeps the quantities, and sends them after the barcode is loaded', async () => {
    const { box, review, send, router, text } = await refuse([2]);
    expect(box('Cantidad de Producto 1').value).toBe('7');
    expect(box('Cantidad de Producto 2').value).toBe('2');

    await review();
    expect(text()).not.toContain('no tiene código de barras');
    const request = await send();
    expect(request.request.body.lines).toEqual([
      { productId: 1, quantity: 7 },
      { productId: 2, quantity: 2 },
    ]);
    request.flush({ id: 57 }, CREATED);
    await vi.waitFor(() => expect(router.url).toBe('/shipments/57'));
  });

  it('sends the rest once it is taken out', async () => {
    const { press, review, send, box, text } = await refuse([2]);

    press('Quitar del envío');
    expect(text()).not.toContain('no tiene código de barras');
    expect(box('Cantidad de Producto 2').value).toBe('');
    await review();

    expect((await send()).request.body.lines).toEqual([{ productId: 1, quantity: 7 }]);
  });
});

describe('A shipment whose answer was lost', () => {
  const UNKNOWN = 'No sabemos si el envío salió';

  async function lose() {
    const screen = await openNewShipment([product(1)]);
    await screen.review('7');
    (await screen.send()).error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(screen.text()).toContain('No pudimos completar la operación.'));
    return screen;
  }

  const short = {
    code: 'NOT_ENOUGH_STOCK',
    data: { products: [{ productId: 1, requested: 7, available: 3 }] },
  };

  it('says that the stock does not reach when the retry finds it so', async () => {
    const screen = await lose();

    (await screen.send()).flush(short, CONFLICT);
    await screen.stable();
    await vi.waitFor(() => expect(screen.dialog()).toBeNull());

    expect(screen.text()).toContain('«Producto 1»: solo hay 3 unidades.');
    expect(screen.has('Quitar del envío')).toBe(true);
    expect(screen.text()).not.toContain(UNKNOWN);
  });

  it('says that the barcode is missing when the retry finds it so', async () => {
    const screen = await lose();

    (await screen.send()).flush({ code: 'BARCODE_REQUIRED', data: { productIds: [1] } }, CONFLICT);
    await screen.stable();
    await vi.waitFor(() => expect(screen.dialog()).toBeNull());

    expect(screen.text()).toContain('«Producto 1» no tiene código de barras.');
    expect(screen.text()).not.toContain(UNKNOWN);
  });

  it('warns that it may have gone out when the person goes back', async () => {
    const screen = await lose();

    screen.press('Volver');

    await vi.waitFor(() => expect(screen.text()).toContain(UNKNOWN));
  });

  it('warns about a later lost answer after a shortage', async () => {
    const screen = await lose();
    (await screen.send()).flush(short, CONFLICT);
    await screen.stable();
    await vi.waitFor(() => expect(screen.dialog()).toBeNull());
    // The shortage asks for the products again.
    (await screen.asked('/api/v1/products')).flush(pageOf([product(1, 3)]));
    await screen.review('1');
    (await screen.send()).error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(screen.text()).toContain('No pudimos completar la operación.'));

    screen.press('Volver');

    await vi.waitFor(() => expect(screen.text()).toContain(UNKNOWN));
  });
});

describe('A shipment without a purchase with nothing to send', () => {
  it.each([
    [
      '/shipments/new',
      'No tenés stock para mandar',
      'Cargá stock o recibí un envío, y vas a poder mandarlo desde acá.',
    ],
    ['/shipments/new?q=x', 'No encontramos nada con esa búsqueda', ''],
  ])('shows the empty state in %s', async (address, heading, explanation) => {
    const { asked, element, stable } = await openScreen(ROUTES, address);
    (await asked('/api/v1/products')).flush(pageOf([]));
    await stable();

    expect(emptyStates(element())).toEqual([[heading, explanation, '']]);
  });
});
