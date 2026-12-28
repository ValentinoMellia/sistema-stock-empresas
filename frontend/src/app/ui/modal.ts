import {
  Component,
  ElementRef,
  afterRenderEffect,
  input,
  model,
  output,
  viewChild,
} from '@angular/core';

let created = 0;

/**
 * Uses the dialog of the browser, which keeps the focus inside, closes with Escape and gives the
 * focus back to the button that opened it. The buttons of the screen go with the "actions" attribute.
 */
@Component({
  selector: 'app-modal',
  template: `
    <dialog
      #dialog
      [attr.aria-labelledby]="headingId"
      [attr.closedby]="busy() ? 'none' : null"
      (cancel)="busy() && $event.preventDefault()"
      (close)="open.set(false); closed.emit()"
    >
      <h2 [id]="headingId">{{ heading() }}</h2>
      <ng-content />
      <div class="actions"><ng-content select="[actions]" /></div>
    </dialog>
  `,
  styles: `
    dialog {
      width: min(520px, 100% - 32px);
      padding: 24px;
      border: 0;
      border-radius: var(--radius);
      color: var(--ink);
    }
    dialog::backdrop {
      background: var(--veil);
    }
    h2 {
      margin-bottom: 14px;
      font-size: 1.25rem;
    }
    .actions {
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: 10px;
      margin-top: 20px;
    }
    @media (max-width: 767px) {
      .actions {
        display: grid;
        justify-content: stretch;
      }
    }
  `,
})
export class Modal {
  readonly heading = input.required<string>();
  readonly open = model(false);
  /** It is saving: closing now would look like cancelling something that is being done. */
  readonly busy = input(false);
  /** Already closed, and with the focus back where it was: now it can be removed. */
  readonly closed = output<void>();

  protected readonly headingId = `modal-${++created}`;
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  constructor() {
    afterRenderEffect(() => {
      const dialog = this.dialog().nativeElement;
      if (this.open() && !dialog.open) {
        dialog.showModal();
      } else if (!this.open() && dialog.open) {
        dialog.close();
      }
    });
  }
}
