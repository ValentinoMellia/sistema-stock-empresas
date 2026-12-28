/** The days are written as the date box of the browser does: 2026-01-31. */
const DAYS = 90;

export const dayOf = (date: Date): string =>
  [date.getFullYear(), date.getMonth() + 1, date.getDate()]
    .map((part) => String(part).padStart(2, '0'))
    .join('-');

/** When that day starts here, or some days later. Never by adding hours: some days have 23. */
export function startOf(day: string, later = 0): Date {
  const [year, month, date] = day.split('-').map(Number);
  return new Date(year, month - 1, date + later);
}

/** Also false while the year is half written, as in 0002. */
export const isDay = (text: string): boolean =>
  /^2\d{3}-\d{2}-\d{2}$/.test(text) && dayOf(startOf(text)) === text;

/** The last moment of the day, because the filter includes both ends. */
export const endOf = (day: string): Date => new Date(startOf(day, 1).getTime() - 1);

/** What is wrong with these two days, or nothing. */
export function daysProblem(from: string, to: string): string {
  if (!isDay(from) || !isDay(to)) {
    return 'Elegí las dos fechas.';
  }
  if (from > to) {
    return '«Desde» tiene que ser anterior a «Hasta».';
  }
  return startOf(from, DAYS) <= startOf(to) ? `Elegí como mucho ${DAYS} días.` : '';
}
