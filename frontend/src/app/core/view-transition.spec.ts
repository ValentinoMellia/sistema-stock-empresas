import { TestBed } from '@angular/core/testing';
import { Router, ViewTransitionInfo } from '@angular/router';
import { isSameScreen, skipNeedlessTransition } from './view-transition';

describe('isSameScreen', () => {
  it('is the same screen when only what comes after "?" changes', () => {
    expect(isSameScreen('/stock', '/stock?search=al')).toBe(true);
    expect(isSameScreen('/stock?search=al', '/stock?search=alf&page=2')).toBe(true);
    expect(isSameScreen('/stock/7?movementsPage=2', '/stock/7')).toBe(true);
  });

  it('is the same screen when only the place inside it changes', () => {
    expect(isSameScreen('/', '/#how-it-works')).toBe(true);
  });

  it('is another screen when the address changes', () => {
    expect(isSameScreen('/stock', '/stock/7')).toBe(false);
    expect(isSameScreen('/stock?search=al', '/shipments?search=al')).toBe(false);
  });
});

describe('skipNeedlessTransition', () => {
  afterEach(() => vi.unstubAllGlobals());

  function skips(from: string | null, to: string, reducedMotion = false): boolean {
    vi.stubGlobal('matchMedia', () => ({ matches: reducedMotion }));
    const address = (url: string) => ({ finalUrl: { toString: () => url } });
    const navigation = { ...address(to), previousNavigation: from && address(from) };
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [{ provide: Router, useValue: { currentNavigation: () => navigation } }],
    });
    const skipTransition = vi.fn();
    const info = { transition: { skipTransition } } as unknown as ViewTransitionInfo;
    TestBed.runInInjectionContext(() => skipNeedlessTransition(info));
    return skipTransition.mock.calls.length > 0;
  }

  it('skips it when only the search changes', () => {
    expect(skips('/stock', '/stock?q=al')).toBe(true);
  });

  it('skips it with reduced motion, also to another screen', () => {
    expect(skips('/stock', '/shipments', true)).toBe(true);
  });

  it('keeps it when the screen changes', () => {
    expect(skips('/stock', '/shipments')).toBe(false);
  });

  it('keeps it when there was no screen before', () => {
    expect(skips(null, '/stock')).toBe(false);
  });
});
