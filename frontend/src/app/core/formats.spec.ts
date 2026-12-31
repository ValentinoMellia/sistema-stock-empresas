import { moneyText, parseMoney, whenText } from './formats';

describe('formats', () => {
  it.each([
    ['1650', 1650],
    ['1.650', 1650],
    ['1.650,50', 1650.5],
    ['1650,5', 1650.5],
    ['1650.50', 1650.5],
    ['$ 1.234.567', 1234567],
    ['0', 0],
    ['', null],
    ['16.50.1', null],
    ['1,234', null],
    ['-5', null],
    ['abc', null],
    ['0.500', null],
    ['16$50', null],
  ])('reads %s as %s', (text, amount) => {
    expect(parseMoney(text)).toBe(amount);
  });

  it.each([
    [1650, '$\u00a01.650'],
    [1650.5, '$\u00a01.650,50'],
    [0.1, '$\u00a00,10'],
  ])('writes %s as %s', (amount, text) => {
    expect(moneyText(amount)).toBe(text);
  });

  it('says the day as people do', () => {
    const now = new Date(2026, 0, 2, 9, 0);
    const at = (...parts: [number, number, number, number, number]) =>
      whenText(new Date(...parts).toISOString(), now);

    expect(at(2026, 0, 2, 8, 5)).toBe('Hoy, 8:05');
    expect(at(2026, 0, 1, 23, 59)).toBe('Ayer, 23:59');
    expect(at(2025, 11, 22, 14, 0)).toBe('22/12/2025, 14:00');
    expect(whenText(new Date(2026, 4, 3, 7, 0).toISOString(), new Date(2026, 5, 1))).toBe(
      '3/5, 7:00',
    );
  });
});
