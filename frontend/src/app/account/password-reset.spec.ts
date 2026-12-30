import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../app.routes';

@Component({ template: '' })
class Screen {}

const MAIL = 'pepe@example.com';
const PASSWORD = 'a made-up password';
const CONFIRMATIONS = '/api/v1/password-resets/confirmations';
const ACCEPTED = { status: 202, statusText: 'Accepted' };
const NOTHING = { status: 204, statusText: 'No Content' };
const TOO_MANY = {
  status: 429,
  statusText: 'Too Many Requests',
  headers: { 'Retry-After': '840' },
};
const CHANGED = 'Ya cambiaste tu contraseña. Ingresá con la nueva.';

/** The real routes of these screens, so that their guards and titles are tried too. */
async function open(address: string, info?: unknown) {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter(
        [
          ...routes.filter(({ path }) => /^(sign-in|forgot-password)/.test(path ?? '')),
          { path: '**', component: Screen },
        ],
        withComponentInputBinding(),
      ),
    ],
  });
  const harness = await RouterTestingHarness.create();
  document.body.append(harness.fixture.nativeElement);
  const router = TestBed.inject(Router);
  const server = TestBed.inject(HttpTestingController);
  const arrived = router.navigateByUrl(address, { info });
  // The guard asks who is there before showing the screen.
  await vi.waitFor(() =>
    server
      .expectOne('/api/v1/session')
      .flush({ code: 'SESSION_REQUIRED' }, { status: 401, statusText: 'Unauthorized' }),
  );
  await arrived;
  harness.detectChanges();
  const element = () => harness.routeNativeElement!;
  const box = (label: string) => {
    const tag = [...element().querySelectorAll('label')].find((l) =>
      l.textContent?.trim().startsWith(label),
    );
    return element().querySelector<HTMLInputElement>(`#${tag?.htmlFor}`)!;
  };
  const textOf = (selector: string) => element().querySelector(selector)?.textContent;
  return {
    element,
    box,
    router,
    server,
    stable: () => harness.fixture.whenStable(),
    write: (label: string, text: string) => {
      box(label).value = text;
      box(label).dispatchEvent(new Event('input'));
      box(label).dispatchEvent(new Event('blur'));
    },
    press: (text: string) =>
      [...element().querySelectorAll('button')].find((b) => b.textContent?.includes(text))!.click(),
    follow: (text: string) =>
      [...element().querySelectorAll('a')].find((a) => a.textContent?.includes(text))!.click(),
    errorOf: (label: string) => box(label).closest('app-field')?.querySelector('.error'),
    alert: () => textOf('[role=alert]'),
    notice: () => textOf('[role=status]'),
  };
}

describe('Choosing the new password', () => {
  async function filled(address = '/forgot-password/code', info: string | undefined = MAIL) {
    const screen = await open(address, info);
    screen.write('Código', '482 017');
    screen.write('Contraseña nueva', PASSWORD);
    return screen;
  }

  it('says the same about any account, and already knows the mail', async () => {
    const { element, box } = await open('/forgot-password/code', MAIL);

    expect(document.title).toBe('Contraseña nueva · Pedidos y stock');
    expect(element().querySelector('h1')?.textContent).toBe('Elegí tu contraseña nueva');
    expect(element().textContent).toContain(
      'Si hay una cuenta con ese mail, te mandamos un código. Vence en 5 minutos y sirve una sola vez.',
    );
    expect(element().textContent).toContain('Al menos 12 caracteres.');
    expect(box('Mail').value).toBe(MAIL);
    expect(box('Mail').autocomplete).toBe('username');
    expect(box('Contraseña nueva').autocomplete).toBe('new-password');
    expect(box('Contraseña nueva').type).toBe('password');
  });

  it('asks for the mail after reloading, and sends what was written', async () => {
    const { server, box, write, press } = await filled('/forgot-password/code', '');
    expect(box('Mail').value).toBe('');

    write('Mail', MAIL);
    press('Cambiar mi contraseña');

    const request = server.expectOne({ method: 'POST', url: CONFIRMATIONS });
    expect(request.request.body).toEqual({ email: MAIL, code: '482017', password: PASSWORD });
  });

  it('goes back to sign in with the notice, without signing in', async () => {
    const screen = await filled('/forgot-password/code?returnTo=%2Fteam');
    screen.press('Cambiar mi contraseña');
    screen.server.expectOne(CONFIRMATIONS).flush(null, NOTHING);

    await vi.waitFor(() => expect(screen.router.url).toBe('/sign-in?returnTo=%2Fteam'));
    await screen.stable();
    expect(screen.notice()).toContain(CHANGED);
    screen.server.expectNone('/api/v1/session');
    const kept = JSON.stringify([{ ...localStorage }, { ...sessionStorage }]);
    expect(kept).not.toContain(MAIL);
    expect(kept).not.toContain(PASSWORD);
  });

  it.each([
    ['Código', '12345', 'Tiene que tener 6 números.'],
    ['Contraseña nueva', 'short', 'Tiene que tener 12 caracteres o más.'],
    ['Mail', 'pepe', 'Tiene que ser como nombre@empresa.com.'],
  ])('does not send a wrong %s: %s', async (label, text, message) => {
    const { server, write, press, errorOf, stable } = await filled();
    write(label, text);
    press('Cambiar mi contraseña');
    await stable();

    expect(errorOf(label)?.textContent).toContain(message);
    server.expectNone(CONFIRMATIONS);
  });

  it('says that the code does not work, and stays', async () => {
    const { server, router, press, alert, stable } = await filled();
    press('Cambiar mi contraseña');
    server
      .expectOne(CONFIRMATIONS)
      .flush({ code: 'INVALID_CODE' }, { status: 401, statusText: 'Unauthorized' });

    await vi.waitFor(() => expect(alert()).toContain('El código no coincide o venció.'));
    await stable();
    expect(router.url).toBe('/forgot-password/code');
  });

  it('shows the error of the server next to the field', async () => {
    const { server, press, errorOf, alert, stable } = await filled();
    press('Cambiar mi contraseña');
    server
      .expectOne(CONFIRMATIONS)
      .flush(
        { code: 'VALIDATION_ERROR', errors: [{ field: 'password', message: 'Es muy común' }] },
        { status: 400, statusText: 'Bad Request' },
      );

    await vi.waitFor(() =>
      expect(errorOf('Contraseña nueva')?.textContent).toContain('Es muy común'),
    );
    await stable();
    expect(alert()).toBeUndefined();
  });

  it('does not claim anything when the answer is lost', async () => {
    const { server, press, alert, stable } = await filled();
    press('Cambiar mi contraseña');
    server.expectOne(CONFIRMATIONS).error(new ProgressEvent('error'));

    await vi.waitFor(() =>
      expect(alert()).toContain(
        'No sabemos si se llegó a cambiar. Probá ingresar con la contraseña nueva.',
      ),
    );
    await stable();
  });

  const button = (element: HTMLElement, text: string) =>
    [...element.querySelectorAll('button')].find((b) => b.textContent?.includes(text))!;
  const send = (element: HTMLElement) =>
    element.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));

  it('does not change the password while another code is on its way', async () => {
    const { element, server, press, stable } = await filled();
    press('Pedir otro código');
    await stable();

    expect(button(element(), 'Cambiar mi contraseña').disabled).toBe(true);
    send(element()); // Sent without the button, before it is drawn as disabled.
    server.expectNone(CONFIRMATIONS);
  });

  it('sends the new password once, and no other code meanwhile', async () => {
    const { element, server, stable } = await filled();
    send(element());
    send(element());
    await stable();

    expect(button(element(), 'Pedir otro código').disabled).toBe(true);
    server.expectOne(CONFIRMATIONS);
  });

  async function confirm(screen: Awaited<ReturnType<typeof filled>>, status: number, code: string) {
    screen.press('Cambiar mi contraseña');
    screen.server.expectOne(CONFIRMATIONS).flush({ code }, { ...TOO_MANY, status });
    await screen.stable();
  }
  const UNKNOWN = 'No sabemos si se llegó a cambiar.';

  it.each([
    [401, 'INVALID_CODE', UNKNOWN],
    [503, 'BUSY', 'No pudimos completar la operación.'],
  ])('keeps the doubt after a lost answer and a %s %s', async (status, code, message) => {
    const screen = await filled();
    await confirm(screen, 500, 'UNEXPECTED_ERROR');
    expect(screen.alert()).toContain(UNKNOWN);

    await confirm(screen, status, code);
    expect(screen.alert()).toContain(message);
  });

  it('clears the doubt with another code', async () => {
    const screen = await filled();
    await confirm(screen, 500, 'UNEXPECTED_ERROR');
    screen.press('Pedir otro código');
    screen.server.expectOne('/api/v1/password-resets').flush(null, ACCEPTED);
    await screen.stable();

    await confirm(screen, 401, 'INVALID_CODE');
    expect(screen.alert()).toContain('El código no coincide o venció.');
  });

  it('says how long to wait to try the change again', async () => {
    const screen = await filled();
    await confirm(screen, 429, 'TOO_MANY_REQUESTS');

    expect(screen.alert()).toContain('Probá de nuevo en 14 minutos.');
  });

  it('asks for another code for the mail of the box', async () => {
    const { server, write, press, notice, stable } = await open('/forgot-password/code');
    write('Mail', MAIL);
    press('Pedir otro código');

    const request = server.expectOne({ method: 'POST', url: '/api/v1/password-resets' });
    expect(request.request.body).toEqual({ email: MAIL });
    request.flush(null, ACCEPTED);
    await vi.waitFor(() =>
      expect(notice()).toContain(
        'Si hay una cuenta con ese mail, te mandamos otro código y el anterior deja de servir.',
      ),
    );
    await stable();
  });

  it('goes to the mail when it is missing to ask for another code', async () => {
    const { server, box, press, errorOf, stable } = await open('/forgot-password/code');
    press('Pedir otro código');
    await stable();

    server.expectNone('/api/v1/password-resets');
    expect(errorOf('Mail')?.textContent).toContain('Escribí tu mail.');
    expect(document.activeElement).toBe(box('Mail'));
  });

  it('says how long to wait for another code', async () => {
    const { server, press, alert, stable } = await open('/forgot-password/code', MAIL);
    press('Pedir otro código');
    server.expectOne('/api/v1/password-resets').flush({ code: 'TOO_MANY_REQUESTS' }, TOO_MANY);

    await vi.waitFor(() => expect(alert()).toContain('Podés pedir otro código en 14 minutos.'));
    await stable();
  });
});

describe('Asking for a code to reset the password', () => {
  async function ask(address = '/forgot-password', mail = MAIL) {
    const screen = await open(address);
    screen.write('Mail', mail);
    screen.press('Mandarme un código');
    return screen;
  }

  it('is offered in sign in, and keeps where the person was going', async () => {
    const screen = await open('/sign-in?returnTo=%2Fteam');
    screen.follow('Olvidé mi contraseña');

    await vi.waitFor(() => expect(screen.router.url).toBe('/forgot-password?returnTo=%2Fteam'));
    await screen.stable();
    expect(document.title).toBe('Olvidé mi contraseña · Pedidos y stock');
    expect(screen.element().querySelector('h1')?.textContent).toBe('Olvidé mi contraseña');

    screen.follow('Volver a ingresar');
    await vi.waitFor(() => expect(screen.router.url).toBe('/sign-in?returnTo=%2Fteam'));
  });

  it.each([MAIL, 'nobody@example.com'])(
    'goes on to the code with the mail out of the address: %s',
    async (mail) => {
      const screen = await ask('/forgot-password?returnTo=%2Fteam', mail);
      const request = screen.server.expectOne({ method: 'POST', url: '/api/v1/password-resets' });
      expect(request.request.body).toEqual({ email: mail });
      request.flush(null, ACCEPTED);

      await vi.waitFor(() =>
        expect(screen.router.url).toBe('/forgot-password/code?returnTo=%2Fteam'),
      );
      await screen.stable();
      expect(screen.box('Mail').value).toBe(mail);
    },
  );

  it.each([
    ['', 'Escribí tu mail.'],
    ['pepe', 'Tiene que ser como nombre@empresa.com.'],
  ])('does not send the mail "%s"', async (mail, message) => {
    const { server, errorOf, stable } = await ask('/forgot-password', mail);
    await stable();

    expect(errorOf('Mail')?.textContent).toContain(message);
    server.expectNone('/api/v1/password-resets');
  });

  it('says how long to wait, and stays', async () => {
    const { server, router, alert, stable } = await ask();
    server.expectOne('/api/v1/password-resets').flush({ code: 'TOO_MANY_REQUESTS' }, TOO_MANY);

    await vi.waitFor(() => expect(alert()).toContain('Podés pedir otro código en 14 minutos.'));
    await stable();
    expect(router.url).toBe('/forgot-password');
  });
});
