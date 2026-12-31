import { Component, DOCUMENT, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { Session } from './core/session';
import { Button } from './ui/button';
import { PageError } from './ui/page-state';
import { TakeFocus } from './ui/take-focus';

@Component({
  selector: 'app-root',
  imports: [Button, PageError, RouterOutlet, TakeFocus],
  template: `
    @if (session.unreachable(); as error) {
      <main><app-page-error [error]="error" (retry)="session.ask()" /></main>
    }
    @if (session.replacedBy(); as other) {
      <main>
        <h1 appTakeFocus role="alert">
          Ahora está conectado {{ other.name }}{{ other.company ? ', de ' + other.company : '' }}.
        </h1>
        <p>
          Ingresó desde otra pestaña de este navegador. Lo que no se había guardado acá se perdió.
        </p>
        <!-- Not a routerLink: loading the web again leaves nothing of the previous person. -->
        <a appButton href="/home">Seguir como {{ other.name }}</a>
      </main>
    } @else {
      <router-outlet />
    }
  `,
  host: {
    '(window:focus)': 'session.checkPerson()',
    '(document:visibilitychange)': 'seenAgain()',
  },
  styles: `
    main {
      display: grid;
      gap: 14px;
      justify-items: start;
      padding: 32px;
    }
  `,
})
export class App {
  protected readonly session = inject(Session);
  private readonly document = inject(DOCUMENT);

  protected seenAgain(): void {
    if (this.document.visibilityState === 'visible') {
      this.session.checkPerson();
    }
  }
}
