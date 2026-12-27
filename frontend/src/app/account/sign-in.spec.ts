import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Session } from '../core/session';
import { SignIn } from './sign-in';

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

  it('never leaves the web, whatever the address says', async () => {
    const { server, router, button, fill } = await openSignIn(
      '/sign-in?returnTo=https:%2F%2Fexample.com',
    );
    const here = window.location.href;
    fill();
    button.click();
    server.expectOne('/api/v1/session').flush(ANA);

    await vi.waitFor(() => expect(router.url).not.toContain('/sign-in'));
    expect(window.location.href).toBe(here);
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
    [403, 'EMAIL_NOT_CONFIRMED', 'Falta confirmar tu mail.'],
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

  it('says why it asks again when the session ended by itself', async () => {
    const { element, stable } = await openSignIn();

    TestBed.inject(Session).expire();
    await stable();

    expect(element.textContent).toContain('Tu sesión venció. Volvé a ingresar.');
  });
});
