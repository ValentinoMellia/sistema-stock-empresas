import { Routes } from '@angular/router';
import { CountShipment } from './count-shipment';
import { DeliveryNote } from './delivery-note';
import { NewShipment } from './new-shipment';
import { ShipmentDetail } from './shipment-detail';
import { ShipmentList } from './shipment-list';

export const SHIPMENT_ROUTES: Routes = [
  { path: '', title: 'Envíos · Pedidos y stock', component: ShipmentList },
  { path: 'new', title: 'Envío sin pedido · Pedidos y stock', component: NewShipment },
  { path: ':id', title: 'Envío · Pedidos y stock', component: ShipmentDetail },
  { path: ':id/count', title: 'Contar un envío · Pedidos y stock', component: CountShipment },
];

export const DELIVERY_NOTE_ROUTES: Routes = [
  { path: '', title: 'Remito · Pedidos y stock', component: DeliveryNote },
];
