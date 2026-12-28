import { Component, input, model } from '@angular/core';
import { FormValueControl } from '@angular/forms/signals';

let created = 0;

export interface Option {
  value: string;
  label: string;
}

/** The list of the browser, which already works with the keyboard and in a phone, with its label. */
@Component({
  selector: 'app-select',
  template: `
    <label [for]="id">{{ label() }}</label>
    <select #box [id]="id" (change)="value.set(box.value)">
      @for (option of options(); track option.value) {
        <option [value]="option.value" [selected]="option.value === value()">
          {{ option.label }}
        </option>
      }
    </select>
  `,
  styles: `
    :host {
      display: grid;
      gap: 6px;
    }
    label {
      font-size: 0.875rem;
      font-weight: 700;
    }
    select {
      width: 100%;
      height: var(--touch);
      padding: 0 12px;
      border: 1px solid var(--control);
      border-radius: var(--radius);
      background: var(--surface);
      color: var(--ink);
    }
  `,
})
export class Select implements FormValueControl<string> {
  readonly label = input.required<string>();
  readonly options = input.required<Option[]>();
  readonly value = model('');

  protected readonly id = `select-${++created}`;
}
