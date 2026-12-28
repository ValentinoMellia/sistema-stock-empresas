import { signal } from '@angular/core';

/** The answer was lost: what they see now is the truth, whatever it is. */
export const UNCERTAIN = 'No sabemos si se hizo. Mirá cómo quedó.';

/** What can be done with a row of a list: the dialog that asks, what it says after, and reading again. */
export class ListActions<T> {
  /** The row whose dialog is open. */
  readonly chosen = signal<T | null>(null);
  readonly notice = signal('');
  readonly warning = signal('');
  private done = '';

  constructor(private readonly readAgain: () => void) {}

  ask(row: T): void {
    this.forget();
    this.chosen.set(row);
  }

  forget(): void {
    this.notice.set('');
    this.warning.set('');
  }

  /** It is shown when the dialog is closed and gave the focus back. */
  finish(notice: string): void {
    this.done = notice;
  }

  closed(uncertain: boolean): void {
    this.chosen.set(null);
    if (!this.done && !this.warning() && !uncertain) {
      return;
    }
    if (!this.done && !this.warning()) {
      this.warning.set(UNCERTAIN);
    }
    this.notice.set(this.done);
    this.done = '';
    this.readAgain();
  }
}
