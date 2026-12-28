import { Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { Session } from './core/session';
import { PageState } from './ui/page-state';

@Component({
  selector: 'app-root',
  imports: [PageState, RouterOutlet],
  template: `
    @if (session.unreachable()) {
      <main><app-page-state kind="error" (retry)="session.ask()" /></main>
    }
    <router-outlet />
  `,
  styles: `
    main {
      padding: 32px;
    }
  `,
})
export class App {
  protected readonly session = inject(Session);
}
