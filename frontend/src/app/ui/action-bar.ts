import { Component, input } from '@angular/core';

/**
 * Keeps the main button of a screen always in the same place: below on the right in a computer,
 * below and as wide as the screen in a phone. It has to be the last thing of the screen.
 */
@Component({
  selector: 'app-action-bar',
  template: `
    <p>{{ note() }}</p>
    <div><ng-content /></div>
  `,
  styles: `
    :host {
      position: sticky;
      bottom: var(--below, 0);
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 16px;
      min-height: 76px;
      margin: auto calc(-1 * var(--page-x, 0px)) calc(-1 * var(--page-y, 0px));
      padding: 10px var(--page-x, 0);
      border-top: 1px solid var(--line);
      background: var(--surface);
    }
    p {
      color: var(--muted);
      font-size: 0.875rem;
    }
    div {
      display: flex;
      gap: 10px;
    }
    @media (max-width: 767px) {
      :host {
        display: grid;
        align-items: stretch;
        justify-content: stretch;
        gap: 8px;
        min-height: 0;
      }
      p:empty {
        display: none;
      }
      /* Two buttons side by side when they fit: this is always in sight and takes room. */
      div {
        display: grid;
        grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
        gap: 8px;
      }
    }
  `,
})
export class ActionBar {
  readonly note = input('');
}
