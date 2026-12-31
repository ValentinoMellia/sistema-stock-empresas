import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from './app.routes';

describe('the addresses of the web', () => {
  it('explains an unknown one instead of staying blank', async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter(routes)],
    });

    const harness = await RouterTestingHarness.create('/an-address-that-does-not-exist');

    expect(harness.routeNativeElement?.querySelector('main')).not.toBeNull();
    expect(harness.routeNativeElement?.textContent).toContain('No encontramos lo que buscás.');
  });
});
