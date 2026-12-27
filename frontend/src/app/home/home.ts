import { Component, inject } from '@angular/core';
import { Session } from '../core/session';

/** Holds the first place until the home screen exists (F11). */
@Component({
  selector: 'app-home',
  template: `
    <h1>Hola, {{ user()?.name }}</h1>
    <p>Todavía no hay pantallas para mostrar.</p>
  `,
})
export class Home {
  protected readonly user = inject(Session).user;
}
