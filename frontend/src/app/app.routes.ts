import { Routes } from '@angular/router';
import { PageState } from './ui/page-state';
import { Start } from './start';

// Angular replaces this name with "false" in the final build, which removes the page of the pieces.
declare const ngDevMode: unknown;

export const routes: Routes = [
  { path: '', component: Start },
  ...(ngDevMode
    ? [{ path: 'pieces', loadComponent: () => import('./pieces/pieces').then((m) => m.Pieces) }]
    : []),
  { path: '**', component: PageState, data: { kind: 'not-found' } },
];
