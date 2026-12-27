import { Routes } from '@angular/router';
import { DeliveryNote } from './delivery-note';
import { NewShipment } from './new-shipment';
import { ShipmentDetail } from './shipment-detail';
import { ShipmentList } from './shipment-list';

export const SHIPMENT_ROUTES: Routes = [
  { path: '', title: 'Envíos · Pedidos y stock', component: ShipmentList },
  { path: 'new', title: 'Envío sin pedido · Pedidos y stock', component: NewShipment },
  { path: ':id', title: 'Envío · Pedidos y stock', component: ShipmentDetail },
];

/** Outside the frame: the menu is not printed. */
export const DELIVERY_NOTE_ROUTE = {
  path: 'shipments/:id/note',
  title: 'Remito · Pedidos y stock',
  component: DeliveryNote,
};
