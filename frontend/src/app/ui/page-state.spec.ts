import { inputBinding, outputBinding } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { PageState, PageStateKind } from './page-state';

async function createState(kind: PageStateKind, retry = () => undefined) {
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  const fixture = TestBed.createComponent(PageState, {
    bindings: [inputBinding('kind', () => kind), outputBinding('retry', retry)],
  });
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

describe('PageState', () => {
  it('says that it is loading', async () => {
    const element = await createState('loading');

    expect(element.querySelector('[role=status]')?.textContent).toContain('Cargando');
  });

  it('lets the person try again after an error', async () => {
    const retry = vi.fn();
    const element = await createState('error', retry);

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
