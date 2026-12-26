import { TestBed } from '@angular/core/testing';
import { App } from './app';

describe('App', () => {
  it('opens with a place for the screens', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();

    expect(fixture.nativeElement.querySelector('router-outlet')).not.toBeNull();
  });
});
