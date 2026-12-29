import { Component, computed, input, signal } from '@angular/core';
import { FormField, FormRoot, TreeValidationResult, form, validate } from '@angular/forms/signals';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf } from '../core/api-error.model';
import { serverErrors } from '../core/form-errors';
import { moneyText, parseMoney } from '../core/formats';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';
import { Modal } from '../ui/modal';
import { priceProblem } from './price';
import { TakeFocus } from '../ui/take-focus';
import { ProductDialog } from './product-dialog';

@Component({
  selector: 'app-change-price',
  imports: [Banner, Button, Field, FormField, FormRoot, Modal, TakeFocus],
  template: `
    <app-modal
      [heading]="product().price === null ? 'Poner precio' : 'Cambiar precio'"
      [(open)]="open"
      [busy]="priceForm().submitting()"
      (closed)="closed.emit(uncertain)"
    >
      <p>{{ product().name }} · {{ today() }}</p>
      @if (toPublish()) {
        <p>Sin precio no se puede publicar. Ponele uno y después publicalo.</p>
      }
      @if (replaced()) {
        <app-banner
          appTakeFocus
          tone="warn"
          [heading]="'Otra persona cambió este producto: ' + today() + '.'"
        >
          <p>Lo que escribiste sigue acá.</p>
          <button appButton="secondary" type="button" (click)="understood()">Entendido</button>
        </app-banner>
      }
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      }
      <form id="change-price" [formRoot]="priceForm">
        <app-field
          label="Precio nuevo"
          help="Por unidad, en pesos."
          decimal
          [formField]="priceForm.price"
        />
      </form>
      @if (product().published) {
        <p>Tus clientes lo ven en el catálogo y tu red recibe el aviso.</p>
      }
      <button
        actions
        appButton="secondary"
        type="button"
        [disabled]="priceForm().submitting()"
        (click)="open.set(false)"
      >
        Cancelar
      </button>
      @if (!replaced()) {
        <button
          actions
          appButton
          type="submit"
          form="change-price"
          [working]="priceForm().submitting()"
        >
          Guardar precio
        </button>
      }
    </app-modal>
  `,
  styleUrl: './product-dialog.css',
})
export class ChangePrice extends ProductDialog {
  /** The person wanted to offer the product, and it needs a price first. */
  readonly toPublish = input(false);

  /** Another person saved first: their price has to be seen before replacing it. */
  protected readonly replaced = signal(false);
  protected readonly today = computed(() => {
    const { price } = this.product();
    return price === null ? 'hoy no tiene precio' : `hoy ${moneyText(price)}`;
  });
  protected readonly priceForm = form(
    signal({ price: '' }),
    (change) => {
      validate(change.price, ({ value }) => {
        const message = value().trim()
          ? priceProblem(value()) ||
            (parseMoney(value()) === this.product().price ? 'Es el precio que ya tiene.' : '')
          : 'Escribí el precio.';
        return message ? { kind: 'price', message } : undefined;
      });
    },
    { submission: { action: () => this.save(), onInvalid: focusFirstError } },
  );

  protected understood(): void {
    this.replaced.set(false);
    this.priceForm.price().focusBoundControl();
  }

  private async save(): Promise<TreeValidationResult> {
    if (this.replaced()) {
      return undefined;
    }
    const price = parseMoney(this.priceForm.price().value())!;
    this.error.set('');
    try {
      const { version } = this.product();
      await firstValueFrom(this.http.put(`${this.address()}/price`, { price, version }));
    } catch (error) {
      if (apiErrorOf(error)?.code === 'VERSION_CONFLICT') {
        const latest = await this.refresh();
        // With a lost answer before, it was most likely this person. If not, the result is the same.
        if (this.uncertain && latest?.price === price) {
          this.done(price);
        } else {
          this.replaced.set(!!latest);
        }
        return undefined;
      }
      const errors = serverErrors(this.priceForm, error);
      this.error.set(errors.length ? '' : this.explain(error));
      return errors;
    }
    this.done(price);
    return undefined;
  }

  private done(price: number): void {
    this.finish(
      `El precio quedó en ${moneyText(price)}.${this.toPublish() ? ' Ya lo podés publicar.' : ''}`,
    );
  }
}
