import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Session } from '../core/session';
import { StockList } from './stock-list';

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
      provideRouter([{ path: 'stock', component: StockList }], withComponentInputBinding()),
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
  await router.navigateByUrl(address);
  harness.detectChanges();
  const element = () => harness.routeNativeElement!;
  const asked = (): Promise<TestRequest> =>
    vi.waitFor(() => {
      harness.detectChanges();
      return server.expectOne((request) => request.url === '/api/v1/products');
    });
  return { server, router, element, asked, stable: () => harness.fixture.whenStable() };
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
  it('asks for what the address says, so going back keeps the filters', async () => {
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
    expect(element().querySelector('table')).toBeNull();
  });

  it.each([true, false])('shows what is reserved only if the company sells: %s', async (sells) => {
    const { asked, element, stable } = await openList('/stock', sells);

    (await asked()).flush(page(['Gaseosa cola']));
    await stable();

    expect(element().querySelector('thead')?.textContent?.includes('Reservado')).toBe(sells);
    expect(element().querySelector('thead')?.textContent?.includes('Disponible')).toBe(sells);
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
});
