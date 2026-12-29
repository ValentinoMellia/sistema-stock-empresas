const whole = new Intl.NumberFormat('es-AR', { useGrouping: true });
const cents = new Intl.NumberFormat('es-AR', {
  useGrouping: true,
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});

/** "1.650", "1.650,50" and "1650.50", as people write them here. Null if it is none of them. */
export function parseMoney(text: string): number | null {
  const amount = text.trim().replace(/^\$\s*/, '');
  if (/^[1-9]\d{0,2}(\.\d{3})+(,\d{1,2})?$/.test(amount)) {
    return Number(amount.replaceAll('.', '').replace(',', '.'));
  }
  return /^\d+([.,]\d{1,2})?$/.test(amount) ? Number(amount.replace(',', '.')) : null;
}

/** With a space that does not break: the "$" never stays alone at the end of a line. */
export const moneyText = (amount: number): string =>
  `$\u00a0${(Number.isInteger(amount) ? whole : cents).format(amount)}`;

export const unitsText = (quantity: number): string =>
  `${whole.format(quantity)} ${Math.abs(quantity) === 1 ? 'unidad' : 'unidades'}`;

/** The whole date, for what is printed. */
export const dateText = (date: string): string =>
  new Date(date).toLocaleString('es-AR', { dateStyle: 'short', timeStyle: 'short', hour12: false });

/** "Hoy, 8:05", "Ayer, 23:59" or the day. The year only when it is another one. */
export function whenText(date: string, now = new Date()): string {
  const then = new Date(date);
  const time = `${then.getHours()}:${String(then.getMinutes()).padStart(2, '0')}`;
  const yesterday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1);
  if (then.toDateString() === now.toDateString()) {
    return `Hoy, ${time}`;
  }
  if (then.toDateString() === yesterday.toDateString()) {
    return `Ayer, ${time}`;
  }
  const day = `${then.getDate()}/${then.getMonth() + 1}`;
  return then.getFullYear() === now.getFullYear()
    ? `${day}, ${time}`
    : `${day}/${then.getFullYear()}, ${time}`;
}
