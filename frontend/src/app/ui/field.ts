import { Component, ElementRef, computed, input, model, viewChild } from '@angular/core';
import { Icon } from './icon';

let created = 0;

/** A box to write in, with its label, its help and its error always next to it. */
@Component({
  selector: 'app-field',
  imports: [Icon],
  template: `
    <label [for]="id">{{ label() }}</label>
    <input
      #box
      [id]="id"
      [type]="type()"
      [attr.autocomplete]="autocomplete()"
      [value]="value()"
      [attr.aria-invalid]="error() ? true : null"
      [attr.aria-describedby]="describedBy()"
      (input)="value.set(box.value)"
    />
    @if (error()) {
      <p class="error" [id]="id + '-error'"><app-icon name="alert" [size]="18" />{{ error() }}</p>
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
export class Field {
  readonly label = input.required<string>();
  readonly value = model('');
  readonly type = input<'text' | 'email' | 'password' | 'tel' | 'search'>('text');
  readonly autocomplete = input<string>();
  readonly help = input('');
  readonly error = input('');

  protected readonly id = `field-${++created}`;
  protected readonly describedBy = computed(() => {
    const ids = [this.error() && `${this.id}-error`, this.help() && `${this.id}-help`];
    return ids.filter((id) => id).join(' ') || null;
  });
  private readonly box = viewChild.required<ElementRef<HTMLInputElement>>('box');

  focus(): void {
    this.box().nativeElement.focus();
  }
}
