import { Routes } from '@angular/router';
import { allowOnly } from '../core/guards';
import { MyNetworks } from './my-networks';
import { News } from './news';

export const NEWS_ROUTES: Routes = [
  { path: '', title: 'Novedades · Pedidos y stock', component: News },
  {
    path: 'networks',
    title: 'Mis redes · Pedidos y stock',
    component: MyNetworks,
    canActivate: [allowOnly('ADMIN')],
  },
];
