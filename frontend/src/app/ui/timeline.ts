import { Component, input } from '@angular/core';

export interface Step {
  label: string;
  /** Who and when. A step without it has not happened yet. */
  detail?: string;
  reason?: string | null;
}

/** What happened, in order, and what is still missing. */
@Component({
  selector: 'app-timeline',
  template: `
    <h2>Qué pasó</h2>
    <ol>
      @for (step of steps(); track $index) {
        <li [class.missing]="!step.detail">
          <strong>{{ step.label }}</strong>
          <span>{{ step.detail ?? 'Todavía no' }}</span>
          @if (step.reason) {
            <span>«{{ step.reason }}»</span>
          }
        </li>
      }
    </ol>
  `,
  styles: `
    :host {
      display: grid;
      align-content: start;
      gap: 12px;
    }
    ol {
      display: grid;
      gap: 14px;
      margin: 0;
      padding: 0 0 0 18px;
      list-style: none;
    }
    li {
      position: relative;
      display: grid;
      overflow-wrap: anywhere;
    }
    li::before {
      content: '';
      position: absolute;
      top: 6px;
      left: -18px;
      width: 10px;
      height: 10px;
      border: 2px solid var(--primary);
      border-radius: 50%;
      background: var(--primary);
    }
    .missing::before {
      border-color: var(--control);
      background: var(--surface);
    }
    span {
      color: var(--muted);
      font-size: 0.875rem;
    }
  `,
})
export class Timeline {
  readonly steps = input.required<Step[]>();
}
