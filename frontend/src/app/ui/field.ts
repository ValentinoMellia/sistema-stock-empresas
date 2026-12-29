import {
  Component,
  ElementRef,
  booleanAttribute,
  computed,
  input,
  model,
  output,
  viewChild,
} from '@angular/core';
import { FormValueControl, ValidationError } from '@angular/forms/signals';
import { Icon } from './icon';

let created = 0;

/**
 * A box to write in, with its label, its help and its error always next to it.
 * With [formField] it receives its value and its errors from a form.
 */
@Component({
  selector: 'app-field',
  imports: [Icon],
  template: `
    <label [for]="id" [class.only-read]="compact()">{{ label() }}</label>
    <input
      #box
      [id]="id"
      [type]="type()"
      [disabled]="disabled()"
      [attr.inputmode]="numeric() ? 'numeric' : decimal() ? 'decimal' : null"
      [attr.autocomplete]="autocomplete()"
      [value]="value()"
      [attr.aria-invalid]="message() ? true : null"
      [attr.aria-describedby]="describedBy()"
      (input)="write(box)"
      (blur)="leave(box)"
    />
    @if (message()) {
      <p class="error" [id]="id + '-error'"><app-icon name="alert" [size]="18" />{{ message() }}</p>
    }
    @if (help()) {
      <p class="help" [id]="id + '-help'">{{ help() }}</p>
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
    input {
      width: 100%;
      height: var(--touch);
      padding: 0 12px;
      border: 1px solid var(--control);
      border-radius: var(--radius);
      background: var(--surface);
      color: var(--ink);
    }
    input[aria-invalid] {
      border: 2px solid var(--bad-ink);
    }
    p {
      font-size: 0.875rem;
    }
    .error {
      display: flex;
      gap: 6px;
      color: var(--bad-ink);
    }
    .help {
      color: var(--muted);
    }
  `,
})
export class Field implements FormValueControl<string> {
  readonly label = input.required<string>();
  readonly value = model('');
  readonly type = input<'text' | 'email' | 'password' | 'tel' | 'search' | 'date'>('text');
  readonly autocomplete = input<string>();
  /** Opens the numbers keyboard in a phone. */
  readonly numeric = input(false, { transform: booleanAttribute });
  /** The same, with the comma. */
  readonly decimal = input(false, { transform: booleanAttribute });
  /** Inside a table, whose heading already says it. */
  readonly compact = input(false, { transform: booleanAttribute });
  readonly help = input('');
  readonly error = input('');
  readonly errors = input<readonly ValidationError.WithOptionalFieldTree[]>([]);
  readonly touched = input(false);
  readonly disabled = input(false);
  readonly touch = output<void>();

  protected readonly id = `field-${++created}`;
  /** The errors of a form wait until the person leaves the box: nobody likes to be corrected while typing. */
  protected readonly message = computed(
    () => this.error() || (this.touched() && this.errors()[0]?.message) || '',
  );
  protected readonly describedBy = computed(() => {
    const ids = [this.message() && `${this.id}-error`, this.help() && `${this.id}-help`];
    return ids.filter((id) => id).join(' ') || null;
  });
  private readonly box = viewChild.required<ElementRef<HTMLInputElement>>('box');

  /** A date that is half written has no value: giving that back would erase the rest of it. */
  protected write({ value, validity }: HTMLInputElement): void {
    if (this.type() !== 'date' || !validity.badInput) {
      this.value.set(value);
    }
  }

  protected leave({ validity }: HTMLInputElement): void {
    if (this.type() === 'date' && validity.badInput) {
      this.value.set('');
    }
    this.touch.emit();
  }

  focus(): void {
    this.box().nativeElement.focus();
  }
}
