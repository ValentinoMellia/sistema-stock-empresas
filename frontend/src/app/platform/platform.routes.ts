import { Routes } from '@angular/router';
import { RegisteredCompanies } from './registered-companies';

export const PLATFORM_ROUTES: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'companies' },
  {
    path: 'companies',
    title: 'Empresas registradas · Pedidos y stock',
    component: RegisteredCompanies,
  },
];
