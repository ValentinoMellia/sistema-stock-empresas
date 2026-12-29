import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Location } from '@angular/common';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Session } from '../core/session';
import { leaveWhenExpired } from '../core/session-expired';
import { EnterCode } from './enter-code';
import { Invitation } from './invitation';
import { Register } from './register';
import { SignIn } from './sign-in';

@Component({ template: '' })
class Screen {}

const PASSWORD = 'a made-up password';
const ANA = { name: 'Ana', role: 'ADMIN', company: 'Kiosco', sellsToCompanies: false };
const UNAUTHORIZED = { status: 401, statusText: 'Unauthorized' };
const NOTHING = { status: 204, statusText: 'No Content' };

async function open(address: string, info?: unknown) {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(withInterceptors([leaveWhenExpired])),
      provideHttpClientTesting(),
      provideRouter(
        [
          { path: 'register', component: Register },
          { path: 'confirm-email', component: EnterCode, data: { purpose: 'email' } },
          { path: 'sign-in/code', component: EnterCode, data: { purpose: 'two-factor' } },
          { path: 'sign-in', component: SignIn },
          { path: 'invitation', component: Invitation },
          { path: '**', component: Screen },
        ],
        withComponentInputBinding(),
      ),
    ],
  });
  const harness = await RouterTestingHarness.create();
  document.body.append(harness.fixture.nativeElement);
  const router = TestBed.inject(Router);
  await router.navigateByUrl(address, { info });
  harness.detectChanges();
  const element = () => harness.routeNativeElement!;
  const labels = () => [...element().querySelectorAll('label')].map((l) => l.textContent?.trim());
  const box = (label: string) => {
    const tag = [...element().querySelectorAll('label')].find((l) =>
      l.textContent?.trim().startsWith(label),
    );
    return element().querySelector<HTMLInputElement>(`#${tag?.htmlFor}`)!;
  };
  return {
    element,
    labels,
    box,
    router,
    server: TestBed.inject(HttpTestingController),
    session: TestBed.inject(Session),
    stable: () => harness.fixture.whenStable(),
    detectChanges: () => harness.detectChanges(),
    write: (label: string, text: string) => {
      box(label).value = text;
      box(label).dispatchEvent(new Event('input'));
      box(label).dispatchEvent(new Event('blur'));
    },
    press: (text: string) =>
      [...element().querySelectorAll('button')].find((b) => b.textContent?.includes(text))!.click(),
    errorOf: (label: string) => box(label).closest('app-field')?.querySelector('.error'),
  };
}

type Screen_ = Awaited<ReturnType<typeof open>>;

function fillRegistration({ write, element }: Screen_, cuit = '20-12345678-6') {
  write('Nombre', 'Kiosco Don Pepe');
  write('CUIT', cuit);
  const retailer = element().querySelector<HTMLInputElement>('input[value=RETAILER]')!;
  retailer.click();
  write('Nombre y apellido', 'Pepe García');
  write('Teléfono', '351 555-0134');
  write('Mail', 'pepe@example.com');
  write('Contraseña', PASSWORD);
}

describe('Register', () => {
  it('sends the company and the person, and asks for the code', async () => {
    const screen = await open('/register');
    fillRegistration(screen);
    screen.press('Crear mi cuenta');

    const request = screen.server.expectOne({ method: 'POST', url: '/api/v1/registrations' });
    expect(request.request.body).toEqual({
      company: { name: 'Kiosco Don Pepe', cuit: '20123456786', type: 'RETAILER' },
      person: {
        name: 'Pepe García',
        email: 'pepe@example.com',
        phone: '3515550134',
        password: PASSWORD,
      },
    });
    request.flush(null, { status: 202, statusText: 'Accepted' });

    await vi.waitFor(() => expect(screen.router.url).toBe('/confirm-email'));
    await screen.stable();
    expect(screen.element().textContent).toContain('pepe@example.com');
    // It was just written: nobody has to repeat it.
    expect(screen.labels()).toEqual(['Código de 6 números']);
  });

  it.each([
    ['CUIT', '20-12345678-5', 'El último número no coincide.'],
    ['CUIT', '123', 'Tiene que tener 11 números.'],
    ['Teléfono', '123', 'Tiene que tener de 8 a 20 números.'],
    ['Contraseña', 'short', 'Tiene que tener 12 caracteres o más.'],
    ['Contraseña', 'ñ'.repeat(37), 'Es demasiado larga.'],
    ['Mail', 'pepe', 'Tiene que ser como nombre@empresa.com.'],
  ])('explains what is wrong in %s: %s', async (label, text, message) => {
    const screen = await open('/register');
    fillRegistration(screen);
    screen.write(label, text);
    screen.press('Crear mi cuenta');
    await screen.stable();

    expect(screen.errorOf(label)?.textContent).toContain(message);
    screen.server.expectNone('/api/v1/registrations');
  });

  it('asks what the company does', async () => {
    const screen = await open('/register');
    screen.press('Crear mi cuenta');
    await screen.stable();

    const group = screen.element().querySelector('fieldset');
    expect(group?.textContent).toContain('Elegí una opción.');
    expect(group?.getAttribute('aria-describedby')).toBeTruthy();
  });

  it.each([
    [409, { code: 'CUIT_TAKEN' }, 'CUIT', 'Ya hay una empresa registrada con ese CUIT.'],
    [
      400,
      { code: 'VALIDATION_ERROR', errors: [{ field: 'person.phone', message: 'No es válido' }] },
      'Teléfono',
      'No es válido',
    ],
  ])('shows a %s of the server next to its field', async (status, body, label, message) => {
    const screen = await open('/register');
    fillRegistration(screen);
    screen.press('Crear mi cuenta');
    screen.server.expectOne('/api/v1/registrations').flush(body, { status, statusText: 'Error' });

    await vi.waitFor(() => expect(document.activeElement).toBe(screen.box(label)));
    await screen.stable();
    expect(screen.errorOf(label)?.textContent).toContain(message);
  });

  it('goes on when the account exists but its mail could not leave', async () => {
    const screen = await open('/register');
    fillRegistration(screen);
    screen.press('Crear mi cuenta');
    screen.server
      .expectOne('/api/v1/registrations')
      .flush({ code: 'MAIL_UNAVAILABLE' }, { status: 503, statusText: 'Unavailable' });

    await vi.waitFor(() => expect(screen.router.url).toBe('/confirm-email'));
    await screen.stable();
    expect(screen.element().querySelector('[role=alert]')?.textContent).toContain('Pedí otro');
    expect(screen.element().textContent).not.toContain('Lo mandamos a');
  });
});

describe('EnterCode to confirm the mail', () => {
  const account = { email: 'pepe@example.com', password: PASSWORD };

  it('confirms and leaves the person inside', async () => {
    const { server, router, session, write, press } = await open('/confirm-email', account);
    write('Código', '482 017');
    press('Confirmar');

    const request = server.expectOne({ method: 'POST', url: '/api/v1/email-confirmations' });
    expect(request.request.body).toEqual({ ...account, code: '482017' });
    request.flush(null, NOTHING);
    await vi.waitFor(() => server.expectOne({ method: 'POST', url: '/api/v1/session' }).flush(ANA));

    await vi.waitFor(() => expect(router.url).toBe('/'));
    expect(session.user()?.name).toBe('Ana');
  });

  it('asks for the mail and the password when it does not know them', async () => {
    const { server, labels, write, press } = await open('/confirm-email');
    expect(labels()).toEqual(['Mail', 'Contraseña', 'Código de 6 números']);

    write('Mail', account.email);
    write('Contraseña', PASSWORD);
    write('Código', '482017');
    press('Confirmar');

    expect(server.expectOne('/api/v1/email-confirmations').request.body).toEqual({
      ...account,
      code: '482017',
    });
  });

  it('says that the code is wrong, and stays', async () => {
    const { element, server, router, write, press, stable } = await open('/confirm-email', account);
    write('Código', '111111');
    press('Confirmar');
    server.expectOne('/api/v1/email-confirmations').flush({ code: 'INVALID_CODE' }, UNAUTHORIZED);
    await vi.waitFor(() =>
      expect(element().querySelector('[role=alert]')?.textContent).toContain('no coincide'),
    );
    await stable();

    expect(router.url).toBe('/confirm-email');
  });

  it('does not blame the code when only signing in failed', async () => {
    const { element, server, write, press, stable } = await open('/confirm-email', account);
    write('Código', '482017');
    press('Confirmar');
    server.expectOne('/api/v1/email-confirmations').flush(null, NOTHING);
    await vi.waitFor(() =>
      server
        .expectOne({ method: 'POST', url: '/api/v1/session' })
        .flush({ code: 'TOO_MANY_REQUESTS' }, { status: 429, statusText: 'Error' }),
    );
    await vi.waitFor(() => expect(element().textContent).toContain('Tu mail ya está confirmado.'));
    expect(element().querySelector('form')).toBeNull();
  });

  it('says that the password can be the wrong one, if it was just written', async () => {
    const { element, server, write, press, stable } = await open('/confirm-email');
    write('Mail', account.email);
    write('Contraseña', PASSWORD);
    write('Código', '482017');
    press('Confirmar');
    server.expectOne('/api/v1/email-confirmations').flush({ code: 'INVALID_CODE' }, UNAUTHORIZED);

    await vi.waitFor(() =>
      expect(element().querySelector('[role=alert]')?.textContent).toContain('contraseña'),
    );
    await stable();
  });

  it('shows the errors of the server next to the field', async () => {
    const { server, write, press, errorOf, stable } = await open('/confirm-email', account);
    write('Código', '482017');
    press('Confirmar');
    server
      .expectOne('/api/v1/email-confirmations')
      .flush(
        { code: 'VALIDATION_ERROR', errors: [{ field: 'code', message: 'No es válido' }] },
        { status: 400, statusText: 'Bad Request' },
      );
    await vi.waitFor(() => expect(errorOf('Código')?.textContent).toContain('No es válido'));
    await stable();
  });

  it('sends another code', async () => {
    const { element, server, press, stable } = await open('/confirm-email', account);
    press('Pedir otro código');

    const request = server.expectOne({ method: 'POST', url: '/api/v1/email-confirmations/resend' });
    expect(request.request.body).toEqual({ email: account.email });
    request.flush(null, { status: 202, statusText: 'Accepted' });
    await vi.waitFor(() =>
      expect(element().querySelector('[role=status]')?.textContent).toContain(
        'Si tu cuenta está esperando confirmación, te mandamos otro código y el anterior deja de servir.',
      ),
    );
    await stable();
  });

  async function refuseResend(status: number, code: string, headers: Record<string, string> = {}) {
    const screen = await open('/confirm-email', account);
    screen.write('Código', '482017');
    screen.press('Pedir otro código');
    screen.server
      .expectOne('/api/v1/email-confirmations/resend')
      .flush({ code }, { status, statusText: 'Error', headers });
    await vi.waitFor(() => expect(screen.element().querySelector('[role=alert]')).not.toBeNull());
    await screen.stable();
    return screen;
  }

  it.each([
    ['1', 'Podés pedir otro código en 1 minuto.'],
    ['60', 'Podés pedir otro código en 1 minuto.'],
    ['61', 'Podés pedir otro código en 2 minutos.'],
    ['3268', 'Podés pedir otro código en 55 minutos.'],
  ])('says how long to wait for another code: %s seconds', async (seconds, message) => {
    const { element } = await refuseResend(429, 'TOO_MANY_REQUESTS', { 'Retry-After': seconds });

    expect(element().querySelector('[role=alert]')?.textContent).toContain(message);
  });

  it.each<Record<string, string>>([
    {},
    { 'Retry-After': '0' },
    { 'Retry-After': '-5' },
    { 'Retry-After': 'later' },
    { 'Retry-After': 'Infinity' },
    { 'Retry-After': '999999999' },
  ])(
    'keeps the usual message when the wait is unknown: %o',
    async (headers: Record<string, string>) => {
      const { element } = await refuseResend(429, 'TOO_MANY_REQUESTS', headers);

      expect(element().querySelector('[role=alert]')?.textContent).toContain(
        'Esperá un momento y probá de nuevo.',
      );
    },
  );

  it('does not speak of another code when confirming is what has to wait', async () => {
    const { element, server, write, press, stable } = await open('/confirm-email', account);
    write('Código', '482017');
    press('Confirmar');
    server
      .expectOne('/api/v1/email-confirmations')
      .flush(
        { code: 'TOO_MANY_REQUESTS' },
        { status: 429, statusText: 'Error', headers: { 'Retry-After': '120' } },
      );
    await vi.waitFor(() =>
      expect(element().querySelector('[role=alert]')?.textContent).toContain(
        'Probá de nuevo en 2 minutos.',
      ),
    );
    await stable();
  });

  it('keeps what was written when the mail of another code cannot leave', async () => {
    const { element, box } = await refuseResend(503, 'MAIL_UNAVAILABLE');

    expect(element().querySelector('[role=alert]')?.textContent).toContain(
      'No pudimos mandar el mail. Probá de nuevo en unos minutos.',
    );
    expect(box('Código').value).toBe('482017');
  });

  it.each(['12345', '1234567', 'abcdef'])('does not send %s', async (code) => {
    const { server, write, press, errorOf, stable } = await open('/confirm-email', account);
    write('Código', code);
    press('Confirmar');
    await stable();

    expect(errorOf('Código')?.textContent).toContain('Tiene que tener 6 números.');
    server.expectNone('/api/v1/email-confirmations');
  });
});

describe('SignIn with a second step', () => {
  async function signIn(address: string, answer: object, options = {}) {
    const screen = await open(address);
    screen.write('Mail', 'pepe@example.com');
    screen.write('Contraseña', PASSWORD);
    screen.press('Ingresar');
    screen.server.expectOne({ method: 'POST', url: '/api/v1/session' }).flush(answer, options);
    return screen;
  }

  it('asks for the code, and then returns to where the person was going', async () => {
    const screen = await signIn('/sign-in?returnTo=%2Fteam', { codeRequired: true });
    await vi.waitFor(() => expect(screen.router.url).toBe('/sign-in/code?returnTo=%2Fteam'));
    expect(screen.session.user()).toBeNull();
    await screen.stable();

    screen.write('Código', '482017');
    screen.press('Confirmar');
    const request = screen.server.expectOne({ method: 'POST', url: '/api/v1/session/code' });
    expect(request.request.body).toEqual({ code: '482017' });
    request.flush(ANA);

    await vi.waitFor(() => expect(screen.router.url).toBe('/team'));
    expect(screen.session.user()?.name).toBe('Ana');
  });

  it('asks for another code of the second step', async () => {
    const { element, server, press, stable } = await open('/sign-in/code');
    expect(element().textContent).toContain('Lo mandamos al mail de tu cuenta.');
    press('Pedir otro código');

    server
      .expectOne({ method: 'POST', url: '/api/v1/session/code/resend' })
      .flush(null, { status: 202, statusText: 'Accepted' });
    await vi.waitFor(() =>
      expect(element().querySelector('[role=status]')?.textContent).toContain(
        'Te mandamos otro código. El anterior ya no sirve.',
      ),
    );
    await stable();
  });

  it('asks to sign in again when it is too late for another code', async () => {
    const { element, server, router, press, stable } = await open('/sign-in/code?returnTo=%2Fteam');
    press('Pedir otro código');
    server
      .expectOne('/api/v1/session/code/resend')
      .flush({ code: 'SESSION_REQUIRED' }, UNAUTHORIZED);

    await vi.waitFor(() => expect(router.url).toBe('/sign-in?returnTo=%2Fteam'));
    await stable();
    expect(element().querySelector('[role=status]')?.textContent).toContain(
      'Se venció el tiempo para escribir el código. Volvé a ingresar.',
    );
  });

  it('never leaves the web after the second step', async () => {
    const { server, router, write, press } = await open('/sign-in/code?returnTo=%2F%2Fexample.com');
    write('Código', '482017');
    press('Confirmar');
    server.expectOne('/api/v1/session/code').flush(ANA);

    await vi.waitFor(() => expect(router.url).toBe('/example.com'));
  });

  it('takes who never confirmed their mail to do it', async () => {
    const screen = await signIn(
      '/sign-in',
      { code: 'EMAIL_NOT_CONFIRMED' },
      { status: 403, statusText: 'Forbidden' },
    );

    await vi.waitFor(() => expect(screen.router.url).toBe('/confirm-email'));
    await screen.stable();
    expect(screen.labels()).toEqual(['Código de 6 números']);
  });
});

describe('Invitation', () => {
  const TOKEN = 'a-made-up-token';

  async function openInvitation(signedIn = false) {
    const screen = await open(`/invitation#token=${TOKEN}`);
    // Its answer brings the protection against CSRF: without it the server refuses the next one.
    screen.server.expectNone('/api/v1/invitations/check');
    const session = screen.server.expectOne({ method: 'GET', url: '/api/v1/session' });
    if (signedIn) {
      session.flush(ANA);
    } else {
      session.flush({ code: 'SESSION_REQUIRED' }, UNAUTHORIZED);
    }
    const check = await vi.waitFor(() => {
      screen.detectChanges();
      return screen.server.expectOne({ method: 'POST', url: '/api/v1/invitations/check' });
    });
    expect(check.request.body).toEqual({ token: TOKEN });
    return { ...screen, check };
  }

  it('takes the token out of the address', async () => {
    const { check, stable } = await openInvitation();
    check.flush({ company: 'Kiosco Don Pepe', email: 'marta@example.com' });
    await stable();

    expect(TestBed.inject(Location).path(true)).toBe('/invitation');
  });

  it('creates the account and leaves the person inside', async () => {
    const screen = await openInvitation();
    screen.check.flush({ company: 'Kiosco Don Pepe', email: 'marta@example.com' });
    await screen.stable();
    expect(screen.element().querySelector('h1')?.textContent).toContain('Kiosco Don Pepe');
    expect(screen.element().textContent).toContain('marta@example.com');

    screen.write('Nombre y apellido', 'Marta Ruiz');
    screen.write('Teléfono', '3515550178');
    screen.write('Elegí tu contraseña', PASSWORD);
    screen.press('Crear mi cuenta');

    const request = screen.server.expectOne('/api/v1/invitations/accept');
    expect(request.request.body).toEqual({
      token: TOKEN,
      name: 'Marta Ruiz',
      phone: '3515550178',
      password: PASSWORD,
    });
    request.flush(null, NOTHING);
    await vi.waitFor(() => {
      const signIn = screen.server.expectOne({ method: 'POST', url: '/api/v1/session' });
      expect(signIn.request.body).toEqual({ email: 'marta@example.com', password: PASSWORD });
      signIn.flush(ANA);
    });
    await vi.waitFor(() => expect(screen.router.url).toBe('/'));
  });

  it('explains a link that no longer works', async () => {
    const { element, check, stable } = await openInvitation();
    check.flush({ code: 'INVALID_INVITATION' }, { status: 404, statusText: 'Not Found' });
    await stable();

    expect(element().textContent).toContain('Este enlace ya no sirve.');
    expect(element().querySelector('form')).toBeNull();
  });

  it('explains a link that was cut', async () => {
    const { element, server, stable } = await open('/invitation');
    await stable();

    server.expectNone('/api/v1/invitations/check');
    expect(element().textContent).toContain('Abrí de nuevo el enlace del mail.');
  });

  async function fillAndSend(signedIn = false) {
    const screen = await openInvitation(signedIn);
    screen.check.flush({ company: 'Kiosco Don Pepe', email: 'marta@example.com' });
    await screen.stable();
    screen.write('Nombre y apellido', 'Marta Ruiz');
    screen.write('Teléfono', '3515550178');
    screen.write('Elegí tu contraseña', PASSWORD);
    screen.press('Crear mi cuenta');
    return { ...screen, request: screen.server.expectOne('/api/v1/invitations/accept') };
  }

  it('explains that the link was used while the person was writing', async () => {
    const { element, request } = await fillAndSend();
    request.flush({ code: 'INVALID_INVITATION' }, { status: 404, statusText: 'Not Found' });

    await vi.waitFor(() => expect(element().textContent).toContain('Este enlace ya no sirve.'));
  });

  async function loseTheAnswer(signedIn = false) {
    const screen = await fillAndSend(signedIn);
    screen.request.error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(screen.element().querySelector('[role=alert]')).not.toBeNull());
    await screen.stable();
    screen.press('Crear mi cuenta');
    screen.server
      .expectOne('/api/v1/invitations/accept')
      .flush({ code: 'INVALID_INVITATION' }, { status: 404, statusText: 'Not Found' });
    return screen;
  }

  it('says that the account may exist when the link stops working after a lost answer', async () => {
    const { element } = await loseTheAnswer();

    await vi.waitFor(() =>
      expect(element().textContent).toContain('Puede que tu cuenta ya esté creada.'),
    );
    expect(element().textContent).not.toContain('Este enlace ya no sirve.');
    expect(element().querySelector('a[href="/sign-in"]:last-of-type')?.textContent).toContain(
      'Ingresar',
    );
  });

  it('takes out who was using the browser when the account may exist', async () => {
    const { element, server } = await loseTheAnswer(true);

    await vi.waitFor(() =>
      server.expectOne({ method: 'DELETE', url: '/api/v1/session' }).flush(null, NOTHING),
    );
    await vi.waitFor(() =>
      expect(element().textContent).toContain('Puede que tu cuenta ya esté creada.'),
    );
  });

  it('starts over with another link pasted in the same tab', async () => {
    const screen = await openInvitation();
    screen.check.flush({ company: 'Kiosco Don Pepe', email: 'marta@example.com' });
    await screen.stable();
    screen.write('Nombre y apellido', 'Marta Ruiz');

    await screen.router.navigateByUrl('/invitation#token=another-made-up-token');
    const check = await vi.waitFor(() => {
      screen.detectChanges();
      return screen.server.expectOne({ method: 'POST', url: '/api/v1/invitations/check' });
    });
    expect(check.request.body).toEqual({ token: 'another-made-up-token' });
    check.flush({ company: 'Almacén Sur', email: 'juan@example.com' });
    await screen.stable();

    expect(screen.element().textContent).toContain('Almacén Sur');
    expect(screen.box('Nombre y apellido').value).toBe('');
    expect(TestBed.inject(Location).path(true)).toBe('/invitation');
  });

  it('does not sign in with a link that was left for another one', async () => {
    const { router, request, server, session, stable } = await fillAndSend(true);
    await router.navigateByUrl('/invitation#token=another-made-up-token');
    await vi.waitFor(() =>
      server
        .expectOne({ method: 'POST', url: '/api/v1/invitations/check' })
        .flush({ company: 'Almacén Sur', email: 'juan@example.com' }),
    );
    if (!request.cancelled) {
      request.flush(null, NOTHING);
    }
    await stable();

    server.expectNone('/api/v1/session');
    expect(session.user()).toEqual(ANA);
  });

  it('does not take the token to the sign in when the session ends', async () => {
    const { check, router, session, server } = await openInvitation(true);
    check.flush({ company: 'Kiosco Don Pepe', email: 'marta@example.com' });
    TestBed.inject(HttpClient)
      .get('/api/v1/any')
      .subscribe({ error: () => undefined });
    server.expectOne('/api/v1/any').flush({ code: 'SESSION_REQUIRED' }, UNAUTHORIZED);

    await vi.waitFor(() => expect(router.url).toBe('/sign-in?returnTo=%2Finvitation'));
    expect(session.user()).toBeNull();
  });

  it('takes the token out again when the same link is pasted again', async () => {
    const { check, router, stable } = await openInvitation();
    check.flush({ company: 'Kiosco Don Pepe', email: 'marta@example.com' });
    await stable();
    const location = TestBed.inject(Location);
    location.replaceState(`/invitation#token=${TOKEN}`);

    // The router skips the address it already has: nothing on the screen changes.
    await router.navigateByUrl(`/invitation#token=${TOKEN}`);

    expect(location.path(true)).toBe('/invitation');
  });

  it('says how long to wait to look at the link', async () => {
    const { element, check, stable } = await openInvitation();
    check.flush(
      { code: 'TOO_MANY_REQUESTS' },
      { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '200' } },
    );
    await stable();

    expect(element().textContent).toContain('Probá de nuevo en 4 minutos.');
  });

  // Only spaces, or far too long: trying again would never work.
  it('explains that a link the server cannot read no longer works', async () => {
    const { element, check, stable } = await openInvitation();
    check.flush({ code: 'VALIDATION_ERROR' }, { status: 400, statusText: 'Bad Request' });
    await stable();

    expect(element().textContent).toContain('Este enlace ya no sirve.');
    expect(element().textContent).not.toContain('Probar de nuevo');
  });

  it('says that the account exists when only signing in failed', async () => {
    const { element, server, router, request } = await fillAndSend();
    request.flush(null, NOTHING);
    await vi.waitFor(() =>
      server
        .expectOne({ method: 'POST', url: '/api/v1/session' })
        .flush({ code: 'TOO_MANY_REQUESTS' }, { status: 429, statusText: 'Error' }),
    );

    await vi.waitFor(() => expect(element().textContent).toContain('Tu cuenta ya está creada.'));
    expect(router.url).toContain('/invitation');
  });

  it('takes out who was using the browser when signing in failed', async () => {
    const { element, server, request } = await fillAndSend(true);
    request.flush(null, NOTHING);
    await vi.waitFor(() =>
      server
        .expectOne({ method: 'POST', url: '/api/v1/session' })
        .flush({ code: 'TOO_MANY_REQUESTS' }, { status: 429, statusText: 'Error' }),
    );
    await vi.waitFor(() =>
      server.expectOne({ method: 'DELETE', url: '/api/v1/session' }).flush(null, NOTHING),
    );

    await vi.waitFor(() => expect(element().textContent).toContain('Tu cuenta ya está creada.'));
  });
});
