import { parseMoney } from '../core/formats';

/** What the database can hold. */
const HIGHEST = 9_999_999_999.99;

export function priceProblem(text: string): string {
  const price = parseMoney(text);
  if (price === null) {
    return 'Escribí un precio como 1650 o 1.650,50.';
  }
  if (price === 0) {
    return 'Tiene que ser mayor a cero.';
  }
  return price > HIGHEST ? 'Es demasiado alto.' : '';
}
