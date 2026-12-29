import { Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { errorMessage } from '../core/error-messages';
import { Button } from './button';

export type PageStateKind = 'loading' | 'not-allowed' | 'not-found';

const LAYOUT = `
  :host {
    display: grid;
    gap: 14px;
    justify-items: start;
  }
`;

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
  styles: [
    LAYOUT,
    `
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
  ],
})
export class PageState {
  readonly kind = input.required<PageStateKind>();
}

/** The same place when it could not be read. Apart, so the compiler asks every screen for the error. */
@Component({
  selector: 'app-page-error',
  imports: [Button],
  template: `
    <h2 role="alert">{{ message() }}</h2>
    <button appButton type="button" (click)="retry.emit()">Probar de nuevo</button>
  `,
  styles: LAYOUT,
})
export class PageError {
  readonly error = input.required<unknown>();
  readonly retry = output<void>();
  protected readonly message = computed(() => errorMessage(this.error()));
}
