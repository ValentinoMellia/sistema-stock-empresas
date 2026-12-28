import { DecimalPipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { doesNotExist } from '../core/api-error.model';
import { dateText, moneyText } from '../core/formats';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { PageState } from '../ui/page-state';
import { Shipment, totalOf } from './shipment.model';

/** What travels with the goods. Without the menu: it is to print, or to save as a PDF. */
@Component({
  selector: 'app-delivery-note',
  imports: [Button, DataTable, DecimalPipe, PageState, RouterLink],
  template: `
    <main>
      @if (missing()) {
        <app-page-state kind="not-found" />
      } @else if (shipment.error()) {
        <app-page-state kind="error" (retry)="shipment.reload()" />
      } @else if (!shipment.hasValue()) {
        <app-page-state kind="loading" />
      } @else {
        @let item = shipment.value();
        <h1>Remito del envío {{ item.id }}</h1>
        <p>
          De <strong>{{ item.origin }}</strong> para <strong>{{ item.destination }}</strong>. Salió
          el {{ date(item.createdAt) }}.
          {{ item.purchaseId ? 'Pedido ' + item.purchaseId + '.' : '' }}
        </p>
        <table appDataTable>
          <thead>
            <tr>
              <th scope="col">Producto</th>
              <th scope="col">Código de barras</th>
              <th scope="col" class="number">Cantidad</th>
              <th scope="col" class="number">Precio</th>
              <th scope="col" class="number">Subtotal</th>
            </tr>
          </thead>
          <tbody>
            @for (line of item.lines; track line.id) {
              <tr>
                <td class="title">{{ line.name }}</td>
                <td>{{ line.barcode ?? 'Sin código de barras' }}</td>
                <td class="number aside">{{ line.sentQuantity | number }}</td>
                <td class="number">
                  {{ line.unitPrice === null ? 'Sin precio' : money(line.unitPrice) }}
                </td>
                <td class="number" data-label="subtotal">
                  {{ line.unitPrice === null ? '-' : money(line.unitPrice * line.sentQuantity) }}
                </td>
              </tr>
            }
          </tbody>
        </table>
        @if (total() !== null) {
          <p class="total">Total: {{ money(total()!) }}</p>
        }
        <p class="sign">Firma de quien recibe</p>
        <div class="buttons">
          <a
            appButton="secondary"
            [routerLink]="['/shipments', item.id]"
            queryParamsHandling="preserve"
            >Volver</a
          >
          <button appButton type="button" (click)="print()">Imprimir o guardar PDF</button>
        </div>
      }
    </main>
  `,
  styles: `
    main {
      display: grid;
      gap: 20px;
      max-width: 760px;
      margin: 0 auto;
      padding: 32px 16px;
    }
    .total {
      font-size: 1.125rem;
      font-weight: 700;
      text-align: right;
    }
    .sign {
      width: 260px;
      margin-top: 48px;
      padding-top: 6px;
      border-top: 1px solid var(--ink);
    }
    .buttons {
      display: flex;
      flex-wrap: wrap;
      gap: 10px;
    }
    @media print {
      main {
        padding: 0;
      }
      .buttons {
        display: none;
      }
    }
  `,
})
export class DeliveryNote {
  readonly id = input.required<string>();

  protected readonly shipment = httpResource<Shipment>(
    () => `/api/v1/shipments/${encodeURIComponent(this.id())}`,
  );
  protected readonly missing = computed(() => doesNotExist(this.shipment.error()));
  /** Of what left: the total of the shipment goes down if less was received, and a note does not. */
  protected readonly total = computed(() =>
    totalOf(
      (this.shipment.value()?.lines ?? []).map(({ unitPrice, sentQuantity }) => ({
        price: unitPrice,
        quantity: sentQuantity,
      })),
    ),
  );
  protected readonly money = moneyText;
  protected readonly date = dateText;

  protected print(): void {
    window.print();
  }
}
