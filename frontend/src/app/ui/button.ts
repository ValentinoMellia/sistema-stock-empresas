import { Component, booleanAttribute, input } from '@angular/core';

/**
 * Dresses a real button or link, so the keyboard and the forms work as in any page.
 * While it is working it cannot be pressed again: that stops the double click. Only for buttons,
 * because a link cannot be turned off.
 */
@Component({
  selector: 'button[appButton], a[appButton]',
  host: {
    '[class.secondary]': "appButton() === 'secondary'",
    '[class.danger]': 'danger()',
    '[attr.disabled]': "disabled() || working() ? '' : null",
  },
  template: '<ng-content />',
  styles: `
    :host {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      text-align: center;
      min-height: var(--touch);
      padding: 0 20px;
      border: 1px solid transparent;
      border-radius: var(--radius);
      background: var(--primary);
      color: var(--on-primary);
      font-weight: 700;
      text-decoration: none;
      cursor: pointer;
    }
    :host(.danger) {
      background: var(--bad-ink);
    }
    :host(.secondary) {
      border-color: var(--control);
      background: var(--surface);
      color: var(--ink);
    }
    :host(.secondary.danger) {
      border-color: var(--bad-ink);
      color: var(--bad-ink);
    }
    :host([disabled]) {
      border-color: transparent;
      background: var(--line);
      color: var(--muted);
      cursor: default;
    }
  `,
})
export class Button {
  readonly appButton = input<'' | 'secondary'>('');
  readonly danger = input(false, { transform: booleanAttribute });
  readonly disabled = input(false, { transform: booleanAttribute });
  readonly working = input(false, { transform: booleanAttribute });
}
