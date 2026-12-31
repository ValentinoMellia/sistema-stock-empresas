import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { App } from '../app';
import { routes } from '../app.routes';
import { Session } from './session';
import { leaveWhenExpired } from './session-expired';

const ADDRESS = '/api/v1/session';
const ANA = { name: 'Ana', role: 'OPERATOR', company: 'Kiosco Don Pepe', sellsToCompanies: false };
const PLATFORM = {
  name: 'Sol',
  role: 'PLATFORM_ADMIN',
  company: null,
  sellsToCompanies: false,
};

/** Opens the real addresses of the web. Without a person, the server says there is no session. */
async function openWeb(address: string, person: object | null) {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(withInterceptors([leaveWhenExpired])),
      provideHttpClientTesting(),
      provideRouter(routes, withComponentInputBinding()),
    ],
  });
  const server = TestBed.inject(HttpTestingController);
  const router = TestBed.inject(Router);
  // Asked here and not at the end: a test that does not wait would ask it to the next one.
  const session = TestBed.inject(Session);
  const fixture = TestBed.createComponent(App);
  const arrived = router.navigateByUrl(address);
  const question = await vi.waitFor(() => server.expectOne(ADDRESS));
  if (person) {
    question.flush(person);
  } else {
    question.flush({ code: 'SESSION_REQUIRED' }, { status: 401, statusText: 'Unauthorized' });
  }
  await arrived;
  await fixture.whenStable();
  const element: HTMLElement = fixture.nativeElement;
  const signOut = () =>
    [...element.querySelectorAll('button')].find((b) => b.textContent?.includes('Salir'))!;
  return { server, router, fixture, element, signOut, session };
}

describe('the frame of a signed in person', () => {
  it.each(['/home', '/stock/new', '/shipments/57/note', '/not-allowed', '/platform'])(
    'is closed to visitors in %s',
    async (address) => {
      const { router, element } = await openWeb(address, null);

      expect(router.url.startsWith('/sign-in')).toBe(true);
      expect(element.querySelector('app-layout')).toBeNull();
    },
  );

  it.each([
    ['/', ANA, '/home'],
    ['/sign-in', ANA, '/home'],
    ['/', PLATFORM, '/platform/companies'],
    ['/sign-in', PLATFORM, '/platform/companies'],
    ['/home', PLATFORM, '/platform/companies'],
    ['/platform', PLATFORM, '/platform/companies'],
  ])('opens instead of %s for %o the place %s', async (address, person, start) => {
    openWeb(address, person);

    const router = TestBed.inject(Router);
    await vi.waitFor(() => expect(router.url).toBe(start));
    await vi.waitFor(() => expect(document.querySelector('app-layout')).not.toBeNull());
  });

  it('opens the note of a shipment by its address', async () => {
    const opening = openWeb('/shipments/57/note', ANA);
    const server = TestBed.inject(HttpTestingController);
    const note = await vi.waitFor(() => server.expectOne('/api/v1/shipments/57'));
    note.flush(null, { status: 404, statusText: 'Not Found' });

    expect((await opening).element.querySelector('app-delivery-note')).not.toBeNull();
  });

  it('does not open the note of a shipment to the platform', async () => {
    const { element } = await openWeb('/shipments/57/note', PLATFORM);

    expect(element.querySelector('app-delivery-note')).toBeNull();
    expect(element.textContent).toContain('Tu rol no permite hacer esto');
  });

  it('shows the presentation to a visitor', async () => {
    const { router, element } = await openWeb('/', null);

    expect(router.url).toBe('/');
    expect(element.querySelector('h1')?.textContent).toContain('mirando el mismo pedido');
  });

  it.each([
    [ANA, ['Kiosco Don Pepe', 'Ana', 'Operador']],
    [PLATFORM, ['Pedidos y stock', 'Sol', 'Administrador de la plataforma']],
  ])('says who is using it', async (person, texts) => {
    const { element } = await openWeb('/not-allowed', person);

    const side = element.querySelector('.side')?.textContent;
    texts.forEach((text) => expect(side).toContain(text));
  });

  it.each([
    ['OPERATOR', ['Inicio', 'Stock', 'Pedidos', 'Envíos', 'Empresas', 'Novedades', 'Más']],
    [
      'SUPERVISOR',
      ['Inicio', 'Stock', 'Pedidos', 'Envíos', 'Empresas', 'Novedades', 'Actividad', 'Más'],
    ],
    [
      'ADMIN',
      [
        'Inicio',
        'Stock',
        'Pedidos',
        'Envíos',
        'Empresas',
        'Novedades',
        'Actividad',
        'Mi empresa',
        'Más',
      ],
    ],
    ['PLATFORM_ADMIN', ['Empresas']],
  ])('shows a %s only the places of their role: %s', async (role, places) => {
    const { element } = await openWeb('/not-allowed', { ...ANA, role });

    const shown = [...element.querySelectorAll('.side nav a')].map((a) => a.textContent?.trim());
    expect(shown).toEqual(places);
  });

  it('keeps in "Más" the places that do not fit in a phone', async () => {
    const { element } = await openWeb('/more', ANA);

    const links = [...element.querySelectorAll('main a')].map((a) => a.textContent?.trim());
    expect(links).toEqual(['Empresas', 'Novedades', 'Mi cuenta']);
  });

  it.each(['OPERATOR', 'SUPERVISOR', 'PLATFORM_ADMIN'])(
    'does not open the team to a %s',
    async (role) => {
      const { element } = await openWeb('/team', { ...ANA, role });

      expect(element.textContent).toContain('Tu rol no permite hacer esto.');
    },
  );

  it('asks to sign in to whoever deactivated themselves', async () => {
    const opening = openWeb('/team', { ...ANA, role: 'ADMIN' });
    const server = TestBed.inject(HttpTestingController);
    const list = (content: object[]) => ({
      content,
      page: { number: 0, size: 20, totalElements: content.length, totalPages: 1 },
    });
    const me = { id: 1, name: 'Ana', email: 'ana@a.example', role: 'ADMIN', active: true };
    (await vi.waitFor(() => server.expectOne((r) => r.url === '/api/v1/users'))).flush(list([me]));
    server.expectOne((r) => r.url === '/api/v1/invitations').flush(list([]));
    const { element, fixture, router } = await opening;
    const press = (text: string) => {
      [...element.querySelectorAll('button')].find((b) => b.textContent?.trim() === text)!.click();
      return fixture.whenStable();
    };
    HTMLDialogElement.prototype.showModal = function () {
      this.open = true;
    };
    HTMLDialogElement.prototype.close = function () {
      this.open = false;
      this.dispatchEvent(new Event('close'));
    };
    await press('Cambiar');
    await press('Desactivar a Ana');
    press('Desactivar');
    (await vi.waitFor(() => server.expectOne('/api/v1/users/1/deactivate'))).flush(null);
    (await vi.waitFor(() => server.expectOne(ADDRESS))).flush(
      { code: 'SESSION_REQUIRED' },
      { status: 401, statusText: 'Unauthorized' },
    );

    await vi.waitFor(() => expect(router.url.startsWith('/sign-in')).toBe(true));
  });
  it.each(['OPERATOR', 'SUPERVISOR', 'ADMIN'])(
    'does not open the platform to a %s',
    async (role) => {
      const { element } = await openWeb('/platform/companies', { ...ANA, role });

      expect(element.textContent).toContain('Tu rol no permite hacer esto.');
    },
  );

  it.each([
    ['/news/networks', 'OPERATOR'],
    ['/news/networks', 'SUPERVISOR'],
    ['/team/network', 'SUPERVISOR'],
    ['/news', 'PLATFORM_ADMIN'],
    ['/activity', 'OPERATOR'],
    ['/activity', 'PLATFORM_ADMIN'],
    ['/platform', 'ADMIN'],
  ])('does not open %s to a %s', async (address, role) => {
    const { element } = await openWeb(address, { ...ANA, role });

    expect(element.textContent).toContain('Tu rol no permite hacer esto.');
  });

  it('opens the account from the name of the person, also to the platform', async () => {
    const { element } = await openWeb('/not-allowed', PLATFORM);

    const link = [...element.querySelectorAll('.side a')].find((a) =>
      a.textContent?.includes('Sol'),
    );
    expect(link?.getAttribute('href')).toBe('/account');
  });

  it.each(['/more', '/stock', '/stock/new', '/stock/7/edit'])(
    'explains to the platform that %s is not for them',
    async (address) => {
      const { element } = await openWeb(address, PLATFORM);

      expect(element.textContent).toContain('Tu rol no permite hacer esto.');
    },
  );

  it('forgets the person when they sign out, and does it only once', async () => {
    const { server, router, fixture, element, signOut, session } = await openWeb('/more', ANA);

    signOut().click();
    fixture.detectChanges();
    signOut().click();
    server.expectOne({ method: 'DELETE', url: ADDRESS }).flush(null);

    await vi.waitFor(() => expect(router.url).toBe('/sign-in'));
    await fixture.whenStable();
    expect(session.user()).toBeNull();
    expect(element.textContent).not.toContain('Ana');
    expect(element.textContent).not.toContain('Tu sesión venció');
  });

  it('says so when it could not sign out, because the session is still open', async () => {
    const { server, router, fixture, element, signOut, session } = await openWeb('/more', ANA);

    signOut().click();
    server
      .expectOne({ method: 'DELETE', url: ADDRESS })
      .flush({ code: 'UNEXPECTED_ERROR' }, { status: 500, statusText: 'Error' });
    await vi.waitFor(() =>
      expect(element.querySelector('[role=alert]')?.textContent).toContain(
        'No pudimos completar la operación.',
      ),
    );
    await fixture.whenStable();

    expect(router.url).toBe('/more');
    expect(session.user()).not.toBeNull();
    expect(signOut().disabled).toBe(false);
  });
});
