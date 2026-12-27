import { DecimalPipe } from '@angular/common';
import { HttpClient, httpResource } from '@angular/common/http';
import {
  Component,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  signal,
  viewChildren,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { doesNotExist } from '../core/api-error.model';
import { unitsText } from '../core/formats';
import { wholeNumber } from '../product/quantity';
import { ActionBar } from '../ui/action-bar';
import { ActionDialog } from '../ui/action-dialog';
import { Back } from '../ui/back';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Chip } from '../ui/chip';
import { DataTable } from '../ui/data-table';
import { Field } from '../ui/field';
import { PageState } from '../ui/page-state';
import { Option, Select } from '../ui/select';
import { TakeFocus } from '../ui/take-focus';
import { REASONS, Shipment, ShipmentLine } from './shipment.model';

const REASON_OPTIONS: Option[] = [
  { value: '', label: 'Elegí qué pasó' },
  ...Object.entries(REASONS).map(([value, label]) => ({ value, label })),
];

/** First everything is counted, and only then it says how much was sent. */
@Component({
  selector: 'app-count-shipment',
  imports: [
    ActionBar,
    ActionDialog,
    Back,
    Banner,
    Button,
    Chip,
    DataTable,
    DecimalPipe,
    Field,
    PageState,
    RouterLink,
    Select,
    TakeFocus,
  ],
  templateUrl: './count-shipment.html',
  styleUrl: './count-shipment.css',
})
export class CountShipment {
  readonly id = input.required<string>();

  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly address = computed(() => `/api/v1/shipments/${encodeURIComponent(this.id())}`);
  protected readonly shipment = httpResource<Shipment>(() => this.address());
  protected readonly missing = computed(() => doesNotExist(this.shipment.error()));

  protected readonly units = unitsText;
  protected readonly reasonOptions = REASON_OPTIONS;
  protected readonly step = signal<'count' | 'review'>('count');
  protected readonly asking = signal(false);
  protected readonly warning = signal('');
  /** The problems are shown when the person tries to go on: before, everything is missing. */
  protected readonly checked = signal(false);

  private readonly counts = signal<Record<number, string>>({});
  private readonly reasons = signal<Record<number, string>>({});
  private readonly fields = viewChildren(Field);
  private readonly selects = viewChildren(Select);

  protected readonly rows = computed(() => {
    const lines = this.shipment.hasValue() ? this.shipment.value().lines : [];
    return lines.map((line) => {
      const text = this.counts()[line.id] ?? '';
      const quantity = wholeNumber(text);
      const missing = line.sentQuantity - (quantity ?? 0);
      const reason = missing ? (this.reasons()[line.id] ?? '') : '';
      return { line, text, quantity, missing, reason, problem: problemOf(line, text) };
    });
  });
  protected readonly counted = computed(() =>
    this.rows().reduce((total, { quantity }) => total + (quantity ?? 0), 0),
  );
  protected readonly matches = computed(() => this.rows().every(({ missing }) => !missing));

  protected write(line: ShipmentLine, text: string): void {
    this.counts.update((counts) => ({ ...counts, [line.id]: text }));
  }

  protected choose(line: ShipmentLine, reason: string): void {
    this.reasons.update((reasons) => ({ ...reasons, [line.id]: reason }));
  }

  protected review(): void {
    const wrong = this.rows().findIndex(({ problem }) => problem);
    this.checked.set(wrong >= 0);
    if (wrong >= 0) {
      this.focusAfterRender(() => this.fields()[wrong]);
    } else if (this.matches()) {
      this.asking.set(true);
    } else {
      this.step.set('review');
    }
  }

  protected countAgain(): void {
    this.checked.set(false);
    this.step.set('count');
  }

  protected tell(): void {
    const wrong = this.rows()
      .filter(({ missing }) => missing)
      .findIndex(({ reason }) => !reason);
    this.checked.set(wrong >= 0);
    if (wrong >= 0) {
      this.focusAfterRender(() => this.selects()[wrong]);
    } else {
      this.asking.set(true);
    }
  }

  protected readonly send = () => {
    const { version } = this.shipment.value()!;
    const lines = this.rows().map(({ line, quantity, reason }) => ({
      lineId: line.id,
      quantity,
      ...(reason && { reason }),
    }));
    return firstValueFrom(this.http.post(`${this.address()}/count`, { lines, version }));
  };

  protected done(): void {
    this.router.navigate(['/shipments', this.id()], {
      info: { notice: this.notice() },
      queryParamsHandling: 'preserve',
    });
  }

  /** What was counted stays: if it can still be counted, nobody has to do it again. */
  protected outdated(warning: string): void {
    this.warning.set(warning);
    this.countAgain();
    this.shipment.reload();
  }

  protected close(uncertain: boolean): void {
    this.asking.set(false);
    if (uncertain) {
      this.shipment.reload();
    }
  }

  private notice(): string {
    if (!this.matches()) {
      return `Listo, avisamos. Tu stock no cambia hasta que ${this.shipment.value()!.origin} acepte la diferencia.`;
    }
    const added = this.rows().filter(({ line }) => !line.ownName);
    const names = added.map(({ line }) => line.name).join(', ');
    return (
      `Se sumaron ${unitsText(this.counted())} a tu stock.` +
      (names && ` Agregamos a tu lista: ${names}.`)
    );
  }

  private focusAfterRender(find: () => { focus(): void } | undefined): void {
    afterNextRender(() => find()?.focus(), { injector: this.injector });
  }
}

function problemOf(line: ShipmentLine, text: string): string {
  if (!text.trim()) {
    return 'Escribí cuántas llegaron. Si no llegó ninguna, poné 0.';
  }
  const quantity = wholeNumber(text);
  if (quantity === null) {
    return 'Escribí un número entero.';
  }
  // Without saying how many: whoever counts would only copy it.
  return quantity > line.sentQuantity
    ? 'Es más de lo que mandaron. Contá de nuevo. Lo que sobra va en otro envío.'
    : '';
}
