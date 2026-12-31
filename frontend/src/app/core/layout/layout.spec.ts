import { Component, inputBinding } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Layout, Place } from './layout';

@Component({ template: '' })
class Empty {}

const HOME: Place = { label: 'Tareas', icon: 'tasks', path: '/' };
const STOCK: Place = { label: 'Stock', icon: 'stock', path: '/stock' };
const SHIPMENTS: Place = { label: 'Envíos', icon: 'shipments', path: '/shipments' };

async function createLayout(places: Place[]) {
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Empty }])],
  });
  const fixture = TestBed.createComponent(Layout, {
    bindings: [
      inputBinding('company', () => 'Kiosco Don Pepe'),
      inputBinding('person', () => 'Ana'),
      inputBinding('personRole', () => 'Operador'),
      inputBinding('places', () => places),
    ],
  });
  await fixture.whenStable();
  const element: HTMLElement = fixture.nativeElement;
  return { fixture, links: () => [...element.querySelectorAll('nav a')] };
}

describe('Layout', () => {
  it('only shows the places it receives', async () => {
    const { links } = await createLayout([STOCK]);

    expect(links().map((link) => link.textContent?.trim())).toEqual(['Stock']);
  });

  it('marks where the person is, also inside a place', async () => {
    const { fixture, links } = await createLayout([STOCK, SHIPMENTS]);

    await TestBed.inject(Router).navigateByUrl('/stock/7');
    await fixture.whenStable();

    expect(links().map((link) => link.getAttribute('aria-current'))).toEqual(['page', null]);
  });

  it('marks "Más" while the person is in a place that is there', async () => {
    const names = ['tasks', 'stock', 'orders', 'shipments', 'companies'] as const;
    const five = names.map((icon) => ({ label: icon, icon, path: `/${icon}` }));
    const { fixture, links } = await createLayout(five);
    expect(links().length).toBe(6);

    await TestBed.inject(Router).navigateByUrl('/companies/1');
    await fixture.whenStable();
    expect(links().at(-1)?.getAttribute('aria-current')).toBe('page');

    await TestBed.inject(Router).navigateByUrl('/stock');
    await fixture.whenStable();
    expect(links().at(-1)?.getAttribute('aria-current')).toBeNull();
  });

  it('does not mark the first page while the person is in another place', async () => {
    const { fixture, links } = await createLayout([HOME, STOCK]);

    await TestBed.inject(Router).navigateByUrl('/stock');
    await fixture.whenStable();

    expect(links().map((link) => link.getAttribute('aria-current'))).toEqual([null, 'page']);
  });
});
