import { Component, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Button } from './button';

export type PageStateKind = 'loading' | 'error' | 'not-allowed' | 'not-found';

/** What takes the place of a screen, or of its list, when there is nothing to show yet. */
@Component({
  selector: 'app-page-state',
  imports: [Button, RouterLink],
  template: `
    @switch (kind()) {
      @case ('loading') {
        <p role="status">Cargando...</p>
        <div class="rows" aria-hidden="true">
          <span></span>
          <span></span>
          <span></span>
          <span></span>
        </div>
      }
      @case ('error') {
        <h2 role="alert">No pudimos completar la operación. Probá de nuevo.</h2>
        <button appButton type="button" (click)="retry.emit()">Probar de nuevo</button>
      }
      @case ('not-allowed') {
        <h2>Tu rol no permite hacer esto.</h2>
        <p>Pedíselo a un supervisor o a un administrador.</p>
        <a appButton routerLink="/">Volver al inicio</a>
      }
      @case ('not-found') {
        <h2>No encontramos lo que buscás.</h2>
        <a appButton routerLink="/">Volver al inicio</a>
      }
    }
  `,
  styles: `
    :host {
      display: grid;
      gap: 14px;
      justify-items: start;
    }
    p {
      color: var(--muted);
    }
    .rows {
      display: grid;
      gap: 26px;
      width: 100%;
      padding: 13px 0;
    }
    span {
      height: 14px;
      border-radius: 7px;
      background: var(--line);
    }
  `,
})
export class PageState {
  readonly kind = input.required<PageStateKind>();
  readonly retry = output<void>();
}
