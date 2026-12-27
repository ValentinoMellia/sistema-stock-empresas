import { Component, input } from '@angular/core';
import { Tone } from './banner';

/** A state in few words. The words say it: the color only helps. */
@Component({
  selector: 'app-chip',
  host: { '[class]': 'tone()' },
  template: '<ng-content />',
  styles: `
    :host {
      display: inline-block;
      padding: 2px 10px;
      border-radius: 12px;
      background: var(--soft);
      color: var(--ink);
      font-size: 0.8125rem;
      font-weight: 700;
      white-space: nowrap;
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
export class Chip {
  readonly tone = input<Tone | 'plain'>('plain');
}
