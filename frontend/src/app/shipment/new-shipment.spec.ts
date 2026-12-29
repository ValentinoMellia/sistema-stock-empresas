import { CREATED, openScreen, pageOf } from '../../testing/screen';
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
