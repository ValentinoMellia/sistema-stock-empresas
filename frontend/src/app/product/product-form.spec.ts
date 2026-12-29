import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { ProductForm } from './product-form';
import { Product } from './product.model';

@Component({ template: '' })
class Screen {}

const BARCODE = '7791234500062';
const ALFAJOR: Product = {
  id: 7,
  code: 'A-03',
  name: 'Alfajor triple',
  barcode: BARCODE,
  stock: 20,
  reserved: 0,
  available: 20,
  price: null,
  published: false,
  version: 4,
};

async function openForm(address: string) {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter(
        [
          { path: 'stock/new', component: ProductForm },
          { path: 'stock/:id/edit', component: ProductForm },
          { path: '**', component: Screen },
        ],
        withComponentInputBinding(),
      ),
    ],
  });
  const harness = await RouterTestingHarness.create();
  document.body.append(harness.fixture.nativeElement);
  // It stays unstable until the product arrives, so nobody waits for it here.
  await TestBed.inject(Router).navigateByUrl(address);
  harness.detectChanges();
  const element = () => harness.routeNativeElement!;
  const box = (label: string) => {
    const tag = [...element().querySelectorAll('label')].find((l) =>
      l.textContent?.startsWith(label),
    );
    return element().querySelector<HTMLInputElement>(`#${tag?.htmlFor}`)!;
  };
  return {
    element,
    box,
    server: TestBed.inject(HttpTestingController),
    router: TestBed.inject(Router),
    stable: () => harness.fixture.whenStable(),
    write: (label: string, text: string) => {
      box(label).value = text;
      box(label).dispatchEvent(new Event('input'));
      box(label).dispatchEvent(new Event('blur'));
    },
    press: (text: string) =>
      [...element().querySelectorAll('button')].find((b) => b.textContent?.includes(text))!.click(),
  };
}

async function openEdit(product = ALFAJOR) {
  const form = await openForm('/stock/7/edit');
  form.server.expectOne('/api/v1/products/7').flush(product);
  await form.stable();
  return form;
}

const CONFLICT = { status: 409, statusText: 'Conflict' };

describe('ProductForm', () => {
  it('creates a product and goes back to the stock', async () => {
    const { server, router, write, press } = await openForm('/stock/new');
    write('Tu código', ' 041 ');
    write('Nombre', 'Turrón 25 g');
    write('Código de barras', BARCODE);
    write('Código de barras', ` ${BARCODE} `);
    write('Stock inicial', '12');
    write('Precio de venta', '250,50');
    press('Guardar producto');

    const request = server.expectOne({ method: 'POST', url: '/api/v1/products' });
    expect(request.request.body).toEqual({
      code: ' 041 ',
      name: 'Turrón 25 g',
      barcode: BARCODE,
      initialStock: 12,
      price: 250.5,
    });
    request.flush({ ...ALFAJOR, name: 'Turrón 25 g' }, { status: 201, statusText: 'Created' });

    await vi.waitFor(() => expect(router.url).toBe('/stock'));
    expect(router.lastSuccessfulNavigation()?.extras.info).toEqual({
      notice: '«Turrón 25 g» quedó guardado.',
    });
  });

  it('does not call the barcode optional', async () => {
    const { box } = await openForm('/stock/new');

    expect(box('Código de barras').labels?.[0].textContent?.trim()).toBe('Código de barras');
  });

  it('turns off the button while it saves', async () => {
    const { element, server, write, press, stable } = await openForm('/stock/new');
    write('Tu código', '041');
    write('Nombre', 'Turrón 25 g');
    write('Código de barras', BARCODE);
    press('Guardar producto');
    await vi.waitFor(() =>
      expect(element().querySelector<HTMLButtonElement>('[type=submit]')?.disabled).toBe(true),
    );
    press('Guardar producto');

    server.expectOne('/api/v1/products').flush(ALFAJOR);
    await stable();
  });

  it.each([
    [BARCODE, ''],
    ['7791234500063', 'El último número no coincide. Revisalo en el envase.'],
    ['123', 'Tiene que tener 8, 12, 13 o 14 números.'],
    ['', 'Falta el código de barras'],
    ['   ', 'Falta el código de barras'],
  ])('checks the barcode %s before sending it', async (barcode, message) => {
    const { box, write, stable } = await openForm('/stock/new');

    write('Código de barras', barcode);
    await stable();

    expect(box('Código de barras').getAttribute('aria-invalid')).toBe(message ? 'true' : null);
    expect(box('Código de barras').closest('app-field')?.textContent).toContain(message);
  });

  it.each(['', '   '])('does not create a product with the barcode "%s"', async (barcode) => {
    const { box, server, write, press, stable } = await openForm('/stock/new');
    write('Tu código', '041');
    write('Nombre', 'Turrón 25 g');
    write('Código de barras', barcode);
    press('Guardar producto');
    await stable();

    expect(box('Código de barras').closest('app-field')?.textContent).toContain(
      'Falta el código de barras',
    );
    expect(document.activeElement).toBe(box('Código de barras'));
    server.expectNone('/api/v1/products');
  });

  it('asks for the barcode of an old product before saving any change', async () => {
    const { box, server, router, write, press, stable } = await openEdit({
      ...ALFAJOR,
      barcode: null,
    });
    write('Nombre', 'Alfajor triple 70 g');
    press('Guardar producto');
    await stable();

    expect(box('Código de barras').closest('app-field')?.textContent).toContain(
      'Falta el código de barras',
    );
    server.expectNone('/api/v1/products/7');

    write('Código de barras', BARCODE);
    press('Guardar producto');
    const request = server.expectOne({ method: 'PUT', url: '/api/v1/products/7' });
    expect(request.request.body).toEqual({
      code: 'A-03',
      name: 'Alfajor triple 70 g',
      barcode: BARCODE,
      version: 4,
    });
    request.flush(ALFAJOR);
    await vi.waitFor(() => expect(router.url).toBe('/stock/7'));
  });

  it.each(['-1', '1,5', '2000000', 'diez'])('does not accept %s as stock', async (stock) => {
    const { box, server, write, press, stable } = await openForm('/stock/new');
    write('Tu código', '041');
    write('Nombre', 'Turrón 25 g');
    write('Código de barras', BARCODE);
    write('Stock inicial', stock);
    press('Guardar producto');
    await stable();

    expect(box('Stock inicial').getAttribute('aria-invalid')).toBe('true');
    server.expectNone('/api/v1/products');
  });

  it.each([
    ['CODE_TAKEN', 'Tu código', 'Ya tenés un producto con ese código.'],
    ['BARCODE_TAKEN', 'Código de barras', 'Ya tenés un producto con ese código de barras.'],
  ])('shows %s next to its field, and goes there', async (code, label, message) => {
    const { box, server, write, press, stable } = await openForm('/stock/new');
    write('Tu código', '041');
    write('Nombre', 'Turrón 25 g');
    write('Código de barras', BARCODE);
    press('Guardar producto');
    server.expectOne('/api/v1/products').flush({ code }, CONFLICT);

    await vi.waitFor(() => expect(document.activeElement).toBe(box(label)));
    await stable();
    expect(box(label).closest('app-field')?.textContent).toContain(message);
  });

  it('shows the errors of the server next to each field', async () => {
    const { box, server, write, press, stable } = await openForm('/stock/new');
    write('Tu código', '041');
    write('Nombre', 'Turrón');
    write('Código de barras', BARCODE);
    press('Guardar producto');
    server.expectOne('/api/v1/products').flush(
      {
        code: 'VALIDATION_ERROR',
        errors: [{ field: 'name', message: 'Tiene un carácter que no se puede usar' }],
      },
      { status: 400, statusText: 'Bad Request' },
    );

    await vi.waitFor(() => expect(document.activeElement).toBe(box('Nombre')));
    await stable();
    expect(box('Nombre').closest('app-field')?.textContent).toContain(
      'Tiene un carácter que no se puede usar',
    );
  });

  it('shows the barcode error of the server next to its field', async () => {
    const { box, server, write, press, stable } = await openForm('/stock/new');
    write('Tu código', '041');
    write('Nombre', 'Turrón 25 g');
    write('Código de barras', BARCODE);
    press('Guardar producto');
    server.expectOne('/api/v1/products').flush(
      {
        code: 'VALIDATION_ERROR',
        errors: [{ field: 'barcode', message: 'Falta el código de barras' }],
      },
      { status: 400, statusText: 'Bad Request' },
    );

    await vi.waitFor(() => expect(document.activeElement).toBe(box('Código de barras')));
    await stable();
    expect(box('Código de barras').closest('app-field')?.textContent).toContain(
      'Falta el código de barras',
    );
  });

  it('keeps what was typed when someone else saved first, and shows how it is now', async () => {
    const { element, box, server, router, write, press, stable } = await openEdit();
    write('Nombre', 'Alfajor triple 70 g');
    press('Guardar producto');
    server
      .expectOne({ method: 'PUT', url: '/api/v1/products/7' })
      .flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    await vi.waitFor(() =>
      server
        .expectOne({ method: 'GET', url: '/api/v1/products/7' })
        .flush({ ...ALFAJOR, name: 'Alfajor negro', version: 5 }),
    );
    await stable();

    expect(element().querySelector('[role=alert]')?.textContent).toContain('Alfajor negro');
    expect(box('Nombre').value).toBe('Alfajor triple 70 g');
    expect(document.activeElement?.textContent).toContain('Alfajor negro');

    // The second click of a double one: nobody chose to replace anything yet.
    press('Guardar producto');
    await stable();
    server.expectNone('/api/v1/products/7');

    press('Guardar lo mío');
    const second = server.expectOne({ method: 'PUT', url: '/api/v1/products/7' });
    expect(second.request.body).toEqual({
      code: 'A-03',
      name: 'Alfajor triple 70 g',
      barcode: BARCODE,
      version: 5,
    });
    second.flush(ALFAJOR);
    await vi.waitFor(() => expect(router.url).toBe('/stock/7'));
  });

  it('can take the data of the other person after a conflict', async () => {
    const { element, box, server, write, press, stable } = await openEdit();
    write('Nombre', 'Alfajor triple 70 g');
    press('Guardar producto');
    server
      .expectOne({ method: 'PUT', url: '/api/v1/products/7' })
      .flush({ code: 'VERSION_CONFLICT' }, CONFLICT);
    await vi.waitFor(() =>
      server
        .expectOne({ method: 'GET', url: '/api/v1/products/7' })
        .flush({ ...ALFAJOR, name: 'Alfajor negro', version: 5 }),
    );
    await stable();

    press('Usar esos datos');
    await stable();

    expect(box('Nombre').value).toBe('Alfajor negro');
    expect(element().querySelector('[role=alert]')).toBeNull();
    expect(document.activeElement).toBe(box('Tu código'));
  });

  it('does not offer the stock when editing: it changes with its movements', async () => {
    const { element } = await openEdit();

    expect(element().textContent).not.toContain('Stock inicial');
  });

  it("explains a product of another company as one that doesn't exist", async () => {
    const { element, server, stable } = await openForm('/stock/7/edit');
    server
      .expectOne('/api/v1/products/7')
      .flush({ code: 'NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
    await stable();

    expect(element().textContent).toContain('No encontramos lo que buscás.');
    expect(element().querySelector('form')).toBeNull();
  });
});
