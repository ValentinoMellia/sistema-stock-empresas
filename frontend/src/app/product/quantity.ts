export const MOST_STOCK = 1_000_000;

/** Null if it is not a whole number, written without points. */
export const wholeNumber = (text: string): number | null =>
  /^\d+$/.test(text.trim()) ? Number(text) : null;
