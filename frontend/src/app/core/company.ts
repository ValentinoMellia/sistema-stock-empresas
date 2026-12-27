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

export const companyType = (type: string): string => TYPES.get(type) ?? 'Empresa';
