import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { App } from '../app';
import { allowOnly, guestOnly, signedInOnly } from './guards';
import { Role, Session, SignedInUser } from './session';
import { leaveWhenExpired } from './session-expired';

@Component({ template: 'Pantalla' })
class Screen {}

const ADDRESS = '/api/v1/session';
const NO_SESSION = { status: 401, statusText: 'Unauthorized' };
const user = (role: Role): SignedInUser => ({
  name: 'Ana',
  role,
  company: 'Kiosco Don Pepe',
  sellsToCompanies: false,
  twoFactor: false,
});

async function openWeb(address: string) {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(withInterceptors([leaveWhenExpired])),
      provideHttpClientTesting(),
      provideRouter([
        { path: '', pathMatch: 'full', component: Screen, canActivate: [guestOnly] },
        { path: 'sign-in', component: Screen, canActivate: [guestOnly] },
        {
          path: '',
          canActivate: [signedInOnly],
          children: [
            { path: 'home', component: Screen },
            { path: 'stock', component: Screen },
            { path: 'team', component: Screen, canActivate: [allowOnly('SUPERVISOR', 'ADMIN')] },
            { path: 'not-allowed', component: Screen },
          ],
        },
      ]),
    ],
  });
  const server = TestBed.inject(HttpTestingController);
  const router = TestBed.inject(Router);
  const fixture = TestBed.createComponent(App);
  const arrived = router.navigateByUrl(address);
  return { server, router, fixture, arrived, session: TestBed.inject(Session) };
}

/** The guard asks for the session after a turn of the queue. */
const question = (server: HttpTestingController) =>
  vi.waitFor(() => server.expectOne({ method: 'GET', url: ADDRESS }));

describe('the session', () => {
  it('sends a visitor to sign in, and remembers where they were going', async () => {
    const { server, router, arrived } = await openWeb('/team?page=2');

    (await question(server)).flush({ code: 'SESSION_REQUIRED' }, NO_SESSION);
    await arrived;

    expect(router.parseUrl(router.url).queryParams['returnTo']).toBe('/team?page=2');
    expect(router.url.startsWith('/sign-in')).toBe(true);
  });

  it('takes whoever is signed in from the presentation to their home', async () => {
    const { server, router, arrived } = await openWeb('/');

    (await question(server)).flush(user('OPERATOR'));
    await arrived;

    expect(router.url).toBe('/home');
  });

  it.each([
    ['OPERATOR', false],
    ['PLATFORM_ADMIN', false],
    ['SUPERVISOR', true],
    ['ADMIN', true],
  ] as const)('a %s who writes the address of the team gets in: %s', async (role, allowed) => {
    const { server, router, arrived } = await openWeb('/team');

    (await question(server)).flush(user(role));
    await arrived;

    expect(router.lastSuccessfulNavigation()?.finalUrl?.toString()).toBe(
      allowed ? '/team' : '/not-allowed',
    );
  });

  it('offers to try again without connection, and then goes where the person wanted', async () => {
    const { server, router, fixture, arrived } = await openWeb('/home');
    (await question(server)).error(new ProgressEvent('error'));
    // The navigation is still waiting, so the page never becomes stable here.
    await vi.waitFor(() => expect(fixture.nativeElement.textContent).toContain('Probar de nuevo'));
    fixture.nativeElement.querySelector('button').click();
    (await question(server)).flush(user('OPERATOR'));
    await arrived;
    await fixture.whenStable();

    expect(router.url).toBe('/home');
    expect(fixture.nativeElement.textContent).toContain('Pantalla');
  });

  it('says how long to wait when the first question is one too many', async () => {
    const { server, fixture } = await openWeb('/home');
    (await question(server)).flush(
      { code: 'TOO_MANY_REQUESTS' },
      { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '200' } },
    );

    await vi.waitFor(() =>
      expect(fixture.nativeElement.textContent).toContain('Probá de nuevo en 4 minutos.'),
    );
  });

  it('asks to sign in when the server closes the session, and keeps the place', async () => {
    const { server, router, arrived, session } = await openWeb('/team');
    (await question(server)).flush(user('ADMIN'));
    await arrived;

    session.signOut().catch(() => undefined);
    server
      .expectOne({ method: 'DELETE', url: ADDRESS })
      .flush({ code: 'SESSION_REQUIRED' }, NO_SESSION);
    await vi.waitFor(() => expect(router.url).toBe('/sign-in?returnTo=%2Fteam'));

    expect(session.expired()).toBe(true);
    expect(session.user()).toBeNull();
  });

  it('does not throw out the next person for a late answer to the previous one', async () => {
    const { server, arrived, session } = await openWeb('/team');
    (await question(server)).flush(user('ADMIN'));
    await arrived;
    session.signOut().catch(() => undefined);
    const late = server.expectOne({ method: 'DELETE', url: ADDRESS });

    const signedIn = session.signIn('beto@example.com', 'a made-up password');
    server.expectOne({ method: 'POST', url: ADDRESS }).flush({ ...user('ADMIN'), name: 'Beto' });
    await signedIn;
    late.flush({ code: 'SESSION_REQUIRED' }, NO_SESSION);

    expect(session.user()?.name).toBe('Beto');
  });

  describe('coming back to a tab', () => {
    /** Ana is working in the team, and then comes back from another tab. */
    async function comeBack() {
      const web = await openWeb('/team');
      (await question(web.server)).flush(user('ADMIN'));
      await web.arrived;
      await web.fixture.whenStable();
      window.dispatchEvent(new Event('focus'));
      return { ...web, page: web.fixture.nativeElement as HTMLElement };
    }

    it('takes away the screen of Ana when Beto signed in from another tab', async () => {
      const { server, fixture, page, session } = await comeBack();

      server
        .expectOne({ method: 'GET', url: ADDRESS })
        .flush({ ...user('OPERATOR'), name: 'Beto', company: 'Distribuidora Sur' });
      await fixture.whenStable();

      expect(page.textContent).not.toContain('Pantalla');
      expect(page.querySelector('[role=alert]')?.textContent).toContain(
        'Ahora está conectado Beto, de Distribuidora Sur.',
      );
      // A plain link loads the whole web again, so nothing of Ana stays in memory.
      expect(page.querySelector('a')?.getAttribute('href')).toBe('/home');
      expect(session.user()?.name).toBe('Ana');
    });

    it('also notices the same name in another company', async () => {
      const { server, fixture, page } = await comeBack();

      server
        .expectOne({ method: 'GET', url: ADDRESS })
        .flush({ ...user('ADMIN'), company: 'Distribuidora Sur' });
      await fixture.whenStable();

      expect(page.textContent).toContain('Ahora está conectado Ana, de Distribuidora Sur.');
    });

    it('names the administrator of the platform without a company', async () => {
      const { server, fixture, page } = await comeBack();

      server
        .expectOne({ method: 'GET', url: ADDRESS })
        .flush({ ...user('PLATFORM_ADMIN'), name: 'Pía', company: null });
      await fixture.whenStable();

      expect(page.textContent).toContain('Ahora está conectado Pía.');
    });

    it('changes nothing for the same person, not even what the screens are looking at', async () => {
      const { server, fixture, page, session } = await comeBack();
      const before = session.user();

      server.expectOne({ method: 'GET', url: ADDRESS }).flush(user('ADMIN'));
      await fixture.whenStable();

      expect(page.textContent).toContain('Pantalla');
      expect(session.user()).toBe(before);
    });

    it('learns the new role of the same person', async () => {
      const { server, fixture, page, session } = await comeBack();

      server.expectOne({ method: 'GET', url: ADDRESS }).flush(user('SUPERVISOR'));
      await fixture.whenStable();

      expect(session.user()?.role).toBe('SUPERVISOR');
      expect(page.textContent).toContain('Pantalla');
    });

    it('asks to sign in when nobody is signed in any more', async () => {
      const { server, router } = await comeBack();

      server
        .expectOne({ method: 'GET', url: ADDRESS })
        .flush({ code: 'SESSION_REQUIRED' }, NO_SESSION);

      await vi.waitFor(() => expect(router.url).toBe('/sign-in?returnTo=%2Fteam'));
    });

    it('leaves the screen as it was without connection, and asks the next time', async () => {
      const { server, fixture, page } = await comeBack();

      server.expectOne({ method: 'GET', url: ADDRESS }).error(new ProgressEvent('error'));
      await fixture.whenStable();
      expect(page.textContent).toContain('Pantalla');

      window.dispatchEvent(new Event('focus'));
      server.expectOne({ method: 'GET', url: ADDRESS });
    });

    it('still notices Beto when Ana had just changed something', async () => {
      const { server, fixture, page, session } = await comeBack();

      session.update({ twoFactor: true });
      server.expectOne({ method: 'GET', url: ADDRESS }).flush({ ...user('ADMIN'), name: 'Beto' });
      await fixture.whenStable();

      expect(page.textContent).toContain('Ahora está conectado Beto');
    });

    it('takes the keyboard to the notice', async () => {
      const { server, fixture, page } = await comeBack();
      document.body.append(page);

      server.expectOne({ method: 'GET', url: ADDRESS }).flush({ ...user('ADMIN'), name: 'Beto' });
      await fixture.whenStable();

      expect(document.activeElement).toBe(page.querySelector('h1'));
      page.remove();
    });

    it('does not blame another tab for who has just signed in here', async () => {
      const { server, fixture, page, session } = await comeBack();
      const signedIn = session.signIn('beto@example.com', 'a made-up password');
      server.expectOne({ method: 'GET', url: ADDRESS }).flush({ ...user('ADMIN'), name: 'Beto' });

      server.expectOne({ method: 'POST', url: ADDRESS }).flush({ ...user('ADMIN'), name: 'Beto' });
      await signedIn;
      await fixture.whenStable();

      expect(page.textContent).not.toContain('Ahora está conectado');
      expect(session.user()?.name).toBe('Beto');
    });

    it('does not say that the session expired to who has just signed out', async () => {
      const { server, session } = await comeBack();
      const signedOut = session.signOut();
      server
        .expectOne({ method: 'GET', url: ADDRESS })
        .flush({ code: 'SESSION_REQUIRED' }, NO_SESSION);

      server.expectOne({ method: 'DELETE', url: ADDRESS }).flush(null);
      await signedOut;

      expect(session.expired()).toBe(false);
    });

    it('asks once although the browser warns twice', async () => {
      const { server } = await comeBack();

      document.dispatchEvent(new Event('visibilitychange'));

      server.expectOne({ method: 'GET', url: ADDRESS });
    });

    it('asks when the tab is seen again, and not when it is hidden', async () => {
      const { server, fixture } = await comeBack();
      server.expectOne({ method: 'GET', url: ADDRESS }).flush(user('ADMIN'));
      await fixture.whenStable();
      const visibility = vi.spyOn(document, 'visibilityState', 'get');

      visibility.mockReturnValue('hidden');
      document.dispatchEvent(new Event('visibilitychange'));
      server.expectNone({ method: 'GET', url: ADDRESS });
      visibility.mockReturnValue('visible');
      document.dispatchEvent(new Event('visibilitychange'));
      server.expectOne({ method: 'GET', url: ADDRESS });
      visibility.mockRestore();
    });

    it('does not ask when nobody had signed in here', async () => {
      const { server, arrived } = await openWeb('/sign-in');
      (await question(server)).flush({ code: 'SESSION_REQUIRED' }, NO_SESSION);
      await arrived;

      window.dispatchEvent(new Event('focus'));

      server.expectNone({ method: 'GET', url: ADDRESS });
    });
  });
});
