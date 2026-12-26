import { TestBed } from '@angular/core/testing';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from './app.routes';

describe('the addresses of the web', () => {
  it('explains an unknown one instead of staying blank', async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter(routes, withComponentInputBinding())],
    });

    const harness = await RouterTestingHarness.create('/an-address-that-does-not-exist');

    expect(harness.routeNativeElement?.textContent).toContain('No encontramos lo que buscás.');
  });
});
