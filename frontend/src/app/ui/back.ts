import { Component } from '@angular/core';
import { Icon } from './icon';

/** The way back to the screen above, always at the top. */
@Component({
  selector: 'a[appBack]',
  imports: [Icon],
  template: '<app-icon name="prev" [size]="18" /><ng-content />',
  styles: `
    :host {
      display: inline-flex;
      align-items: center;
      align-self: start;
      gap: 4px;
      min-height: var(--touch);
      color: var(--ink);
    }
  `,
})
export class Back {}
