import { HttpClient, HttpResourceRef } from '@angular/common/http';
import { inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';

/**
 * What can be done from a detail: which dialog is open, what the screen says afterwards, and
 * reading it again when it changed. It has to be created while the component is.
 */
export class DetailActions {
  private readonly http = inject(HttpClient);
  /** What another screen did, or could not do, before coming here. */
  private readonly brought = inject(Router).currentNavigation()?.extras.info as
    { notice?: string; warning?: string } | undefined;

  readonly notice = signal(this.brought?.notice);
  readonly warning = signal(this.brought?.warning);
  readonly dialog = signal<string | null>(null);

  /** The version that was in sight when the dialog was opened. */
  private seen?: number;
  private changed = false;

  constructor(
    private readonly item: HttpResourceRef<{ version: number } | undefined>,
    private readonly address: () => string,
  ) {}

  ask(dialog: string): void {
    this.forget();
    this.seen = this.item.value()?.version;
    this.dialog.set(dialog);
  }

  done(notice: string): void {
    this.notice.set(notice);
    this.readAgain();
  }

  outdated(warning: string): void {
    this.warning.set(warning);
    this.readAgain();
  }

  close(uncertain: boolean): void {
    this.dialog.set(null);
    if (this.changed || uncertain) {
      this.changed = false;
      this.item.reload();
    }
  }

  forget(): void {
    this.notice.set(undefined);
    this.warning.set(undefined);
  }

  /**
   * With a dialog open it waits until it closes: the new data would change what the person is
   * looking at while it leaves, and an error would take the screen away with the dialog in it.
   */
  private readAgain(): void {
    if (this.dialog()) {
      this.changed = true;
    } else {
      this.item.reload();
    }
  }

  /** Only over what this person saw: if it changed since then, the server refuses it. */
  send<T>(action: string, body: object = {}, headers?: Record<string, string>): Promise<T> {
    const version = this.dialog() ? this.seen : this.item.value()?.version;
    const url = `${this.address()}/${action}`;
    return firstValueFrom(this.http.post<T>(url, { ...body, version }, { headers }));
  }
}
