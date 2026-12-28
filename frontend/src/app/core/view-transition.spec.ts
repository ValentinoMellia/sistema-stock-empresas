import { isSameScreen } from './view-transition';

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
