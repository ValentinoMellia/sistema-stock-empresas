import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { inputBinding, outputBinding } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { PageError, PageState, PageStateKind } from './page-state';

async function createState(kind: PageStateKind) {
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  const fixture = TestBed.createComponent(PageState, {
    bindings: [inputBinding('kind', () => kind)],
  });
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

async function createError(error: unknown, retry = () => undefined) {
  const fixture = TestBed.createComponent(PageError, {
    bindings: [inputBinding('error', () => error), outputBinding('retry', retry)],
  });
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

const tooMany = (seconds: string) =>
  new HttpErrorResponse({
    status: 429,
    error: { code: 'TOO_MANY_REQUESTS' },
    headers: new HttpHeaders({ 'Retry-After': seconds }),
  });

describe('PageState', () => {
  it('says that it is loading', async () => {
    const element = await createState('loading');

    expect(element.querySelector('[role=status]')?.textContent).toContain('Cargando');
  });

  it.each([
    ['40', 'Esperá un momento y probá de nuevo.'],
    ['200', 'Probá de nuevo en 4 minutos.'],
  ])('says how long to wait after too many requests, with %s seconds', async (seconds, text) => {
    const element = await createError(tooMany(seconds));

    expect(element.querySelector('[role=alert]')?.textContent).toContain(text);
  });

  it('lets the person try again after an error that says nothing', async () => {
    const retry = vi.fn();
    const element = await createError(undefined, retry);

    expect(element.textContent).toContain('No pudimos completar la operación. Probá de nuevo.');
    element.querySelector('button')?.click();
    expect(retry).toHaveBeenCalledOnce();
  });

  it.each([
    ['not-allowed', 'Tu rol no permite hacer esto.'],
    ['not-found', 'No encontramos lo que buscás.'],
  ] as const)('explains %s and shows the way out', async (kind, text) => {
    const element = await createState(kind);

    expect(element.textContent).toContain(text);
    expect(element.querySelector('a')?.getAttribute('href')).toBe('/');
  });
});
