import { Routes } from '@angular/router';
import { EnterCode } from './account/enter-code';
import { ForgotPassword } from './account/forgot-password';
import { Invitation } from './account/invitation';
import { Register } from './account/register';
import { ResetPassword } from './account/reset-password';
import { SignIn } from './account/sign-in';
import { COMPANY_ROLES, allowOnly, companyHome, guestOnly, signedInOnly } from './core/guards';
import { Shell } from './core/shell';
import { Home } from './home/home';
import { More } from './home/more';
import { Landing } from './landing/landing';
import { NotFound } from './not-found';
import { ProductDetail } from './product/product-detail';
import { ProductForm } from './product/product-form';
import { StockList } from './product/stock-list';
import { PageState } from './ui/page-state';

// Angular replaces this name with "false" in the final build, which removes the page of the pieces.
declare const ngDevMode: unknown;

export const routes: Routes = [
  {
    path: '',
    pathMatch: 'full',
    title: 'Pedidos y stock',
    component: Landing,
    canActivate: [guestOnly],
  },
  {
    path: 'sign-in',
    title: 'Ingresar · Pedidos y stock',
    component: SignIn,
    canActivate: [guestOnly],
  },
  {
    path: 'sign-in/code',
    title: 'Código · Pedidos y stock',
    component: EnterCode,
    data: { purpose: 'two-factor' },
    canActivate: [guestOnly],
  },
  {
    path: 'forgot-password',
    title: 'Olvidé mi contraseña · Pedidos y stock',
    component: ForgotPassword,
    canActivate: [guestOnly],
  },
  {
    path: 'forgot-password/code',
    title: 'Contraseña nueva · Pedidos y stock',
    component: ResetPassword,
    canActivate: [guestOnly],
  },
  {
    path: 'register',
    title: 'Registrar la empresa · Pedidos y stock',
    component: Register,
    canActivate: [guestOnly],
  },
  {
    path: 'confirm-email',
    title: 'Confirmar el mail · Pedidos y stock',
    component: EnterCode,
    data: { purpose: 'email' },
    canActivate: [guestOnly],
  },
  // Without guestOnly: it would lose the token of whoever opens it with another account open.
  { path: 'invitation', title: 'Invitación · Pedidos y stock', component: Invitation },
  ...(ngDevMode
    ? [{ path: 'pieces', loadComponent: () => import('./pieces/pieces').then((m) => m.Pieces) }]
    : []),
  {
    // Outside the frame: the menu is not printed.
    path: 'shipments/:id/note',
    canActivate: [signedInOnly, allowOnly(...COMPANY_ROLES)],
    loadChildren: async () => (await import('./shipment/shipment.routes')).DELIVERY_NOTE_ROUTES,
  },
  {
    path: '',
    component: Shell,
    canActivate: [signedInOnly],
    children: [
      {
        path: 'home',
        title: 'Tareas · Pedidos y stock',
        component: Home,
        canActivate: [companyHome],
      },
      {
        path: 'more',
        title: 'Más · Pedidos y stock',
        component: More,
        canActivate: [allowOnly(...COMPANY_ROLES)],
      },
      {
        path: 'stock',
        canActivate: [allowOnly(...COMPANY_ROLES)],
        children: [
          { path: '', title: 'Stock · Pedidos y stock', component: StockList },
          { path: 'new', title: 'Producto nuevo · Pedidos y stock', component: ProductForm },
          { path: ':id', title: 'Producto · Pedidos y stock', component: ProductDetail },
          { path: ':id/edit', title: 'Editar producto · Pedidos y stock', component: ProductForm },
        ],
      },
      // The rest of the screens are asked for when somebody goes there.
      {
        path: 'companies',
        canActivate: [allowOnly(...COMPANY_ROLES)],
        loadChildren: async () => (await import('./purchase/purchase.routes')).COMPANY_ROUTES,
      },
      {
        path: 'purchases',
        canActivate: [allowOnly(...COMPANY_ROLES)],
        loadChildren: async () => (await import('./purchase/purchase.routes')).PURCHASE_ROUTES,
      },
      {
        path: 'shipments',
        canActivate: [allowOnly(...COMPANY_ROLES)],
        loadChildren: async () => (await import('./shipment/shipment.routes')).SHIPMENT_ROUTES,
      },
      {
        path: 'news',
        canActivate: [allowOnly(...COMPANY_ROLES)],
        loadChildren: async () => (await import('./network/news.routes')).NEWS_ROUTES,
      },
      {
        path: 'activity',
        title: 'Actividad · Pedidos y stock',
        canActivate: [allowOnly('SUPERVISOR', 'ADMIN')],
        loadComponent: async () => (await import('./activity/activity')).Activity,
      },
      {
        path: 'team',
        canActivate: [allowOnly('ADMIN')],
        loadChildren: async () => (await import('./team/team.routes')).TEAM_ROUTES,
      },
      {
        path: 'platform',
        canActivate: [allowOnly('PLATFORM_ADMIN')],
        loadChildren: async () => (await import('./platform/platform.routes')).PLATFORM_ROUTES,
      },
      {
        path: 'account',
        title: 'Mi cuenta · Pedidos y stock',
        loadComponent: async () => (await import('./account/my-account')).MyAccount,
      },
      {
        path: 'not-allowed',
        title: 'Sin permiso · Pedidos y stock',
        component: PageState,
        data: { kind: 'not-allowed' },
      },
    ],
  },
  { path: '**', title: 'No encontrado · Pedidos y stock', component: NotFound },
];
