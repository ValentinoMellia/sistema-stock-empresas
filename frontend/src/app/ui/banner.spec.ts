import { inputBinding } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Banner, Tone } from './banner';

async function createBanner(tone: Tone) {
  const fixture = TestBed.createComponent(Banner, {
    bindings: [inputBinding('tone', () => tone), inputBinding('heading', () => 'Aviso')],
  });
  await fixture.whenStable();
  return fixture.nativeElement as HTMLElement;
}

describe('Banner', () => {
  it.each(['warn', 'bad'] as const)('interrupts the screen reader when it is %s', async (tone) => {
    expect((await createBanner(tone)).getAttribute('role')).toBe('alert');
  });

  it.each(['ok', 'info'] as const)('waits for its turn when it is %s', async (tone) => {
    expect((await createBanner(tone)).getAttribute('role')).toBe('status');
  });
});
