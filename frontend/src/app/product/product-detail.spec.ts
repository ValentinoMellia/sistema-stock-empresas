import { emptyStates } from '../../testing/screen';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { openScreen } from '../../testing/screen';
import { Role, Session } from '../core/session';
import { ProductDetail } from './product-detail';
import { Product } from './product.model';

const COLA: Product = {
  id: 7,
  code: 'G-225',
  name: 'Gaseosa cola',
  barcode: '7791234500062',
  stock: 300,
  reserved: 10,
  available: 290,
  price: 1500,
  published: true,
  version: 4,
};
const MOVEMENT = {
  id: 1,
  type: 'CORRECTION',
  quantity: -2,
  resultingStock: 300,
  reason: 'rotura',
  user: 'Nora Díaz',
  otherCompany: null,
  createdAt: '2026-01-10T12:00:00Z',
};
const PRICE = {
  id: 1,
  oldPrice: 1350,
  newPrice: 1500,
  user: 'Diego Paz',
  createdAt: '2026-01-10T12:00:00Z',
};
const CREATED = { status: 201, statusText: 'Created' };
const CONFLICT = { status: 409, statusText: 'Conflict' };
const page = (content: object[]) => ({
  content,
  page: { number: 0, size: 20, totalElements: content.length, totalPages: 1 },
});

async function openProduct(
  product: Partial<Product> = {},
  { role = 'SUPERVISOR' as Role, sells = true } = {},
) {
  // jsdom does not have it. The rest of the dialog of the browser was tried by hand.
  HTMLDialogElement.prototype.showModal = function () {
    this.open = true;
  };
  HTMLDialogElement.prototype.close = function () {
    this.open = false;
    this.dispatchEvent(new Event('close'));
  };
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter([{ path: 'stock/:id', component: ProductDetail }], withComponentInputBinding()),
    ],
  });
  const server = TestBed.inject(HttpTestingController);
  const signedIn = TestBed.inject(Session).signIn('nora@example.com', 'a made-up password');
  server
    .expectOne('/api/v1/session')
    .flush({ name: 'Nora', role, company: 'Norte', sellsToCompanies: sells });
  await signedIn;

  const harness = await RouterTestingHarness.create();
  document.body.append(harness.fixture.nativeElement);
  await TestBed.inject(Router).navigateByUrl('/stock/7');
  harness.detectChanges();
  const element = () => harness.routeNativeElement!;
  const answerHistory = () => {
    server
      .match(
        (request) => request.url === '/api/v1/products/7/movements' && request.method === 'GET',
      )
      .forEach((request) => request.flush(page([MOVEMENT])));
    server
      .match((request) => request.url === '/api/v1/products/7/price-changes')
      .forEach((request) => request.flush(page([PRICE])));
  };
  server.expectOne('/api/v1/products/7').flush({ ...COLA, ...product });
  await vi.waitFor(() => {
    harness.detectChanges();
    answerHistory();
    expect(element().querySelectorAll('tbody tr').length).toBe(2);
  });
  const stable = () => harness.fixture.whenStable();
  await stable();
  const buttons = () => [...element().querySelectorAll<HTMLElement>('button, a')];
  const box = (label: string) => {
    const tag = [...element().querySelectorAll('label')].find((l) =>
      l.textContent?.trim().startsWith(label),
    );
    return element().querySelector<HTMLInputElement>(`#${tag?.htmlFor}`)!;
  };
  return {
    server,
    element,
    stable,
    box,
    has: (text: string) => buttons().some((b) => b.textContent?.trim() === text),
    dialog: () => element().querySelector('dialog'),
    /** The one of the dialog, when both have the same name. */
    press: async (text: string) => {
      const found = buttons().filter((b) => b.textContent?.trim() === text);
      (found.find((b) => b.closest('dialog')) ?? found[0]).click();
      harness.detectChanges();
    },
    write: (label: string, text: string) => {
      box(label).value = text;
      box(label).dispatchEvent(new Event('input'));
      box(label).dispatchEvent(new Event('blur'));
      harness.detectChanges();
    },
    /** For when the screen may look at the product more than once. */
    settle: async (changed: Partial<Product>) => {
      let asked = false;
      // Twice: after the answer the screen may ask for the product again.
      for (let round = 0; round < 2; round++) {
        await vi.waitFor(() => {
          harness.detectChanges();
          const requests = server.match({ method: 'GET', url: '/api/v1/products/7' });
          asked ||= requests.length > 0;
          requests.forEach((request) => request.flush({ ...COLA, ...changed }));
          answerHistory();
          expect(asked && harness.fixture.isStable()).toBe(true);
        });
        await new Promise((resolve) => setTimeout(resolve));
        harness.detectChanges();
      }
    },
    /** After a change, the screen asks again for everything. */
    refresh: async (changed: Partial<Product>) => {
      await vi.waitFor(() => {
        harness.detectChanges();
        server
          .expectOne({ method: 'GET', url: '/api/v1/products/7' })
          .flush({ ...COLA, ...changed });
      });
      await vi.waitFor(() => {
        harness.detectChanges();
        answerHistory();
        expect(harness.fixture.isStable()).toBe(true);
      });
    },
  };
}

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

describe('ProductDetail', () => {
  it('shows the product, its movements and its old prices', async () => {
    const { element } = await openProduct();

    const text = element().textContent;
    ['Gaseosa cola', 'G-225', '300', '290', '$\u00a01.500', 'Publicado'].forEach((part) =>
      expect(text).toContain(part),
    );
    expect(text).toContain('Corrección: rotura');
    expect(text).toContain('Nora Díaz');
    expect(text).toContain('$\u00a01.350');
  });

  it('names the other company when somebody of it moved the stock', async () => {
    const { server, element, stable } = await openProduct();
    TestBed.inject(Router).navigateByUrl('/stock/7?movementsPage=2');
    const request = await vi.waitFor(() =>
      server.expectOne((r) => r.url === '/api/v1/products/7/movements'),
    );
    const returned = { ...MOVEMENT, type: 'SHIPMENT_RETURNED', reason: null };
    request.flush(page([{ ...returned, user: null, otherCompany: 'Kiosco Don Pepe' }]));
    await stable();

    const cells = [...element().querySelector('tbody tr')!.querySelectorAll('td')];
    expect(cells[1].textContent).toBe('Volvió de un envío');
    expect(cells[2].textContent).toBe('Kiosco Don Pepe');
  });

  it.each([
    ['OPERATOR', false],
    ['SUPERVISOR', true],
    ['ADMIN', true],
  ] as const)('offers a %s to correct the stock: %s', async (role, offered) => {
    const { has } = await openProduct({}, { role });

    expect(has('Corregir stock')).toBe(offered);
    expect(has('Registrar entrada')).toBe(true);
  });

  it('does not speak of selling to a company that does not', async () => {
    const { element, has } = await openProduct({ published: false }, { sells: false });

    expect(has('Publicar')).toBe(false);
    expect(element().querySelector('dl')?.textContent).not.toContain('Reservado');
  });

  it('can stop offering a product although the company no longer sells', async () => {
    const { has } = await openProduct({ published: true }, { sells: false });

    expect(has('Dejar de ofrecer')).toBe(true);
  });

  it('adds what came in, and says it', async () => {
    const { element, server, press, write, dialog, refresh } = await openProduct();
    await press('Registrar entrada');
    write('Cantidad', '24');
    expect(dialog()?.textContent).toContain('Van a quedar 324.');
    await press('Sumar 24');

    const request = server.expectOne({ method: 'POST', url: '/api/v1/products/7/movements' });
    expect(request.request.body).toEqual({ type: 'INBOUND', quantity: 24, reason: null });
    expect(request.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
    request.flush(MOVEMENT, CREATED);
    await refresh({ stock: 324, available: 314 });

    expect(dialog()).toBeNull();
    expect(element().querySelector('[role=status]')?.textContent).toContain('Sumaste 24');
    expect(element().querySelector('dl')?.textContent).toContain('324');
  });

  it('repeats the same key for the same request, and changes it with the quantity', async () => {
    const { server, press, write, dialog, stable } = await openProduct();
    const send = async (button: string) => {
      await press(button);
      const request = server.expectOne({ method: 'POST', url: '/api/v1/products/7/movements' });
      request.flush({ code: 'UNEXPECTED_ERROR' }, { status: 500, statusText: 'Error' });
      await vi.waitFor(() => expect(dialog()?.querySelector('[role=alert]')).toBeTruthy());
      await stable();
      return request.request.headers.get('Idempotency-Key');
    };
    await press('Registrar entrada');
    write('Cantidad', '24');
    const first = await send('Sumar 24');
    const second = await send('Sumar 24');
    write('Cantidad', '30');
    const third = await send('Sumar 30');

    expect(second).toBe(first);
    expect(third).not.toBe(first);
  });

  it('does not add more than a million at once', async () => {
    const { server, press, write, box } = await openProduct();
    await press('Registrar entrada');
    write('Cantidad', '1000001');
    await press('Sumar');

    expect(box('Cantidad').closest('app-field')?.textContent).toContain('1.000.000');
    server.expectNone({ method: 'POST', url: '/api/v1/products/7/movements' });
  });

  it.each(['291', '0', '-1', '1,5', ''])('does not take out %s units of 290', async (quantity) => {
    const { server, press, write, box, stable } = await openProduct();
    await press('Registrar salida');
    write('Cantidad', quantity);
    box('Cantidad').form!.requestSubmit();
    await stable();

    expect(box('Cantidad').getAttribute('aria-invalid')).toBe('true');
    server.expectNone({ method: 'POST', url: '/api/v1/products/7/movements' });
  });

  it('asks to count again when the stock changed meanwhile', async () => {
    const { server, press, write, box, dialog, refresh, stable } = await openProduct();
    await press('Corregir stock');
    write('¿Cuántas hay', '298');
    write('Motivo', 'Dos botellas rotas');
    expect(dialog()?.textContent).toContain('Vas a descontar 2 unidades.');
    await press('Corregir stock');

    const request = server.expectOne({ method: 'POST', url: '/api/v1/products/7/corrections' });
    expect(request.request.body).toEqual({
      newStock: 298,
      seenStock: 300,
      reason: 'Dos botellas rotas',
      version: 4,
    });
    request.flush({ code: 'STOCK_CHANGED', data: { stock: 294 } }, CONFLICT);
    await refresh({ stock: 294, available: 284, version: 5 });
    await stable();

    expect(dialog()?.querySelector('[role=alert]')?.textContent).toContain('294');
    // The old count is no longer good, and the second click of a double one sends nothing.
    expect(box('¿Cuántas hay').value).toBe('');
    expect(box('Motivo').value).toBe('Dos botellas rotas');
    await press('Corregir stock');
    server.expectNone({ method: 'POST', url: '/api/v1/products/7/corrections' });
  });

  it('does not correct below what is reserved, nor without a reason', async () => {
    const { server, press, write, box, stable } = await openProduct();
    await press('Corregir stock');
    write('¿Cuántas hay', '9');
    await press('Corregir stock');
    await stable();

    expect(box('¿Cuántas hay').closest('app-field')?.textContent).toContain('reservadas');
    expect(box('Motivo').getAttribute('aria-invalid')).toBe('true');
    server.expectNone({ method: 'POST', url: '/api/v1/products/7/corrections' });
  });

  it('says how much was reserved meanwhile, keeping what was written', async () => {
    const { element, server, press, write, box, refresh, stable } = await openProduct();
    await press('Corregir stock');
    write('¿Cuántas hay', '20');
    write('Motivo', 'Dos botellas rotas');
    await press('Corregir stock');
    server
      .expectOne({ method: 'POST', url: '/api/v1/products/7/corrections' })
      .flush({ code: 'BELOW_RESERVED', data: { reserved: 50 } }, CONFLICT);
    await refresh({ reserved: 50, available: 250, version: 5 });
    await stable();

    expect(box('¿Cuántas hay').closest('app-field')?.textContent).toContain(
      'No puede quedar en menos de 50: están reservadas para pedidos.',
    );
    expect(document.activeElement).toBe(box('¿Cuántas hay'));
    expect(box('¿Cuántas hay').value).toBe('20');
    expect(box('Motivo').value).toBe('Dos botellas rotas');
    expect(element().querySelector('dl')?.textContent).toContain('50');
    await press('Corregir stock');
    server.expectNone({ method: 'POST', url: '/api/v1/products/7/corrections' });
  });

  it.each([
    ['Corregir stock', '¿Cuántas hay', 'Corregir stock', 'Escribí cuántas hay.'],
    ['Registrar entrada', 'Cantidad', 'Sumar', 'Escribí cuántas.'],
    ['Cambiar precio', 'Precio nuevo', 'Guardar precio', 'Escribí el precio.'],
  ])('takes only spaces in %s as nothing written', async (open, label, send, message) => {
    const { server, press, write, box, stable } = await openProduct();
    await press(open);
    write(label, '   ');
    if (open === 'Corregir stock') {
      write('Motivo', 'Recuento');
    }
    await press(send);
    await stable();

    expect(box(label).closest('app-field')?.textContent).toContain(message);
    server.expectNone((request) => request.method !== 'GET');
  });

  it.each([1_000_001, 1_000_000_000])(
    'corrects the stock to %s, as the API does',
    async (stock) => {
      const { server, press, write } = await openProduct();
      await press('Corregir stock');
      write('¿Cuántas hay', `${stock}`);
      write('Motivo', 'Recuento');
      await press('Corregir stock');

      const request = server.expectOne({ method: 'POST', url: '/api/v1/products/7/corrections' });
      expect(request.request.body.newStock).toBe(stock);
    },
  );

  it('does not correct the stock to more than a thousand million, and says so', async () => {
    const { server, press, write, box, stable } = await openProduct();
    await press('Corregir stock');
    write('¿Cuántas hay', '1000000001');
    write('Motivo', 'Recuento');
    await press('Corregir stock');
    await stable();

    expect(box('¿Cuántas hay').closest('app-field')?.textContent).toContain(
      'Puede ser hasta 1.000.000.000.',
    );
    server.expectNone({ method: 'POST', url: '/api/v1/products/7/corrections' });
  });

  const refuseBelowReserved = async () => {
    const screen = await openProduct({ reserved: 50, available: 250 });
    const { server, press, write } = screen;
    await press('Corregir stock');
    write('¿Cuántas hay', '50');
    write('Motivo', 'Recuento');
    await press('Corregir stock');
    server
      .expectOne({ method: 'POST', url: '/api/v1/products/7/corrections' })
      .flush({ code: 'BELOW_RESERVED', data: { reserved: 60 } }, CONFLICT);
    return screen;
  };

  it('asks to count again if the stock also changed when more was reserved', async () => {
    const { server, press, box, dialog, refresh, stable } = await refuseBelowReserved();
    await refresh({ stock: 260, reserved: 60, available: 200, version: 5 });
    await stable();

    expect(dialog()?.querySelector('[role=alert]')?.textContent).toContain('ahora hay 260');
    expect(box('¿Cuántas hay').value).toBe('');
    expect(box('Motivo').value).toBe('Recuento');
    await press('Corregir stock');
    server.expectNone({ method: 'POST', url: '/api/v1/products/7/corrections' });
  });

  it('keeps what was written if it cannot look again after that refusal', async () => {
    const { server, box, dialog, stable } = await refuseBelowReserved();
    await vi.waitFor(() =>
      server
        .expectOne({ method: 'GET', url: '/api/v1/products/7' })
        .error(new ProgressEvent('error')),
    );
    await vi.waitFor(() =>
      expect(box('¿Cuántas hay').closest('app-field')?.textContent).toContain(
        'No puede quedar menos stock que el reservado para pedidos.',
      ),
    );
    await stable();

    expect(dialog()?.open).toBe(true);
    expect(box('¿Cuántas hay').value).toBe('50');
    expect(box('Motivo').value).toBe('Recuento');
  });

  it('changes the price', async () => {
    const { server, press, write, dialog, refresh } = await openProduct();
    await press('Cambiar precio');
    write('Precio nuevo', '1.650,50');
    await press('Guardar precio');

    const request = server.expectOne({ method: 'PUT', url: '/api/v1/products/7/price' });
    expect(request.request.body).toEqual({ price: 1650.5, version: 4 });
    request.flush({ ...COLA, price: 1650.5, version: 5 });
    await refresh({ price: 1650.5, version: 5 });

    expect(dialog()).toBeNull();
  });

  it.each(['0', 'abc', '', '1500'])('does not accept %s as the new price', async (price) => {
    const { server, press, write, box, stable } = await openProduct();
    await press('Cambiar precio');
    write('Precio nuevo', price);
    await press('Guardar precio');
    await stable();

    expect(box('Precio nuevo').getAttribute('aria-invalid')).toBe('true');
    server.expectNone({ method: 'PUT', url: '/api/v1/products/7/price' });
  });

  it('does not replace the price of another person without showing it first', async () => {
    const { server, press, write, box, dialog, has, refresh, stable } = await openProduct();
    await press('Cambiar precio');
    write('Precio nuevo', '1650');
    await press('Guardar precio');
    server
      .expectOne({ method: 'PUT', url: '/api/v1/products/7/price' })
      .flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    await refresh({ price: 1700, version: 5 });
    await stable();

    expect(dialog()?.querySelector('[role=alert]')?.textContent).toContain('$\u00a01.700');
    expect(box('Precio nuevo').value).toBe('1650');
    expect(has('Guardar precio')).toBe(false);

    await press('Entendido');
    await press('Guardar precio');
    expect(
      server.expectOne({ method: 'PUT', url: '/api/v1/products/7/price' }).request.body,
    ).toEqual({ price: 1650, version: 5 });
  });

  it.each([
    [true, 'Dejar de ofrecer', false],
    [false, 'Publicar', true],
  ])('changes whether it is offered: from %s with %s', async (published, button, sent) => {
    const { server, press, dialog, refresh } = await openProduct({ published });
    await press(button);
    await press(button);

    const request = server.expectOne({ method: 'PUT', url: '/api/v1/products/7/publication' });
    expect(request.request.body).toEqual({ published: sent, version: 4 });
    request.flush({ ...COLA, published: sent, version: 5 });
    await refresh({ published: sent, version: 5 });

    expect(dialog()).toBeNull();
  });

  it('asks for the price before offering a product without one', async () => {
    const { press, dialog } = await openProduct({ published: false, price: null });
    await press('Publicar');

    expect(dialog()?.querySelector('h2')?.textContent).toContain('Poner precio');
    expect(dialog()?.textContent).toContain('Sin precio no se puede publicar');
  });

  it('cannot be closed while it saves: the person would think it was cancelled', async () => {
    const { server, press, write, dialog, refresh } = await openProduct();
    await press('Registrar salida');
    write('Cantidad', '6');
    await press('Descontar 6');
    const request = server.expectOne({ method: 'POST', url: '/api/v1/products/7/movements' });

    const escape = new Event('cancel', { cancelable: true });
    dialog()!.dispatchEvent(escape);
    expect(escape.defaultPrevented).toBe(true);
    await press('Cancelar');
    expect(dialog()?.open).toBe(true);
    // The second click of a double one.
    await press('Descontar 6');
    server.expectNone({ method: 'POST', url: '/api/v1/products/7/movements' });

    request.flush(MOVEMENT, CREATED);
    await refresh({ stock: 294, available: 284 });
    expect(dialog()).toBeNull();
  });

  it('looks again at the product when closing after an answer that was lost', async () => {
    const { element, server, press, write, dialog, refresh, stable } = await openProduct();
    await press('Registrar salida');
    write('Cantidad', '6');
    await press('Descontar 6');
    server
      .expectOne({ method: 'POST', url: '/api/v1/products/7/movements' })
      .error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(dialog()?.querySelector('[role=alert]')).toBeTruthy());
    await stable();

    await press('Cancelar');
    await refresh({ stock: 294, available: 284 });
    expect(element().querySelector('dl')?.textContent).toContain('294');
  });

  it('says how much there is when the server has less than the screen', async () => {
    const { server, press, write, box, refresh, stable } = await openProduct();
    await press('Registrar salida');
    write('Cantidad', '100');
    await press('Descontar 100');
    server
      .expectOne({ method: 'POST', url: '/api/v1/products/7/movements' })
      .flush({ code: 'NOT_ENOUGH_STOCK' }, CONFLICT);
    await refresh({ stock: 20, available: 10 });
    await stable();

    expect(box('Cantidad').closest('app-field')?.textContent).toContain('10 unidades');
  });

  it('keeps what was written when the product is busy, to send it again', async () => {
    const { server, press, write, box, dialog, stable } = await openProduct();
    const sell = () => server.expectOne({ method: 'POST', url: '/api/v1/products/7/movements' });
    await press('Registrar salida');
    write('Cantidad', '6');
    write('Motivo', 'Venta en el local');
    await press('Descontar 6');
    const first = sell();
    first.flush({ code: 'BUSY' }, { status: 503, statusText: 'Service Unavailable' });
    await vi.waitFor(() => expect(dialog()?.querySelector('[role=alert]')).toBeTruthy());
    await stable();

    expect(dialog()?.querySelector('[role=alert]')?.textContent).toContain(
      'Otra operación está en curso y no se guardó nada. Probá de nuevo.',
    );
    expect(dialog()?.open).toBe(true);
    expect(box('Cantidad').value).toBe('6');
    expect(box('Motivo').value).toBe('Venta en el local');

    await press('Descontar 6');
    expect(sell().request.headers.get('Idempotency-Key')).toBe(
      first.request.headers.get('Idempotency-Key'),
    );
  });

  it('does not promise that nothing was saved if the answer before was lost', async () => {
    const { server, press, write, dialog, stable } = await openProduct();
    const sell = () => server.expectOne({ method: 'POST', url: '/api/v1/products/7/movements' });
    const alert = () => dialog()?.querySelector('[role=alert]')?.textContent;
    await press('Registrar salida');
    write('Cantidad', '6');
    await press('Descontar 6');
    sell().error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(alert()).toBeTruthy());
    await stable();

    await press('Descontar 6');
    sell().flush({ code: 'BUSY' }, { status: 503, statusText: 'Service Unavailable' });
    await vi.waitFor(() => expect(alert()).toBeTruthy());
    await stable();

    expect(alert()).toContain('No pudimos completar la operación. Probá de nuevo.');
    expect(alert()).not.toContain('no se guardó nada');
  });

  it('shows the change of another person before publishing', async () => {
    const { server, press, dialog, has, refresh, stable } = await openProduct({ published: false });
    await press('Publicar');
    await press('Publicar');
    server
      .expectOne({ method: 'PUT', url: '/api/v1/products/7/publication' })
      .flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    await refresh({ published: false, price: 1700, version: 5 });
    await stable();

    expect(dialog()?.textContent).toContain('$\u00a01.700');
    expect(document.activeElement?.tagName).toBe('APP-BANNER');
    await press('Entendido');
    await stable();
    expect(document.activeElement?.textContent?.trim()).toBe('Publicar');
    await press('Publicar');
    expect(
      server.expectOne({ method: 'PUT', url: '/api/v1/products/7/publication' }).request.body,
    ).toEqual({ published: true, version: 5 });
    expect(has('Entendido')).toBe(false);
  });

  it('explains a price that cannot be read, also in a product without one', async () => {
    const { press, write, box } = await openProduct({ price: null });
    await press('Cambiar precio');
    write('Precio nuevo', 'abc');

    expect(box('Precio nuevo').closest('app-field')?.textContent).toContain('1.650,50');
  });

  /** The answer is lost, the person sends it again, and the server says it has changed. */
  const retryAfterALostAnswer = async (
    screen: Awaited<ReturnType<typeof openProduct>>,
    what: 'price' | 'publication',
    button: string,
  ) => {
    const { server, press, dialog, stable } = screen;
    const sent = () => server.expectOne({ method: 'PUT', url: `/api/v1/products/7/${what}` });
    await press(button);
    sent().error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(dialog()?.querySelector('[role=alert]')).toBeTruthy());
    await stable();
    await press(button);
    sent().flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
  };

  it.each([
    [1650, true],
    [1700, false],
  ])('after a lost answer, a price left at %s counts as saved: %s', async (price, saved) => {
    const screen = await openProduct();
    const { element, press, write, dialog, settle } = screen;
    await press('Cambiar precio');
    write('Precio nuevo', '1650');
    await retryAfterALostAnswer(screen, 'price', 'Guardar precio');
    await settle({ price, version: 5 });

    expect(dialog() === null).toBe(saved);
    expect(element().textContent?.includes('El precio quedó en')).toBe(saved);
    expect(element().textContent?.includes('Otra persona cambió')).toBe(!saved);
  });

  it.each([
    [false, 'Publicar', true, 'ya está en tu catálogo'],
    [true, 'Dejar de ofrecer', false, 'salió de tu catálogo'],
  ])(
    'after a lost answer, says it is done if it is: from %s with %s',
    async (published, button, sent, notice) => {
      const screen = await openProduct({ published });
      const { element, press, dialog, settle } = screen;
      await press(button);
      await retryAfterALostAnswer(screen, 'publication', button);
      await settle({ published: sent, version: 5 });

      expect(dialog()).toBeNull();
      expect(element().textContent).toContain(notice);
    },
  );

  it('after a lost answer, shows the change of another person if it is not done', async () => {
    const screen = await openProduct({ published: false });
    const { press, dialog, settle } = screen;
    await press('Publicar');
    await retryAfterALostAnswer(screen, 'publication', 'Publicar');
    await settle({ published: false, version: 5 });

    expect(dialog()?.textContent).toContain('Otra persona cambió este producto');
  });

  it.each([
    [false, 'Publicar'],
    [true, 'Dejar de ofrecer'],
  ])(
    'does not leave the focus on the opposite of what was asked: from %s with %s',
    async (published, button) => {
      const { server, press, dialog, settle, stable } = await openProduct({ published });
      await press(button);
      await press(button);
      server
        .expectOne({ method: 'PUT', url: '/api/v1/products/7/publication' })
        .flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
      await settle({ published: !published, version: 5 });
      expect(dialog()?.textContent).toContain('Otra persona cambió este producto');

      await press('Entendido');
      await stable();
      expect(document.activeElement?.textContent?.trim()).toBe('Cancelar');
    },
  );

  it('reads again after a change only when the dialog is out of sight, and once', async () => {
    const { server, press, write, dialog, refresh, stable } = await openProduct();
    const product = { method: 'GET', url: '/api/v1/products/7' };
    await press('Cambiar precio');
    write('Precio nuevo', '1650');
    await press('Guardar precio');
    const leave = slowExit(dialog()!);
    server
      .expectOne({ method: 'PUT', url: '/api/v1/products/7/price' })
      .flush({ ...COLA, price: 1650, version: 5 });
    await askedByNow();

    // With the new price it would say in red that it already is the price.
    server.expectNone(product);
    expect(dialog()?.querySelector('[aria-invalid]')).toBeNull();

    await leave();
    await refresh({ price: 1650, version: 5 });
    server.expectNone(product);
    expect(dialog()).toBeNull();
  });

  it('does not bring back a used dialog when reading again fails', async () => {
    const { server, press, write, dialog, stable, element } = await openProduct();
    const failReading = async () => {
      await askedByNow();
      server
        .match({ method: 'GET', url: '/api/v1/products/7' })
        .forEach((request) => request.error(new ProgressEvent('error')));
      await askedByNow();
    };
    await press('Registrar salida');
    write('Cantidad', '6');
    await press('Descontar 6');
    const leave = slowExit(dialog()!);
    server
      .expectOne({ method: 'POST', url: '/api/v1/products/7/movements' })
      .flush(MOVEMENT, CREATED);
    await failReading();
    await leave();
    await failReading();

    await press('Probar de nuevo');
    await vi.waitFor(() => server.expectOne('/api/v1/products/7').flush(COLA));
    await askedByNow();

    expect(element().querySelector('dl')).toBeTruthy();
    expect(dialog()).toBeNull();
  });
});

describe('A product that could not be read', () => {
  it('reads again with one touch everything that failed', async () => {
    const routes = [{ path: 'stock/:id', component: ProductDetail }];
    const { asked, press, element, stable } = await openScreen(routes, '/stock/7');
    const reading = ['', '/movements', '/price-changes'].map((end) => `/api/v1/products/7${end}`);
    for (const url of reading) {
      (await asked(url)).flush(
        { code: 'TOO_MANY_REQUESTS' },
        { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '200' } },
      );
    }
    await stable();
    expect(element().textContent).toContain('Probá de nuevo en 4 minutos.');

    press('Probar de nuevo');
    const [product, movements, prices] = await Promise.all(reading.map((url) => asked(url)));
    product.flush(COLA);
    movements.flush(page([MOVEMENT]));
    prices.flush(page([PRICE]));
    await stable();

    expect(element().querySelectorAll('tbody tr').length).toBe(2);
  });
});

describe('A product without history', () => {
  it('shows an empty state in each list, without another heading', async () => {
    const { server, element, stable } = await openProduct();
    TestBed.inject(Router).navigateByUrl('/stock/7?movementsPage=2&pricesPage=2');
    for (const list of ['movements', 'price-changes']) {
      const request = await vi.waitFor(() =>
        server.expectOne((r) => r.url === `/api/v1/products/7/${list}`),
      );
      request.flush(page([]));
    }
    await stable();

    expect(emptyStates(element())).toEqual([
      ['Todavía no hay movimientos.', 'Acá vas a ver cada cambio de stock de este producto.', ''],
      ['Todavía no tuvo precio.', 'Acá vas a ver cada cambio de su precio de venta.', ''],
    ]);
    expect(element().querySelectorAll('section h2').length).toBe(2);
  });
});
