import { DecimalPipe } from '@angular/common';
import { Component, computed, input, signal } from '@angular/core';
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
import { MOST_STOCK } from './quantity';

/** Adds what came in, or takes out what was sold. */
@Component({
  selector: 'app-move-stock',
  imports: [Banner, Button, DecimalPipe, Field, FormField, FormRoot, Modal],
  template: `
    <app-modal
      [heading]="incoming() ? 'Registrar entrada (compra)' : 'Registrar salida (venta)'"
      [(open)]="open"
      [busy]="moveForm().submitting()"
      (closed)="closed.emit(uncertain)"
    >
      <p>
        {{ product().name }} · hay {{ product().stock | number }}
        @if (product().reserved) {
          y {{ product().available | number }} se pueden vender
        }
      </p>
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      }
      <form id="move-stock" [formRoot]="moveForm">
        <app-field
          label="Cantidad"
          numeric
          [help]="!incoming() && product().reserved ? 'Lo reservado no se puede vender.' : ''"
          [formField]="moveForm.quantity"
        />
        <app-field label="Motivo (opcional)" [formField]="moveForm.reason" />
      </form>
      <p role="status">
        @if (result() !== null) {
          Van a quedar {{ result() | number }}.
        }
      </p>
      <button
        actions
        appButton="secondary"
        type="button"
        [disabled]="moveForm().submitting()"
        (click)="open.set(false)"
      >
        Cancelar
      </button>
      <button actions appButton type="submit" form="move-stock" [working]="moveForm().submitting()">
        {{ incoming() ? 'Sumar' : 'Descontar' }}
        {{ result() === null ? '' : (quantity() | number) }}
      </button>
    </app-modal>
  `,
  styleUrl: './product-dialog.css',
})
export class MoveStock extends ProductDialog {
  readonly incoming = input.required<boolean>();

  private readonly key = new RequestKey();
  protected readonly moveForm = form(
    signal({ quantity: '', reason: '' }),
    (move) => {
      required(move.quantity, { message: 'Escribí cuántas.' });
      validate(move.quantity, ({ value }) => {
        // Only spaces: "required" takes them as written.
        const message = value().trim()
          ? this.problem(wholeNumber(value()))
          : value() && 'Escribí cuántas.';
        return message ? { kind: 'quantity', message } : undefined;
      });
      maxLength(move.reason, 500, { message: 'Puede tener hasta 500 caracteres.' });
    },
    { submission: { action: () => this.save(), onInvalid: focusFirstError } },
  );
  protected readonly quantity = computed(() => wholeNumber(this.moveForm.quantity().value()));
  protected readonly result = computed(() => {
    const quantity = this.quantity();
    if (quantity === null || this.problem(quantity)) {
      return null;
    }
    return this.product().stock + (this.incoming() ? quantity : -quantity);
  });

  private problem(quantity: number | null): string {
    if (!quantity) {
      return 'Escribí un número entero mayor a cero, sin puntos ni comas.';
    }
    if (!this.incoming() && quantity > this.product().available) {
      return `Solo hay ${unitsText(this.product().available)} para vender.`;
    }
    return quantity > MOST_STOCK ? 'Puede ser hasta 1.000.000.' : '';
  }

  private async save(): Promise<TreeValidationResult> {
    const quantity = this.quantity()!;
    const body = {
      type: this.incoming() ? 'INBOUND' : 'OUTBOUND',
      quantity,
      reason: this.moveForm.reason().value().trim() || null,
    };
    this.error.set('');
    try {
      await firstValueFrom(
        this.http.post(`${this.address()}/movements`, body, {
          headers: this.key.headersFor(body),
        }),
      );
    } catch (error) {
      if (apiErrorOf(error)?.code === 'NOT_ENOUGH_STOCK') {
        await this.refresh();
      }
      const errors = serverErrors(this.moveForm, error, { NOT_ENOUGH_STOCK: 'quantity' });
      this.error.set(errors.length ? '' : this.explain(error));
      return errors;
    }
    this.finish(`${this.incoming() ? 'Sumaste' : 'Descontaste'} ${unitsText(quantity)}.`);
    return undefined;
  }
}
