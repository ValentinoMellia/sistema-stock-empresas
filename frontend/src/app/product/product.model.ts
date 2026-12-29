export interface Product {
  id: number;
  code: string;
  name: string;
  barcode: string | null;
  stock: number;
  reserved: number;
  available: number;
  price: number | null;
  published: boolean;
  /** Goes back when saving: it tells the server which version the person was looking at. */
  version: number;
}
