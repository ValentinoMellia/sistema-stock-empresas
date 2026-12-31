import { DecimalPipe } from '@angular/common';
import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, input, signal, viewChildren } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { doesNotExist } from '../core/api-error.model';
import { OTHER_SUSPENDED_MESSAGE } from '../core/error-messages';
import { unitsText } from '../core/formats';
import { wholeNumber } from '../core/basket';
import { ActionBar } from '../ui/action-bar';
import { ActionDialog } from '../ui/action-dialog';
import { Back } from '../ui/back';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Chip } from '../ui/chip';
import { DataTable } from '../ui/data-table';
import { Field } from '../ui/field';
import { focusLater } from '../ui/focus-later';
import { PageError, PageState } from '../ui/page-state';
import { Option, Select } from '../ui/select';
import { TakeFocus } from '../ui/take-focus';
import { REASONS, Shipment, ShipmentLine, isPaused } from './shipment.model';

const REASON_OPTIONS: Option[] = [
  { value: '', label: 'Elegí qué pasó' },
  ...Object.entries(REASONS).map(([value, label]) => ({ value, label })),
];

interface Row {
  line: ShipmentLine;
  text: string;
  quantity: number | null;
  missing: number;
  reason: string;
  problem: string;
}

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
    PageError,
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
  private readonly focusAfterRender = focusLater();
  private readonly address = computed(() => `/api/v1/shipments/${encodeURIComponent(this.id())}`);
  protected readonly shipment = httpResource<Shipment>(() => this.address());
  protected readonly missing = computed(() => doesNotExist(this.shipment.error()));

  protected readonly units = unitsText;
  protected readonly isPaused = isPaused;
  protected readonly suspendedMessage = OTHER_SUSPENDED_MESSAGE;
  protected readonly reasonOptions = REASON_OPTIONS;
  protected readonly step = signal<'count' | 'review'>('count');
  protected readonly asking = signal(false);
  protected readonly warning = signal('');
  /**
   * What was wrong when the person tried to go on. It is not checked while writing: trying numbers
   * would say how many were sent.
   */
  private readonly problems = signal<Record<number, string>>({});

  private changed = false;
  private readonly counts = signal<Record<number, string>>({});
  private readonly reasons = signal<Record<number, string>>({});
  private readonly fields = viewChildren(Field);
  private readonly selects = viewChildren(Select);

  protected readonly rows = computed<Row[]>(() => {
    const lines = this.shipment.hasValue() ? this.shipment.value().lines : [];
    return lines.map((line) => {
      const text = this.counts()[line.id] ?? '';
      const quantity = wholeNumber(text);
      const missing = line.sentQuantity - (quantity ?? 0);
      const reason = missing ? (this.reasons()[line.id] ?? '') : '';
      return { line, text, quantity, missing, reason, problem: this.problems()[line.id] ?? '' };
    });
  });
  protected readonly counted = computed(() =>
    this.rows().reduce((total, { quantity }) => total + (quantity ?? 0), 0),
  );
  protected readonly matches = computed(() => this.rows().every(({ missing }) => !missing));

  protected write(line: ShipmentLine, text: string): void {
    this.counts.update((counts) => ({ ...counts, [line.id]: text }));
    this.reasons.update((reasons) => ({ ...reasons, [line.id]: '' }));
    this.problems.update((problems) => ({ ...problems, [line.id]: '' }));
  }

  protected choose(line: ShipmentLine, reason: string): void {
    this.reasons.update((reasons) => ({ ...reasons, [line.id]: reason }));
    this.problems.update((problems) => ({ ...problems, [line.id]: '' }));
  }

  protected review(): void {
    this.warning.set('');
    // Too many is said only when nothing else is missing: before, it would help to guess.
    const wrong =
      this.findProblems(({ text }) => problemOf(text)) ||
      this.findProblems(({ missing }) =>
        missing < 0
          ? 'Es más de lo que mandaron. Contá de nuevo. Lo que sobra va en otro envío.'
          : '',
      );
    if (wrong) {
      this.focusAfterRender(() => this.fields()[wrong.first]);
    } else if (this.matches()) {
      this.asking.set(true);
    } else {
      this.step.set('review');
    }
  }

  protected countAgain(): void {
    this.problems.set({});
    this.step.set('count');
    this.focusAfterRender(() => this.fields()[0]);
  }

  protected tell(): void {
    const wrong = this.findProblems(({ missing, reason }) =>
      missing && !reason ? 'Elegí qué pasó.' : '',
    );
    if (wrong) {
      const before = this.rows().slice(0, wrong.first);
      this.focusAfterRender(() => this.selects()[before.filter(({ missing }) => missing).length]);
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
    this.step.set('count');
    // It is read again when the dialog is gone.
    this.changed = true;
  }

  protected close(uncertain: boolean): void {
    this.asking.set(false);
    if (this.changed || uncertain) {
      this.changed = false;
      this.shipment.reload();
    }
  }

  /** Marks every row with something wrong, and says which one is the first. */
  private findProblems(check: (row: Row) => string): { first: number } | undefined {
    const found = this.rows().map(check);
    this.problems.set(Object.fromEntries(this.rows().map(({ line }, i) => [line.id, found[i]])));
    const first = found.findIndex((problem) => problem);
    return first < 0 ? undefined : { first };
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
}

function problemOf(text: string): string {
  if (!text.trim()) {
    return 'Escribí cuántas llegaron. Si no llegó ninguna, poné 0.';
  }
  return wholeNumber(text) === null ? 'Escribí un número entero.' : '';
}
