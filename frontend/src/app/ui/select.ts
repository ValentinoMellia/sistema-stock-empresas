import { Component, ElementRef, booleanAttribute, input, model, viewChild } from '@angular/core';
import { FormValueControl } from '@angular/forms/signals';
import { Icon } from './icon';

let created = 0;

export interface Option {
  value: string;
  label: string;
}

/** The list of the browser, which already works with the keyboard and in a phone, with its label. */
@Component({
  selector: 'app-select',
  imports: [Icon],
  template: `
    <label [for]="id" [class.only-read]="compact()">{{ label() }}</label>
    <select
      #box
      [id]="id"
      [attr.aria-invalid]="error() ? true : null"
      [attr.aria-describedby]="error() ? id + '-error' : null"
      (change)="value.set(box.value)"
    >
      @for (option of options(); track option.value) {
        <option [value]="option.value" [selected]="option.value === value()">
          {{ option.label }}
        </option>
      }
    </select>
    @if (error()) {
      <p [id]="id + '-error'"><app-icon name="alert" [size]="18" />{{ error() }}</p>
    }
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
    select[aria-invalid] {
      border: 2px solid var(--bad-ink);
    }
    p {
      display: flex;
      gap: 6px;
      color: var(--bad-ink);
      font-size: 0.875rem;
    }
  `,
})
export class Select implements FormValueControl<string> {
  readonly label = input.required<string>();
  readonly options = input.required<Option[]>();
  readonly value = model('');
  /** Inside a table, whose heading already says it. */
  readonly compact = input(false, { transform: booleanAttribute });
  readonly error = input('');

  protected readonly id = `select-${++created}`;
  private readonly box = viewChild.required<ElementRef<HTMLSelectElement>>('box');

  focus(): void {
    this.box().nativeElement.focus();
  }
}
