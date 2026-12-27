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

  it.each([
    ['OPERATOR', '/home'],
    ['PLATFORM_ADMIN', '/home'],
  ] as const)('takes a %s from the presentation to %s', async (role, home) => {
    const { server, router, arrived } = await openWeb('/');

    (await question(server)).flush(user(role));
    await arrived;

    expect(router.url).toBe(home);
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
});
