import { HttpClient, HttpErrorResponse, httpResource } from '@angular/common/http';
import { Component, computed, inject, input, linkedSignal, signal } from '@angular/core';
import {
  FormField,
  FormRoot,
  TreeValidationResult,
  form,
  maxLength,
  required,
  validate,
} from '@angular/forms/signals';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
import { ActionBar } from '../ui/action-bar';
import { Back } from '../ui/back';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';
import { PageState } from '../ui/page-state';
import { barcodeProblem } from './barcode';
import { Product } from './product.model';

const ADDRESS = '/api/v1/products';
const MOST_STOCK = 1_000_000;

const toForm = (product?: Product) => ({
  code: product?.code ?? '',
  name: product?.name ?? '',
  barcode: product?.barcode ?? '',
  initialStock: '',
});

/** Creates a product, or edits the one of the address. */
@Component({
  selector: 'app-product-form',
  imports: [ActionBar, Back, Banner, Button, Field, FormField, FormRoot, PageState, RouterLink],
  templateUrl: './product-form.html',
  styleUrl: './product-form.css',
})
export class ProductForm {
  readonly id = input<string>();

  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly address = computed(() => `${ADDRESS}/${encodeURIComponent(this.id() ?? '')}`);

  protected readonly saved = httpResource<Product>(() => (this.id() ? this.address() : undefined));
  private readonly product = computed(() =>
    this.saved.hasValue() ? this.saved.value() : undefined,
  );
  private readonly version = linkedSignal(() => this.product()?.version);
  /** An address that is not a number gives a 400: for the person it is the same, it does not exist. */
  protected readonly missing = computed(() =>
    [400, 404].includes((this.saved.error() as HttpErrorResponse | undefined)?.status ?? 0),
  );

  protected readonly error = signal('');
  /** What someone else saved while this person was writing. */
  protected readonly latest = signal<Product | null>(null);
  private readonly data = linkedSignal(() => toForm(this.product()));
  protected readonly productForm = form(
    this.data,
    (product) => {
      required(product.code, { message: 'Escribí un código.' });
      maxLength(product.code, 40, { message: 'Puede tener hasta 40 caracteres.' });
      required(product.name, { message: 'Escribí el nombre.' });
      maxLength(product.name, 160, { message: 'Puede tener hasta 160 caracteres.' });
      validate(product.barcode, ({ value }) => {
        const message = value().trim() && barcodeProblem(value().trim());
        return message ? { kind: 'barcode', message } : undefined;
      });
      validate(product.initialStock, ({ value }) => {
        const text = value().trim();
        if (!/^\d*$/.test(text)) {
          return { kind: 'stock', message: 'Escribí un número entero, sin puntos ni comas.' };
        }
        return Number(text) > MOST_STOCK
          ? { kind: 'stock', message: 'Puede ser hasta 1.000.000.' }
          : undefined;
      });
    },
    { submission: { action: () => this.save(), onInvalid: focusFirstError } },
  );

  protected takeLatest(product: Product): void {
    this.data.set(toForm(product));
    this.productForm().reset();
    this.latest.set(null);
  }

  private async save(): Promise<TreeValidationResult> {
    const { initialStock, ...rest } = this.productForm().value();
    const product = { ...rest, barcode: rest.barcode.trim() || null };
    this.error.set('');
    this.latest.set(null);
    try {
      const saved = await firstValueFrom(
        this.id()
          ? this.http.put<Product>(this.address(), { ...product, version: this.version() })
          : this.http.post<Product>(ADDRESS, { ...product, initialStock: Number(initialStock) }),
      );
      await this.router.navigate(['/stock'], {
        queryParamsHandling: 'preserve',
        state: { notice: `«${saved.name}» quedó guardado.` },
      });
      return undefined;
    } catch (error) {
      if (apiErrorOf(error)?.code === 'VERSION_CONFLICT') {
        await this.showLatest();
        return undefined;
      }
      const errors = serverErrors(this.productForm, error, {
        CODE_TAKEN: 'code',
        BARCODE_TAKEN: 'barcode',
      });
      this.error.set(errors.length ? '' : errorMessage(error));
      return errors;
    }
  }

  /** With the new version, saving again replaces it: by then the person has seen what they replace. */
  private async showLatest(): Promise<void> {
    try {
      const latest = await firstValueFrom(this.http.get<Product>(this.address()));
      this.version.set(latest.version);
      this.latest.set(latest);
    } catch (error) {
      this.error.set(errorMessage(error));
    }
  }
}
