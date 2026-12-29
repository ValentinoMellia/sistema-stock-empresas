import { searchText } from './list-page';

describe('searchText', () => {
  it.each([
    ['nothing', undefined, ''],
    ['what was written', 'Ñandú 2,5 L', 'Ñandú 2,5 L'],
    ['only spaces', '   ', ''],
    ['what is around', ' cola ', 'cola'],
    ['hidden characters', 'co\u200dla\u0000\u2028', 'cola'],
    ['a simple emoji', '❤️', '❤️'],
    ['up to 160', 'a'.repeat(200), 'a'.repeat(160)],
    ['an emoji cut in half at the end', 'a'.repeat(159) + '🍎', 'a'.repeat(159)],
  ])('leaves %s as the server takes it', (_name, written, searched) => {
    expect(searchText(written)).toBe(searched);
  });
});
