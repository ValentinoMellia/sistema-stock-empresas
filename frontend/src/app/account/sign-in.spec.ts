import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Session } from '../core/session';
import { PASSWORD_CHANGED, SignIn } from './sign-in';

@Component({ template: '' })
class Screen {}

const ANA = { name: 'Ana', role: 'OPERATOR', company: 'Kiosco Don Pepe', sellsToCompanies: false };

async function openSignIn(address = '/sign-in') {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter([
        { path: 'sign-in', component: SignIn },
        { path: '**', component: Screen },
      ]),
    ],
  });
  const harness = await RouterTestingHarness.create(address);
  const element = harness.routeNativeElement!;
  document.body.append(harness.fixture.nativeElement);
  const [email, password] = element.querySelectorAll('input');
  const write = (box: HTMLInputElement, text: string) => {
    box.value = text;
    box.dispatchEvent(new Event('input'));
  };
  return {
    element,
    email,
    password,
    server: TestBed.inject(HttpTestingController),
    router: TestBed.inject(Router),
    button: element.querySelector('button')!,
    stable: () => harness.fixture.whenStable(),
    fill: () => {
      write(email, 'ana@example.com');
      write(password, 'a made-up password');
    },
  };
}

describe('SignIn', () => {
  it('enters and goes back to where the person was going', async () => {
    const { server, router, button, fill } = await openSignIn(
      '/sign-in?returnTo=%2Fstock%3Fpage%3D2',
    );
    fill();
    button.click();

    const request = server.expectOne({ method: 'POST', url: '/api/v1/session' });
    expect(request.request.body).toEqual({
      email: 'ana@example.com',
      password: 'a made-up password',
    });
    request.flush(ANA);

    await vi.waitFor(() => expect(router.url).toBe('/stock?page=2'));
  });

  it.each([
    ['https:%2F%2Fexample.com', '/https:'],
    ['%2F%2Fexample.com', '/example.com'],
  ])('never leaves the web, although the address says %s', async (outside, inside) => {
    const { server, router, button, fill } = await openSignIn(`/sign-in?returnTo=${outside}`);
    fill();
    button.click();
    server.expectOne('/api/v1/session').flush(ANA);

    await vi.waitFor(() => expect(router.url.startsWith(inside)).toBe(true));
  });

  it('sends nothing if something is missing, and goes to the first field', async () => {
    const { element, server, email, button, stable } = await openSignIn();

    button.click();
    await stable();

    server.expectNone('/api/v1/session');
    expect(element.textContent).toContain('Escribí tu mail.');
    expect(element.textContent).toContain('Escribí tu contraseña.');
    expect(document.activeElement).toBe(email);
  });

  it.each([
    [401, 'BAD_CREDENTIALS', 'El mail o la contraseña no coinciden.'],
    [429, 'TOO_MANY_REQUESTS', 'Probaste muchas veces.'],
    [403, 'COMPANY_SUSPENDED', 'Tu empresa está suspendida.'],
    [500, 'UNEXPECTED_ERROR', 'No pudimos completar la operación. Probá de nuevo.'],
  ])('explains a %s %s and lets the person try again', async (status, code, message) => {
    const { element, server, button, stable, fill } = await openSignIn();
    fill();
    button.click();
    await vi.waitFor(() => expect(button.disabled).toBe(true));

    server.expectOne('/api/v1/session').flush({ code }, { status, statusText: 'Error' });
    await vi.waitFor(() => expect(button.disabled).toBe(false));
    await stable();

    expect(element.querySelector('[role=alert]')?.textContent).toContain(message);
  });

  // Also after only one try: going back from the code and signing in again asks for another one.
  it.each([
    ['42', 'Podés volver a ingresar en 1 minuto.'],
    ['840', 'Podés volver a ingresar en 14 minutos.'],
  ])('says how long to wait to sign in: %s seconds', async (seconds, message) => {
    const { element, server, button, fill } = await openSignIn();
    fill();
    button.click();
    server
      .expectOne('/api/v1/session')
      .flush(
        { code: 'TOO_MANY_REQUESTS' },
        { status: 429, statusText: 'Error', headers: { 'Retry-After': seconds } },
      );

    await vi.waitFor(() =>
      expect(element.querySelector('[role=alert]')?.textContent).toContain(message),
    );
    expect(element.textContent).not.toContain('Probaste muchas veces.');
  });

  it('shows the errors of the server next to the field', async () => {
    const { element, server, password, button, stable, fill } = await openSignIn();
    fill();
    button.click();
    server.expectOne('/api/v1/session').flush(
      {
        code: 'VALIDATION_ERROR',
        errors: [{ field: 'password', message: 'Falta la contraseña' }],
      },
      { status: 400, statusText: 'Bad Request' },
    );

    await vi.waitFor(() => expect(document.activeElement).toBe(password));
    await stable();
    expect(password.closest('app-field')?.textContent).toContain('Falta la contraseña');
    expect(element.querySelector('[role=alert]')).toBeNull();
  });

  it('says that the password changed, until signing in fails', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([{ path: 'sign-in', component: SignIn }]),
      ],
    });
    const harness = await RouterTestingHarness.create();
    await TestBed.inject(Router).navigateByUrl('/sign-in', { info: PASSWORD_CHANGED });
    harness.detectChanges();
    const element = harness.routeNativeElement!;
    const [email, password] = element.querySelectorAll('input');
    expect(element.querySelector('[role=status]')?.textContent).toContain(
      'Ya cambiaste tu contraseña. Ingresá con la nueva.',
    );

    for (const box of [email, password]) {
      box.value = 'ana@example.com';
      box.dispatchEvent(new Event('input'));
    }
    element.querySelector('button')!.click();
    TestBed.inject(HttpTestingController)
      .expectOne('/api/v1/session')
      .flush({ code: 'BAD_CREDENTIALS' }, { status: 401, statusText: 'Error' });

    await vi.waitFor(() =>
      expect(element.querySelector('[role=alert]')?.textContent).toContain('no coinciden'),
    );
    expect(element.textContent).not.toContain('Ya cambiaste');
  });

  it('says why it asks again when the session ended by itself', async () => {
    const { element, stable } = await openSignIn();

    TestBed.inject(Session).expire();
    await stable();

    expect(element.textContent).toContain('Tu sesión venció. Volvé a ingresar.');
  });
});
