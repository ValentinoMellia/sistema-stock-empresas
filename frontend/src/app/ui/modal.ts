import {
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  afterRenderEffect,
  inject,
  input,
  model,
  output,
  signal,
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
      (cancel)="keepWhileBusy($event)"
      (close)="leave(dialog)"
    >
      <h2 [id]="headingId">{{ heading() }}</h2>
      <ng-content />
      <div class="actions"><ng-content select="[actions]" /></div>
    </dialog>
    @if (leaving()) {
      <div class="shield" (mousedown)="$event.preventDefault()"></div>
    }
  `,
  styles: `
    dialog {
      width: min(520px, 100% - 32px);
      padding: 24px;
      border: 0;
      border-radius: var(--radius);
      color: var(--ink);
      /* A long name without spaces, in the heading or in a button, would push things out of it.
         It is inherited by everything inside, also by what the screens put there. */
      overflow-wrap: anywhere;
      box-shadow: 0 16px 40px rgb(31 29 29 / 25%);
      /* This is how it leaves: nothing inside what is closed, or closing, can be touched. */
      opacity: 0;
      transform: translateY(12px);
      pointer-events: none;
      transition:
        opacity 150ms ease-in,
        transform 150ms ease-in,
        overlay 150ms allow-discrete,
        display 150ms allow-discrete;
    }
    /* A closed dialog gets no clicks, whatever its style says, and neither does its backdrop:
       while it leaves, this keeps them from reaching the screen behind. */
    .shield {
      position: fixed;
      inset: 0;
      z-index: 1000;
    }
    dialog::backdrop {
      background-color: transparent;
      backdrop-filter: blur(0);
      transition:
        background-color 150ms ease-in,
        backdrop-filter 150ms ease-in,
        overlay 150ms allow-discrete,
        display 150ms allow-discrete;
    }
    dialog[open] {
      opacity: 1;
      transform: none;
      pointer-events: auto;
      transition-duration: 220ms;
      transition-timing-function: ease-out;
    }
    dialog[open]::backdrop {
      background-color: var(--veil);
      backdrop-filter: blur(6px);
      transition-duration: 220ms;
      transition-timing-function: ease-out;
    }
    /* Where it comes from when it opens. It has to go after the rules of [open]. */
    @starting-style {
      dialog[open] {
        opacity: 0;
        transform: translateY(12px);
      }
      dialog[open]::backdrop {
        background-color: transparent;
        backdrop-filter: blur(0);
      }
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
    @media (prefers-reduced-motion: reduce) {
      dialog,
      dialog::backdrop {
        transition: none;
      }
    }
  `,
})
export class Modal {
  readonly heading = input.required<string>();
  readonly open = model(false);
  /** It is saving: closing now would look like cancelling something that is being done. */
  readonly busy = input(false);
  /** Already closed, out of sight and with the focus back where it was: now it can be removed. */
  readonly closed = output<void>();

  protected readonly headingId = `modal-${++created}`;
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');
  private readonly destroyed = inject(DestroyRef);
  private exits = 0;
  protected readonly leaving = signal(false);

  constructor() {
    // Closing moves the focus away from a box, which would mark it as left by the person and show
    // its error while it fades. It is stopped on the way down, before it gets to the box.
    afterNextRender(() => {
      const dialog = this.dialog().nativeElement;
      const stopWhenClosed = (blur: Event) => !dialog.open && blur.stopPropagation();
      dialog.addEventListener('blur', stopWhenClosed, { capture: true });
    });
    afterRenderEffect(() => {
      const dialog = this.dialog().nativeElement;
      if (this.open() && !dialog.open) {
        dialog.showModal();
      } else if (!this.open() && dialog.open) {
        dialog.close();
      }
    });
  }

  /** In the template it would answer "false", which for Angular also means "do not close". */
  protected keepWhileBusy(escape: Event): void {
    if (this.busy()) {
      escape.preventDefault();
    }
  }

  /** The screen removes it when told: it is told after the exit, or it would not be seen. */
  protected async leave(dialog: HTMLDialogElement): Promise<void> {
    this.open.set(false);
    const exit = ++this.exits;
    // jsdom does not animate, and with reduced motion there is nothing to wait for.
    const animations = dialog.getAnimations?.({ subtree: true }) ?? [];
    if (animations.length) {
      this.leaving.set(true);
      await Promise.allSettled(animations.map((animation) => animation.finished));
    }
    // Meanwhile the screen may be gone, or the dialog may be closing again.
    if (this.destroyed.destroyed || exit !== this.exits) {
      return;
    }
    this.leaving.set(false);
    // It may have been opened again.
    if (!dialog.open) {
      this.closed.emit();
    }
  }
}
