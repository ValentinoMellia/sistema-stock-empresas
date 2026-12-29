import { Component, effect, inject, input, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { Subject, debounceTime, filter } from 'rxjs';
import { Field } from './field';
import { searchText } from './list-page';

/** Searches in a list while the person types. What is searched lives in the address, as "q". */
@Component({
  selector: 'app-search-box',
  imports: [Field],
  template: `
    <app-field type="search" [label]="label()" [value]="text()" (valueChange)="type($event)" />
  `,
})
export class SearchBox {
  readonly label = input.required<string>();
  /** What the address says. */
  readonly q = input.required<string>();

  private readonly router = inject(Router);
  /** It runs ahead of the address while the person types. */
  protected readonly text = signal('');
  /** A null forgets what was waiting. */
  private readonly typed = new Subject<string | null>();
  private sent?: string;
  private readonly field = viewChild.required(Field);

  constructor() {
    this.typed
      .pipe(
        debounceTime(300),
        filter((text) => text !== null),
        takeUntilDestroyed(),
      )
      .subscribe((text) => this.search(searchText(text)));
    effect(() => {
      const q = this.q();
      // The search of this box coming back: writing it again would erase what was typed since.
      if (q !== this.sent) {
        this.reset(q);
      }
      this.sent = undefined;
    });
  }

  focus(): void {
    this.field().focus();
  }

  /** Leaves the box with this text and forgets what was waiting to be searched. */
  reset(text: string): void {
    this.text.set(text);
    this.typed.next(null);
  }

  protected type(text: string): void {
    this.text.set(text);
    this.typed.next(text);
  }

  private search(q: string): void {
    if (q !== this.q()) {
      this.sent = q;
      this.router.navigate([], {
        queryParams: { q: q || null, page: null },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      });
    }
  }
}
