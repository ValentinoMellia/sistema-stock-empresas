import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, Routes, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Role, Session } from '../app/core/session';

/** Opens a screen as a signed in person sees it, with a server that each test answers by hand. */
export async function openScreen(
  routes: Routes,
  address: string,
  { role = 'OPERATOR' as Role, company = 'Distribuidora Norte', sells = true } = {},
) {
  // jsdom does not have it. The rest of the dialog of the browser was tried by hand.
  HTMLDialogElement.prototype.showModal = function () {
    this.open = true;
  };
  HTMLDialogElement.prototype.close = function () {
    this.open = false;
    this.dispatchEvent(new Event('close'));
  };
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter(routes, withComponentInputBinding()),
    ],
  });
  const server = TestBed.inject(HttpTestingController);
  const signedIn = TestBed.inject(Session).signIn('ana@example.com', 'a made-up password');
  server
    .expectOne('/api/v1/session')
    .flush({ name: 'Ana Pérez', role, company, sellsToCompanies: sells, twoFactor: false });
  await signedIn;

  const harness = await RouterTestingHarness.create();
  const router = TestBed.inject(Router);
  router.setUpLocationChangeListener();
  await router.navigateByUrl(address);
  harness.detectChanges();
  document.body.append(harness.fixture.nativeElement);

  const element = () => harness.routeNativeElement!;
  const dialog = () => element().querySelector('dialog');
  const nameOf = (e: Element) => (e.getAttribute('aria-label') ?? e.textContent ?? '').trim();
  const named = (text: string) =>
    [...element().querySelectorAll<HTMLElement>('button, a')].filter((e) => nameOf(e) === text);
  const box = (label: string) => {
    const tag = [...element().querySelectorAll('label')].find((l) =>
      l.textContent?.trim().startsWith(label),
    );
    return element().querySelector<HTMLInputElement>(`#${tag?.htmlFor}`)!;
  };
  return {
    server,
    router,
    element,
    dialog,
    box,
    text: () => element().textContent!.replace(/\s+/g, ' '),
    has: (text: string) => named(text).length > 0,
    stable: () => harness.fixture.whenStable(),
    /** Waits for the screen to ask for this, whatever its filters are. */
    asked: (url: string, method = 'GET'): Promise<TestRequest> =>
      vi.waitFor(() => {
        harness.detectChanges();
        return server.expectOne((request) => request.url === url && request.method === method);
      }),
    /** The one of the dialog, when both have the same name. */
    press: (text: string) => {
      const found = named(text);
      (found.find((e) => e.closest('dialog')) ?? found[0]).click();
      harness.detectChanges();
    },
    write: (label: string, text: string) => {
      box(label).value = text;
      box(label).dispatchEvent(new Event('input'));
      box(label).dispatchEvent(new Event('blur'));
      harness.detectChanges();
    },
  };
}

export const paramsOf = ({ request }: TestRequest) =>
  Object.fromEntries(request.params.keys().map((key) => [key, request.params.get(key)]));

export const pageOf = (content: object[]) => ({
  content,
  page: { number: 0, size: 20, totalElements: content.length, totalPages: 1 },
});

export const CREATED = { status: 201, statusText: 'Created' };
export const CONFLICT = { status: 409, statusText: 'Conflict' };

/** What each empty state says, and what it offers to do. */
export const emptyStates = (element: Element) =>
  [...element.querySelectorAll('app-empty-state')].map((state) =>
    ['.heading', 'p:not(.heading)', 'a, button'].map(
      (part) => state.querySelector(part)?.textContent?.trim() ?? '',
    ),
  );
