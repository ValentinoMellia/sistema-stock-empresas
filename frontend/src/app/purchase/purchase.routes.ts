import { Routes } from '@angular/router';
import { CompanyList } from './company-list';
import { MakePurchase } from './make-purchase';
import { PurchaseDetail } from './purchase-detail';
import { PurchaseList } from './purchase-list';

export const COMPANY_ROUTES: Routes = [
  { path: '', title: 'Empresas · Pedidos y stock', component: CompanyList },
  { path: ':companyId', title: 'Hacer un pedido · Pedidos y stock', component: MakePurchase },
];

export const PURCHASE_ROUTES: Routes = [
  { path: '', title: 'Pedidos · Pedidos y stock', component: PurchaseList },
  { path: ':id', title: 'Pedido · Pedidos y stock', component: PurchaseDetail },
  {
    path: ':purchaseId/edit',
    title: 'Modificar un pedido · Pedidos y stock',
    component: MakePurchase,
  },
];
