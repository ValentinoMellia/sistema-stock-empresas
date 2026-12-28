import { DecimalPipe } from '@angular/common';
import { Component, computed, signal } from '@angular/core';
import {
  FormField,
  FormRoot,
  TreeValidationResult,
  form,
  maxLength,
  required,
  validate,
} from '@angular/forms/signals';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
import { unitsText } from '../core/formats';
import { RequestKey } from '../core/request-key';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';
import { Modal } from '../ui/modal';
import { ProductDialog } from './product-dialog';
import { wholeNumber } from '../core/basket';

/**
 * As much as the API takes. The limit of a million is for one movement and for the initial stock:
 * adding them, a product goes past it.
 */
const MOST_COUNTED = 1_000_000_000;

/** Sets the stock to what someone counted. Only for supervisors and administrators. */
@Component({
  selector: 'app-correct-stock',
  imports: [Banner, Button, DecimalPipe, Field, FormField, FormRoot, Modal],
  template: `
    <app-modal
      heading="Corregir stock"
      [(open)]="open"
      [busy]="correctionForm().submitting()"
      (closed)="closed.emit(uncertain)"
    >
      <p>{{ product().name }} · el sistema dice {{ product().stock | number }}</p>
      @if (changed()) {
        <app-banner
          tone="warn"
          [heading]="'El stock cambió: ahora hay ' + (product().stock | number) + '.'"
        >
          <p>Contá de nuevo antes de corregirlo.</p>
        </app-banner>
      }
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      }
      <form id="correct-stock" [formRoot]="correctionForm">
        <app-field
          label="¿Cuántas hay en realidad?"
          numeric
          [formField]="correctionForm.newStock"
        />
        <app-field label="Motivo" [formField]="correctionForm.reason" />
      </form>
      <p role="status">{{ effect() }}</p>
      <button
        actions
        appButton="secondary"
        type="button"
        [disabled]="correctionForm().submitting()"
        (click)="open.set(false)"
      >
        Cancelar
      </button>
      <button
        actions
        appButton
        type="submit"
        form="correct-stock"
        [working]="correctionForm().submitting()"
      >
        Corregir stock
      </button>
    </app-modal>
  `,
  styleUrl: './product-dialog.css',
})
export class CorrectStock extends ProductDialog {
  private readonly key = new RequestKey();
  protected readonly changed = signal(false);
  protected readonly correctionForm = form(
    signal({ newStock: '', reason: '' }),
    (correction) => {
      required(correction.newStock, { message: 'Escribí cuántas hay.' });
      validate(correction.newStock, ({ value }) => {
        // Only spaces: "required" takes them as written.
        const message = value().trim()
          ? this.problem(wholeNumber(value()))
          : value() && 'Escribí cuántas hay.';
        return message ? { kind: 'stock', message } : undefined;
      });
      validate(correction.reason, ({ value }) =>
        value().trim() ? undefined : { kind: 'required', message: 'Escribí el motivo.' },
      );
      maxLength(correction.reason, 500, { message: 'Puede tener hasta 500 caracteres.' });
    },
    { submission: { action: () => this.save(), onInvalid: focusFirstError } },
  );
  protected readonly effect = computed(() => {
    const newStock = wholeNumber(this.correctionForm.newStock().value());
    if (newStock === null || this.problem(newStock)) {
      return '';
    }
    const change = newStock - this.product().stock;
    const verb = change > 0 ? 'sumar' : 'descontar';
    return `Vas a ${verb} ${unitsText(Math.abs(change))}. Queda registrado con tu nombre.`;
  });

  private problem(newStock: number | null): string {
    const { stock, reserved } = this.product();
    if (newStock === null) {
      return 'Escribí un número entero, sin puntos ni comas.';
    }
    if (newStock < reserved) {
      return `No puede quedar en menos de ${reserved}: están reservadas para pedidos.`;
    }
    if (newStock === stock) {
      return 'Es lo mismo que dice el sistema.';
    }
    return newStock > MOST_COUNTED ? 'Puede ser hasta 1.000.000.000.' : '';
  }

  private async save(): Promise<TreeValidationResult> {
    const { stock: seenStock, version } = this.product();
    const body = {
      newStock: wholeNumber(this.correctionForm.newStock().value())!,
      seenStock,
      reason: this.correctionForm.reason().value().trim(),
      version,
    };
    this.error.set('');
    try {
      await firstValueFrom(
        this.http.post(`${this.address()}/corrections`, body, {
          headers: this.key.headersFor(body),
        }),
      );
    } catch (error) {
      if (['STOCK_CHANGED', 'VERSION_CONFLICT'].includes(apiErrorOf(error)?.code ?? '')) {
        await this.countAgain(seenStock, error);
        return undefined;
      }
      if (apiErrorOf(error)?.code === 'BELOW_RESERVED') {
        const latest = await this.refresh();
        if (latest && latest.stock !== seenStock) {
          this.askToCountAgain();
          return undefined;
        }
        // With what is reserved now, the box says it by itself, with the number.
        if (latest && body.newStock < latest.reserved) {
          this.correctionForm.newStock().focusBoundControl();
          return undefined;
        }
      }
      const errors = serverErrors(this.correctionForm, error, { BELOW_RESERVED: 'newStock' });
      this.error.set(errors.length ? '' : this.explain(error));
      return errors;
    }
    this.finish(`Corregiste el stock: ahora hay ${unitsText(body.newStock)}.`);
    return undefined;
  }

  /** What was counted belongs to a stock that no longer is: saving it would erase a sale. */
  private async countAgain(seenStock: number, error: unknown): Promise<void> {
    const latest = await this.refresh();
    if (!latest) {
      return;
    }
    if (latest.stock === seenStock) {
      this.error.set(errorMessage(error));
      return;
    }
    this.askToCountAgain();
  }

  private askToCountAgain(): void {
    this.changed.set(true);
    this.correctionForm.newStock().value.set('');
    this.correctionForm.newStock().reset();
    this.correctionForm.newStock().focusBoundControl();
  }
}
