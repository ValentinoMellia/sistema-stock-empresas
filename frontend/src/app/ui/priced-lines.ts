import { DecimalPipe } from '@angular/common';
import { Component, input } from '@angular/core';
import { moneyText } from '../core/formats';
import { DataTable } from './data-table';

export interface PricedLine {
  name: string;
  barcode: string | null;
  quantity: number;
  unitPrice: number | null;
}

/** What is bought or sent, with what each thing costs. */
@Component({
  selector: 'app-priced-lines',
  // It can scroll sideways, and the keyboard has to reach it.
  host: { tabindex: '0', role: 'region', 'aria-label': 'Productos' },
  imports: [DataTable, DecimalPipe],
  template: `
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
        @for (line of lines(); track $index) {
          <tr>
            <td class="title">{{ line.name }}</td>
            <td>{{ line.barcode ?? 'Sin código de barras' }}</td>
            <td class="number aside">{{ line.quantity | number }}</td>
            <td class="number">
              {{ line.unitPrice === null ? 'Sin precio' : money(line.unitPrice) }}
            </td>
            <td class="number" data-label="subtotal">
              {{ line.unitPrice === null ? '-' : money(line.unitPrice * line.quantity) }}
            </td>
          </tr>
        }
      </tbody>
    </table>
  `,
  styles: `
    /* Huge amounts do not fit in a tablet: the table scrolls, not the screen. */
    /* Not when printing the delivery note: what is scrolled away would not be printed. */
    @media screen {
      :host {
        display: block;
        min-width: 0;
        overflow-x: auto;
      }
    }
    /* A long name without spaces wraps, but its column does not get too thin to be read. */
    .title {
      min-width: 10rem;
      overflow-wrap: anywhere;
    }
  `,
})
export class PricedLines {
  readonly lines = input.required<PricedLine[]>();
  protected readonly money = moneyText;
}
