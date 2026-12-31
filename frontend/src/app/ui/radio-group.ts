import {
  Component,
  ElementRef,
  booleanAttribute,
  computed,
  input,
  model,
  output,
  viewChildren,
} from '@angular/core';
import { FormValueControl, ValidationError } from '@angular/forms/signals';
import { Icon } from './icon';
import { Option } from './select';

let created = 0;

/** To choose one of a few, all in sight. */
@Component({
  selector: 'app-radio-group',
  imports: [Icon],
  template: `
    <fieldset [attr.aria-describedby]="message() ? id + '-error' : null">
      <legend>{{ label() }}</legend>
      @for (option of options(); track option.value) {
        <label>
          <input
            #radio
            type="radio"
            [name]="id"
            [value]="option.value"
            [checked]="option.value === value()"
            [attr.autofocus]="focusChecked() && option.value === value() ? '' : null"
            (change)="value.set(option.value)"
            (blur)="touch.emit()"
          />
          {{ option.label }}
        </label>
      }
      @if (message()) {
        <p [id]="id + '-error'"><app-icon name="alert" [size]="18" />{{ message() }}</p>
      }
    </fieldset>
  `,
  styles: `
    fieldset {
      margin: 0;
      padding: 0;
      border: 0;
    }
    legend {
      padding: 0;
      font-size: 0.875rem;
      font-weight: 700;
    }
    label {
      display: flex;
      align-items: center;
      gap: 10px;
      min-height: var(--touch);
      padding: 4px 0;
    }
    input {
      flex-shrink: 0;
      width: 20px;
      height: 20px;
      margin: 0;
      accent-color: var(--ink);
    }
    p {
      display: flex;
      gap: 6px;
      color: var(--bad-ink);
      font-size: 0.875rem;
    }
  `,
})
export class RadioGroup implements FormValueControl<string> {
  readonly label = input.required<string>();
  readonly options = input.required<Option[]>();
  readonly value = model('');
  readonly errors = input<readonly ValidationError.WithOptionalFieldTree[]>([]);
  readonly touched = input(false);
  readonly touch = output<void>();
  /** In a dialog, opens with the focus on the chosen one instead of on the first. */
  readonly focusChecked = input(false, { transform: booleanAttribute });

  protected readonly id = `radio-${++created}`;
  protected readonly message = computed(() => (this.touched() && this.errors()[0]?.message) || '');
  private readonly radios = viewChildren<ElementRef<HTMLInputElement>>('radio');

  focus(): void {
    this.radios()[0].nativeElement.focus();
  }
}
