export interface Company {
  id: number;
  name: string;
  type: string;
  delivers: boolean;
}

const TYPES = new Map([
  ['MANUFACTURER', 'Fábrica'],
  ['DISTRIBUTOR', 'Distribuidor'],
  ['SUBDISTRIBUTOR', 'Subdistribuidor'],
  ['RETAILER', 'Comercio'],
]);

export const COMPANY_TYPES = [...TYPES].map(([value, label]) => ({ value, label }));

export const companyType = (type: string): string => TYPES.get(type) ?? 'Empresa';
