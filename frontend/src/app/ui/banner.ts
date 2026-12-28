import { Component, computed, input } from '@angular/core';
import { Icon } from './icon';
import { IconName } from './icons';

export type Tone = 'ok' | 'info' | 'warn' | 'bad';

/** Says what happened and what to do. Its buttons, if any, go inside. */
@Component({
  selector: 'app-banner',
  imports: [Icon],
  host: { '[attr.role]': "urgent() ? 'alert' : 'status'", '[class]': 'tone()' },
  template: `
    <app-icon [name]="icon()" />
    <div>
      <strong>{{ heading() }}</strong>
      <ng-content />
    </div>
  `,
  styles: `
    :host {
      display: flex;
      gap: 12px;
      padding: 14px 16px;
      border-radius: var(--radius);
    }
    div {
      display: grid;
      gap: 4px;
      justify-items: start;
      /* A mail in the words would widen the page on a phone. */
      overflow-wrap: anywhere;
    }
    :host(.ok) {
      background: var(--ok-bg);
      color: var(--ok-ink);
    }
    :host(.info) {
      background: var(--info-bg);
      color: var(--info-ink);
    }
    :host(.warn) {
      background: var(--warn-bg);
      color: var(--warn-ink);
    }
    :host(.bad) {
      background: var(--bad-bg);
      color: var(--bad-ink);
    }
  `,
})
export class Banner {
  readonly tone = input.required<Tone>();
  readonly heading = input.required<string>();

  protected readonly urgent = computed(() => this.tone() === 'warn' || this.tone() === 'bad');
  protected readonly icon = computed<IconName>(() =>
    this.urgent() ? 'alert' : this.tone() === 'ok' ? 'check' : 'info',
  );
}
