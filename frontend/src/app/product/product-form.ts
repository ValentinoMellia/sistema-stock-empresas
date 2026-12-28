import { HttpClient, HttpErrorResponse, httpResource } from '@angular/common/http';
import {
  Component,
  ElementRef,
  afterRenderEffect,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import {
  FormField,
  FormRoot,
  TreeValidationResult,
  form,
  maxLength,
  required,
  submit,
  validate,
} from '@angular/forms/signals';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
import { parseMoney } from '../core/formats';
import { ActionBar } from '../ui/action-bar';
import { Back } from '../ui/back';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';
import { PageState } from '../ui/page-state';
import { barcodeProblem } from './barcode';
import { priceProblem } from './price';
import { Product } from './product.model';
import { MOST_STOCK } from './quantity';

const ADDRESS = '/api/v1/products';

const toForm = (product?: Product) => ({
  code: product?.code ?? '',
  name: product?.name ?? '',
  barcode: product?.barcode ?? '',
  initialStock: '',
  price: '',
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

  /** Where the person came from. */
  protected readonly before = computed(() => (this.id() ? ['/stock', this.id()] : ['/stock']));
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
      validate(product.price, ({ value }) => {
        const message = value().trim() && priceProblem(value());
        return message ? { kind: 'price', message } : undefined;
      });
    },
    { submission: { action: () => this.save(), onInvalid: focusFirstError } },
  );

  private readonly conflict = viewChild<ElementRef<HTMLElement>>('conflict');

  constructor() {
    // The notice is at the top: in a phone it can appear out of sight.
    afterRenderEffect(() => this.conflict()?.nativeElement.focus());
  }

  /** Only here the version moves on: nothing of another person is replaced without choosing it. */
  protected async keepMine(product: Product): Promise<void> {
    this.version.set(product.version);
    this.latest.set(null);
    await submit(this.productForm);
  }

  protected takeLatest(product: Product): void {
    this.data.set(toForm(product));
    this.version.set(product.version);
    this.productForm().reset();
    this.latest.set(null);
    this.productForm.code().focusBoundControl();
  }

  private async save(): Promise<TreeValidationResult> {
    if (this.latest()) {
      this.conflict()?.nativeElement.focus();
      return undefined;
    }
    const { initialStock, price, ...rest } = this.productForm().value();
    const product = { ...rest, barcode: rest.barcode.trim() || null };
    this.error.set('');
    try {
      const saved = await firstValueFrom(
        this.id()
          ? this.http.put<Product>(this.address(), { ...product, version: this.version() })
          : this.http.post<Product>(ADDRESS, {
              ...product,
              initialStock: Number(initialStock),
              price: parseMoney(price),
            }),
      );
      await this.router.navigate(this.before(), {
        queryParamsHandling: 'preserve',
        info: { notice: `«${saved.name}» quedó guardado.` },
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

  private async showLatest(): Promise<void> {
    try {
      this.latest.set(await firstValueFrom(this.http.get<Product>(this.address())));
    } catch (error) {
      this.error.set(errorMessage(error));
    }
  }
}
