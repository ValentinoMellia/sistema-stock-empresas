import { Routes } from '@angular/router';
import { MyNetwork } from '../network/my-network';
import { Team } from './team';

export const TEAM_ROUTES: Routes = [
  { path: '', title: 'Mi empresa · Pedidos y stock', component: Team },
  { path: 'network', title: 'Mi red · Pedidos y stock', component: MyNetwork },
];
