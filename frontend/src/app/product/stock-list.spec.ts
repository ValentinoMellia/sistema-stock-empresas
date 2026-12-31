import { emptyStates } from '../../testing/screen';
import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { Location } from '@angular/common';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Session } from '../core/session';
import { StockList } from './stock-list';

@Component({ template: '' })
class Screen {}

const product = (name: string) => ({
  id: 7,
  code: 'A-03',
  name,
  barcode: null,
  stock: 300,
  reserved: 10,
  available: 290,
  price: null,
  published: false,
  version: 0,
});

const page = (names: string[], totalElements = names.length, number = 0) => ({
  content: names.map(product),
  page: { number, size: 20, totalElements, totalPages: Math.ceil(totalElements / 20) },
});

async function openList(address = '/stock', sellsToCompanies = false) {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter(
        [
          { path: 'stock', component: StockList },
          { path: 'other', component: Screen },
        ],
        withComponentInputBinding(),
      ),
    ],
  });
  const server = TestBed.inject(HttpTestingController);
  const signedIn = TestBed.inject(Session).signIn('ana@example.com', 'a made-up password');
  server
    .expectOne('/api/v1/session')
    .flush({ name: 'Ana', role: 'OPERATOR', company: 'Kiosco', sellsToCompanies });
  await signedIn;

  const harness = await RouterTestingHarness.create();
  const router = TestBed.inject(Router);
  // The real web does it when it starts: without it, going back is not heard.
  router.setUpLocationChangeListener();
  await router.navigateByUrl(address);
  harness.detectChanges();
  document.body.append(harness.fixture.nativeElement);
  const element = () => harness.routeNativeElement!;
  const asked = (): Promise<TestRequest> =>
    vi.waitFor(() => {
      harness.detectChanges();
      return server.expectOne((request) => request.url === '/api/v1/products');
    });
  const press = (text: string) =>
    [...element().querySelectorAll<HTMLElement>('a, button')]
      .find((e) => (e.getAttribute('aria-label') ?? e.textContent)?.includes(text))!
      .click();
  return { server, router, element, asked, press, stable: () => harness.fixture.whenStable() };
}

const params = (request: TestRequest) =>
  Object.fromEntries(
    request.request.params.keys().map((key) => [key, request.request.params.get(key)]),
  );

function search(element: HTMLElement, text: string) {
  const box = element.querySelector<HTMLInputElement>('input[type=search]')!;
  box.value = text;
  box.dispatchEvent(new Event('input'));
}

describe('StockList', () => {
  it('asks for what the address says', async () => {
    const { asked, element, stable } = await openList(
      '/stock?q=alfajor&show=without-stock&sort=stock,desc&page=2',
    );

    const request = await asked();
    expect(params(request)).toEqual({
      q: 'alfajor',
      withoutStock: 'true',
      sort: 'stock,desc',
      page: '1',
    });
    request.flush(page(['Alfajor triple'], 21, 1));
    await stable();

    expect(element().querySelector<HTMLInputElement>('input[type=search]')?.value).toBe('alfajor');
    expect([...element().querySelectorAll('select')].map((select) => select.value)).toEqual([
      'without-stock',
      'stock,desc',
    ]);
    expect(element().textContent).toContain('21 a 21 de 21');
  });

  it('ignores what does not exist in the address', async () => {
    const { asked } = await openList('/stock?show=anything&sort=secret,asc&page=-3');

    const request = await asked();
    expect(params(request)).toEqual({ sort: 'name,asc', page: '0' });
    request.flush(page([]));
  });

  it('writes the search in the address and goes back to the first page', async () => {
    const { asked, element, router, stable } = await openList('/stock?page=2');
    (await asked()).flush(page(['Alfajor triple'], 21, 1));
    await stable();

    search(element(), 'gaseosa');
    await vi.waitFor(() => expect(router.url).toBe('/stock?q=gaseosa'));

    const request = await asked();
    expect(params(request)).toEqual({ q: 'gaseosa', sort: 'name,asc', page: '0' });
    request.flush(page([]));
  });

  it('does not let an old search that arrives late replace the new one', async () => {
    const { asked, element, router, stable } = await openList('/stock?q=al');
    const old = await asked();

    await router.navigateByUrl('/stock?q=gaseosa');
    const recent = await asked();
    recent.flush(page(['Gaseosa cola']));
    if (!old.cancelled) {
      old.flush(page(['Alfajor triple']));
    }
    await stable();

    expect(element().querySelector('table')?.textContent).toContain('Gaseosa cola');
    expect(element().querySelector('table')?.textContent).not.toContain('Alfajor triple');
  });

  it.each([
    ['/stock', 'Todavía no tenés productos', 'Agregá el primero'],
    ['/stock?q=xyz', 'No encontramos nada con esos filtros', 'Limpiar filtros'],
  ])('explains an empty list in %s', async (address, heading, wayOut) => {
    const { asked, element, stable } = await openList(address);

    (await asked()).flush(page([]));
    await stable();

    expect(element().textContent).toContain(heading);
    expect(element().textContent).toContain(wayOut);
    expect(element().querySelector('[role=status]')?.textContent).toContain(heading);
    expect(element().querySelector('table')).toBeNull();
  });

  it.each([true, false])('shows what is reserved only if the company sells: %s', async (sells) => {
    const { asked, element, stable } = await openList('/stock', sells);

    (await asked()).flush(page(['Gaseosa cola']));
    await stable();

    expect(element().querySelector('thead')?.textContent?.includes('Reservado')).toBe(sells);
    expect(element().querySelector('thead')?.textContent?.includes('Disponible')).toBe(sells);
  });

  it('keeps the space just typed when the search reaches the address', async () => {
    const { asked, element, router, stable } = await openList();
    (await asked()).flush(page(['Gaseosa cola']));
    await stable();

    search(element(), 'coca ');
    await vi.waitFor(() => expect(router.url).toBe('/stock?q=coca'));
    (await asked()).flush(page([]));
    await stable();

    expect(element().querySelector<HTMLInputElement>('input[type=search]')?.value).toBe('coca ');
  });

  it('searches without the hidden characters that the server refuses', async () => {
    const { asked, element, router, stable } = await openList('/stock?q=%20');
    const all = await asked();
    expect(all.request.params.has('q')).toBe(false);
    all.flush(page(['Gaseosa cola']));
    await stable();

    const box = element().querySelector<HTMLInputElement>('input[type=search]')!;
    box.value = 'co\u200dla';
    box.dispatchEvent(new Event('input'));
    expect((await asked()).request.params.get('q')).toBe('cola');
    expect(router.url).toBe('/stock?q=cola');
  });

  it('forgets what was being typed when the filters are cleared', async () => {
    const { asked, element, router, press, stable } = await openList('/stock?q=xyz');
    (await asked()).flush(page([]));
    await stable();

    search(element(), 'xyzz');
    press('Limpiar filtros');
    (await asked()).flush(page(['Gaseosa cola']));
    await stable();
    await new Promise((resolve) => setTimeout(resolve, 350));

    expect(router.url).toBe('/stock');
    expect(element().querySelector<HTMLInputElement>('input[type=search]')?.value).toBe('');
  });

  it('does not say the stock is empty while it clears the filters', async () => {
    const { asked, element, press, stable } = await openList('/stock?q=xyz');
    (await asked()).flush(page([]));
    await stable();

    press('Limpiar filtros');
    const request = await asked();

    expect(element().textContent).not.toContain('Todavía no tenés productos');
    request.flush(page(['Gaseosa cola']));
  });

  it('goes through the pages, and going back returns to the previous one', async () => {
    const { asked, element, router, press, stable } = await openList('/stock?q=gaseosa');
    (await asked()).flush(page(['Gaseosa cola'], 45));
    await stable();
    expect(element().textContent).toContain('1 a 20 de 45');

    press('Página siguiente');
    let request = await asked();
    expect(params(request)).toEqual({ q: 'gaseosa', sort: 'name,asc', page: '1' });
    request.flush(page(['Gaseosa lima'], 45, 1));
    await stable();
    expect(router.url).toBe('/stock?q=gaseosa&page=2');
    expect(element().textContent).toContain('21 a 40 de 45');

    press('Página siguiente');
    (await asked()).flush(page(['Gaseosa uva'], 45, 2));
    await stable();
    expect(element().textContent).toContain('41 a 45 de 45');
    expect(element().querySelector('[aria-label="Página siguiente"]')).toBeNull();
    // Its link is gone: the focus stays in the pages instead of getting lost.
    expect(element().querySelector('app-pager')?.contains(document.activeElement)).toBe(true);

    TestBed.inject(Location).back();
    request = await asked();
    expect(params(request)).toEqual({ q: 'gaseosa', sort: 'name,asc', page: '1' });
    request.flush(page(['Gaseosa lima'], 45, 1));
    await stable();

    press('Página anterior');
    request = await asked();
    expect(params(request)['page']).toBe('0');
    request.flush(page(['Gaseosa cola'], 45));
  });

  it.each([
    [0, 'without-stock', { withoutStock: 'true', sort: 'name,asc', page: '0' }],
    [1, 'stock,desc', { sort: 'stock,desc', page: '0' }],
  ])('goes back to the first page when list %s changes to %s', async (index, value, sent) => {
    const { asked, element, stable } = await openList('/stock?page=2');
    (await asked()).flush(page(['Alfajor triple'], 21, 1));
    await stable();

    const select = element().querySelectorAll('select')[index];
    select.value = value;
    select.dispatchEvent(new Event('change'));

    const request = await asked();
    expect(params(request)).toEqual(sent);
    request.flush(page([]));
  });

  it('says once what was saved, not again when going back', async () => {
    const { asked, element, router, stable } = await openList('/other');
    router.navigateByUrl('/stock', { info: { notice: '«Turrón» quedó guardado.' } });
    (await asked()).flush(page(['Turrón']));
    await stable();
    expect(element().textContent).toContain('«Turrón» quedó guardado.');

    await router.navigateByUrl('/other');
    TestBed.inject(Location).back();
    (await asked()).flush(page(['Turrón']));
    await stable();

    expect(element().textContent).not.toContain('quedó guardado');
  });

  it('lets the person try again after a failure', async () => {
    const { asked, element, stable } = await openList();
    (await asked()).flush({ code: 'UNEXPECTED_ERROR' }, { status: 500, statusText: 'Error' });
    await stable();

    const retry = [...element().querySelectorAll('button')].find((button) =>
      button.textContent?.includes('Probar de nuevo'),
    );
    retry?.click();
    (await asked()).flush(page(['Gaseosa cola']));
    await stable();

    expect(element().querySelector('table')?.textContent).toContain('Gaseosa cola');
  });

  it('says how long to wait when there were too many requests', async () => {
    const { asked, element, stable } = await openList();
    (await asked()).flush(
      { code: 'TOO_MANY_REQUESTS' },
      { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '200' } },
    );
    await stable();

    expect(element().textContent).toContain('Probá de nuevo en 4 minutos.');
  });

  it('shows a seller the price and what is published, and filters by it', async () => {
    const { asked, element, stable } = await openList('/stock?show=published', true);
    const request = await asked();
    expect(params(request)['published']).toBe('true');
    expect(params(request)['withoutStock']).toBeUndefined();
    request.flush({
      ...page(['Alfajor']),
      content: [{ ...product('Alfajor'), price: 800, published: true }],
    });
    await stable();

    expect(element().querySelector('tbody')?.textContent).toContain('$\u00a0800');
    expect(element().querySelector('tbody')?.textContent).toContain('Publicado');
  });
});

describe('A stock list with nothing', () => {
  it.each([
    [
      '/stock',
      'Todavía no tenés productos',
      'Agregá el primero, o se cargan solos cuando recibas un envío.',
      '',
    ],
    ['/stock?q=xyz', 'No encontramos nada con esos filtros', '', 'Limpiar filtros'],
  ])('shows the empty state in %s', async (address, heading, explanation, action) => {
    const { asked, element, stable } = await openList(address);

    (await asked()).flush(page([]));
    await stable();

    expect(emptyStates(element())).toEqual([[heading, explanation, action]]);
  });
});
