import { Component, inputBinding } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { EmptyState } from './empty-state';

async function createState(inputs: Record<string, unknown>) {
  const fixture = TestBed.createComponent(EmptyState, {
    bindings: Object.entries(inputs).map(([name, value]) => inputBinding(name, () => value)),
  });
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

@Component({
  imports: [EmptyState],
  template: `<app-empty-state icon="stock" heading="Nothing"
    ><a href="/">Clear</a></app-empty-state
  >`,
})
class WithLink {}

describe('EmptyState', () => {
  it('shows a decorative icon, the title as a heading and the explanation', async () => {
    const element = await createState({ icon: 'stock', heading: 'Nothing', explanation: 'Why' });

    expect(element.querySelector('app-icon')?.getAttribute('aria-hidden')).toBe('true');
    expect(element.querySelector('h2')?.textContent).toBe('Nothing');
    expect(element.querySelector('p')?.textContent).toBe('Why');
  });

  it('says nothing else without an explanation', async () => {
    const element = await createState({ icon: 'stock', heading: 'Nothing' });

    expect(element.querySelector('p')).toBeNull();
  });

  it('does not add a heading inside a section that already has one', async () => {
    const element = await createState({ icon: 'stock', heading: 'Nothing', inSection: true });

    expect(element.querySelector('h2')).toBeNull();
    expect(element.querySelector('p')?.textContent).toBe('Nothing');
  });

  it('keeps below what the screen offers to do', async () => {
    const fixture = TestBed.createComponent(WithLink);
    await fixture.whenStable();

    expect(fixture.nativeElement.querySelector('app-empty-state a')?.textContent).toBe('Clear');
  });
});
