import { Component, booleanAttribute, input } from '@angular/core';
import { Icon } from './icon';
import { IconName } from './icons';

/**
 * What a screen or a list shows when it has nothing: in the middle of the free space, with a place
 * below for what the person can do.
 */
@Component({
  selector: 'app-empty-state',
  imports: [Icon],
  template: `
    <app-icon [name]="icon()" [size]="44" />
    @if (inSection()) {
      <p class="heading">{{ heading() }}</p>
    } @else {
      <h2 class="heading">{{ heading() }}</h2>
    }
    @if (explanation()) {
      <p>{{ explanation() }}</p>
    }
    <ng-content />
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      gap: 10px;
      padding: 32px 0;
      color: var(--muted);
      text-align: center;
    }
    /* With nothing but the action bar below, it takes the middle of the free space. */
    :host(:has(+ app-action-bar)),
    :host(:last-child) {
      flex: 1;
    }
    .heading {
      color: var(--ink);
      font-size: 1.125rem;
      font-weight: 700;
    }
  `,
})
export class EmptyState {
  readonly icon = input.required<IconName>();
  readonly heading = input.required<string>();
  readonly explanation = input('');
  /** Inside a section that already has its heading, the title is not another one. */
  readonly inSection = input(false, { transform: booleanAttribute });
}
