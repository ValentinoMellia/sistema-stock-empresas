/** The last digit of a CUIT is worked out from the others, as in a barcode. */
export function cuitProblem(cuit: string): string {
  if (!/^\d{11}$/.test(cuit)) {
    return 'Tiene que tener 11 números.';
  }
  const weights = [5, 4, 3, 2, 7, 6, 5, 4, 3, 2];
  const sum = weights.reduce((total, weight, i) => total + weight * Number(cuit[i]), 0);
  // It gives 10 for some numbers that are never used: no last digit fits them.
  return (11 - (sum % 11)) % 11 === Number(cuit[10]) ? '' : 'El último número no coincide.';
}

/** With its marks, as people read it: 20-12345678-6. */
export const cuitText = (cuit: string) => cuit.replace(/^(\d{2})(\d{8})(\d)$/, '$1-$2-$3');
