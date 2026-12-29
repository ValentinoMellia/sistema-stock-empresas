import { HttpClient } from '@angular/common/http';
import { Directive, computed, inject, input, output, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf, mayBeDone } from '../core/api-error.model';
import { GENERAL_MESSAGE, errorMessage } from '../core/error-messages';
import { Product } from './product.model';

/** What the four dialogs of a product share. */
@Directive()
export abstract class ProductDialog {
  readonly product = input.required<Product>();
  /** What was done, in words for the person. */
  readonly saved = output<string>();
  /** Another person changed the product meanwhile: this is how it is now. */
  readonly refreshed = output<Product>();
  /** True if nobody knows whether something was done: the answer was lost. */
  readonly closed = output<boolean>();

  protected readonly http = inject(HttpClient);
  protected readonly address = computed(() => `/api/v1/products/${this.product().id}`);
  protected readonly open = signal(true);
  protected readonly error = signal('');

  protected uncertain = false;

  protected explain(error: unknown): string {
    // BUSY only speaks for this attempt: the one before may have been saved.
    const text =
      this.uncertain && apiErrorOf(error)?.code === 'BUSY' ? GENERAL_MESSAGE : errorMessage(error);
    this.uncertain ||= mayBeDone(error);
    return text;
  }

  protected finish(notice: string): void {
    this.open.set(false);
    this.saved.emit(notice);
  }

  protected async refresh(): Promise<Product | undefined> {
    try {
      const latest = await firstValueFrom(this.http.get<Product>(this.address()));
      this.refreshed.emit(latest);
      return latest;
    } catch (error) {
      this.error.set(this.explain(error));
      return undefined;
    }
  }
}
