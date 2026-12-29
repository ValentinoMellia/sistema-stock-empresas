import { DecimalPipe } from '@angular/common';
import {
  Component,
  computed,
  input,
  model,
  output,
  signal,
  viewChild,
  viewChildren,
} from '@angular/core';
import { apiErrorOf, mayBeDone } from '../core/api-error.model';
import { Problem, totalOf, wholeNumber } from '../core/basket';
import { errorMessage } from '../core/error-messages';
import { moneyText, unitsText } from '../core/formats';
import { ActionBar } from '../ui/action-bar';
import { OUTDATED } from '../ui/action-dialog';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { DetailActions } from '../ui/detail-actions';
import { Field } from '../ui/field';
import { focusLater } from '../ui/focus-later';
import { ProblemBanner } from '../ui/problem-banner';
import { Purchase, PurchaseLine } from './purchase.model';

/** The supplier says how many of each they can send: everything, or less. */
@Component({
  selector: 'app-answer-purchase',
  imports: [ActionBar, Button, DataTable, DecimalPipe, Field, ProblemBanner],
  template: `
    @if (problem(); as problem) {
      <app-problem-banner [problem]="problem" button="" />
    }
    <table appDataTable>
      <thead>
        <tr>
          <th scope="col">Producto</th>
          <th scope="col" class="number">Precio</th>
          <th scope="col" class="number">Disponible</th>
          <th scope="col" class="number">Te piden</th>
          <th scope="col">Vas a mandar</th>
        </tr>
      </thead>
      <tbody>
        @for (row of rows(); track row.line.id) {
          <tr>
            <td class="title">{{ row.line.name }}</td>
            <td class="number">{{ money(row.line.unitPrice) }}</td>
            <td class="number" data-label="disponible">{{ row.line.available | number }}</td>
            <td class="number" data-label="te piden">{{ row.line.requestedQuantity | number }}</td>
            <td [class]="row.problem ? 'answer' : 'aside'">
              <app-field
                compact
                numeric
                [label]="'Vas a mandar de ' + row.line.name"
                [value]="row.text"
                [error]="row.problem"
                [disabled]="working()"
                (valueChange)="write(row.line, $event)"
              />
            </td>
          </tr>
        }
      </tbody>
    </table>
    <p class="total">Total: {{ money(total()) }}</p>
    <ng-content />
    <app-action-bar
      [note]="
        lowered()
          ? purchase().buyer + ' va a tener que confirmar las cantidades nuevas.'
          : 'Al aceptar, estas unidades quedan reservadas.'
      "
    >
      @if (purchase().actions.includes('reject')) {
        <button
          appButton="secondary"
          danger
          type="button"
          [disabled]="working()"
          (click)="act().ask('reject')"
        >
          Rechazar
        </button>
      }
      <button appButton type="button" [working]="working()" (click)="answer()">
        {{ lowered() ? 'Aceptar con menos' : 'Aceptar pedido' }}
      </button>
    </app-action-bar>
  `,
  styleUrls: ['../ui/detail.css', '../ui/quantities.css'],
  styles: `
    :host {
      display: contents;
    }
  `,
})
export class AnswerPurchase {
  readonly purchase = input.required<Purchase>();
  readonly act = input.required<DetailActions>();
  readonly answered = output<string>();

  protected readonly money = moneyText;
  /**
   * By product, and only what was changed: the rest is what they asked for. The screen keeps it, so
   * it is still there after reading the purchase again.
   */
  readonly written = model.required<Record<number, string>>();
  protected readonly rows = computed(() =>
    this.purchase().lines.map((line) => {
      const text = this.written()[line.productId] ?? `${line.requestedQuantity}`;
      return { line, text, quantity: wholeNumber(text) ?? 0, problem: problemOf(line, text) };
    }),
  );
  protected readonly lowered = computed(() =>
    this.rows().some(({ line, text }) => wholeNumber(text) !== line.requestedQuantity),
  );
  protected readonly total = computed(
    () =>
      totalOf(this.rows().map(({ line, quantity }) => ({ price: line.unitPrice, quantity }))) ?? 0,
  );
  protected readonly problem = signal<Problem<never> | null>(null);
  protected readonly working = signal(false);
  private readonly fields = viewChildren(Field);
  private readonly banner = viewChild(ProblemBanner);
  private readonly focusAfterRender = focusLater();

  protected write(line: PurchaseLine, text: string): void {
    this.written.update((written) => ({ ...written, [line.productId]: text }));
    this.problem.set(null);
  }

  protected async answer(): Promise<void> {
    if (this.working()) {
      return;
    }
    this.problem.set(null);
    this.act().forget();
    const first = this.rows().findIndex(({ problem }) => problem);
    if (first >= 0) {
      this.fields()[first].focus();
      return;
    }
    if (!this.rows().some(({ quantity }) => quantity)) {
      this.complain('Si no podés mandar nada, rechazá el pedido.');
      return;
    }
    this.working.set(true);
    try {
      if (this.lowered()) {
        const lines = this.rows().map(({ line, quantity }) => ({
          ...{ productId: line.productId, quantity },
        }));
        await this.act().send('adjust', { lines });
        this.answered.emit(`Mandaste el cambio. ${this.purchase().buyer} lo tiene que confirmar.`);
      } else {
        await this.act().send('accept');
        this.answered.emit('Aceptaste el pedido. La mercadería quedó reservada.');
      }
    } catch (error) {
      if (OUTDATED.includes(apiErrorOf(error)?.code ?? '')) {
        this.act().outdated(errorMessage(error));
      } else if (mayBeDone(error)) {
        this.act().outdated('No sabemos si se guardó tu respuesta. Mirá cómo está el pedido.');
      } else {
        this.complain(errorMessage(error));
      }
    } finally {
      this.working.set(false);
    }
  }

  private complain(text: string): void {
    this.problem.set({ text });
    this.focusAfterRender(() => this.banner());
  }
}

function problemOf({ requestedQuantity, available }: PurchaseLine, text: string): string {
  if (!text.trim()) {
    return 'Escribí cuántas mandás. Si no mandás ninguna, poné 0.';
  }
  const quantity = wholeNumber(text);
  if (quantity === null) {
    return 'Escribí un número entero.';
  }
  if (quantity > requestedQuantity) {
    return `Te pidieron ${unitsText(requestedQuantity)}.`;
  }
  if (available !== null && quantity > available) {
    return available > 0
      ? `Solo hay ${unitsText(available)}.`
      : 'No queda ninguna. Si no la mandás, poné 0.';
  }
  return '';
}
