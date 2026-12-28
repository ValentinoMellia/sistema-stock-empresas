import { Component } from '@angular/core';

/** Holds the place of the first screen until signing in exists (F02). */
@Component({
  selector: 'app-start',
  template: `
    <main>
      <h1>Pedidos y stock</h1>
      <p>Todavía no hay pantallas para mostrar.</p>
    </main>
  `,
  styles: `
    main {
      padding: 32px;
    }
  `,
})
export class Start {}
