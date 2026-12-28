/** The last digit of a barcode is worked out from the others, so it catches almost any typing mistake. */
export function barcodeProblem(barcode: string): string {
  if (!/^(\d{8}|\d{12,14})$/.test(barcode)) {
    return 'Tiene que tener 8, 12, 13 o 14 números.';
  }
  const digits = [...barcode].map(Number).reverse();
  // From the right: the last digit counts once, the next one three times, and so on.
  const sum = digits.reduce((total, digit, i) => total + digit * (i % 2 === 0 ? 1 : 3), 0);
  return sum % 10 === 0 ? '' : 'El último número no coincide. Revisalo en el envase.';
}
