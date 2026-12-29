import { dayOf, daysProblem, endOf, isDay, startOf } from './days';

describe('days', () => {
  it('ends in the last moment of the day, not in the next one', () => {
    const end = endOf('2026-01-31');

    expect(dayOf(end)).toBe('2026-01-31');
    expect([end.getHours(), end.getMinutes(), end.getSeconds()]).toEqual([23, 59, 59]);
    expect(end.getTime() + 1).toBe(startOf('2026-02-01').getTime());
  });

  it.each([
    ['2026-01-31', true],
    ['2028-02-29', true],
    ['2026-02-31', false],
    ['0002-01-31', false],
    ['', false],
  ])('knows if "%s" is a day', (text, expected) => {
    expect(isDay(text)).toBe(expected);
  });

  it('counts both ends of the 90 days', () => {
    expect(daysProblem('2026-01-01', '2026-03-31')).toBe('');
    expect(daysProblem('2026-01-01', '2026-04-01')).toBe('Elegí como mucho 90 días.');
    expect(daysProblem('2026-01-01', '2026-01-01')).toBe('');
  });
});
