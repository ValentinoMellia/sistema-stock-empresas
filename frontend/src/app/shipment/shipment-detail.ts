import { DecimalPipe } from '@angular/common';
import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { doesNotExist } from '../core/api-error.model';
import { firstValueFrom } from 'rxjs';
import { totalOf } from '../core/basket';
import { moneyText, unitsText } from '../core/formats';
import { ActionBar } from '../ui/action-bar';
import { ActionDialog } from '../ui/action-dialog';
import { Back } from '../ui/back';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Chip } from '../ui/chip';
import { DataTable } from '../ui/data-table';
import { PageState } from '../ui/page-state';
import { PricedLines } from '../ui/priced-lines';
import { TakeFocus } from '../ui/take-focus';
import { Timeline } from '../ui/timeline';
import { REASONS, STATUSES, Shipment, missingOf, stepsOf } from './shipment.model';

const sum = (numbers: number[]) => numbers.reduce((total, number) => total + number, 0);

@Component({
  selector: 'app-shipment-detail',
  imports: [
    ActionBar,
    ActionDialog,
    Back,
    Banner,
    Button,
    Chip,
    DataTable,
    DecimalPipe,
    PageState,
    PricedLines,
    RouterLink,
    TakeFocus,
    Timeline,
  ],
  templateUrl: './shipment-detail.html',
  styleUrl: '../ui/detail.css',
})
export class ShipmentDetail {
  readonly id = input.required<string>();

  private readonly http = inject(HttpClient);
  private readonly address = computed(() => `/api/v1/shipments/${encodeURIComponent(this.id())}`);
  protected readonly shipment = httpResource<Shipment>(() => this.address());
  private readonly current = computed(() =>
    this.shipment.hasValue() ? this.shipment.value() : undefined,
  );
  protected readonly missing = computed(() => doesNotExist(this.shipment.error()));

  protected readonly notice = signal(
    (inject(Router).currentNavigation()?.extras.info as { notice?: string } | undefined)?.notice,
  );
  protected readonly warning = signal('');
  protected readonly dialog = signal<string | null>(null);

  protected readonly statuses = STATUSES;
  protected readonly reasons = REASONS;
  protected readonly missingOf = missingOf;
  protected readonly money = moneyText;
  protected readonly units = unitsText;
  protected readonly steps = computed(() => stepsOf(this.current()!));
  /**
   * Who receives does not see how many were sent until they count: with the number in sight,
   * everybody would confirm it without looking.
   */
  protected readonly shown = computed(() => {
    const { side, status } = this.current()!;
    if (status === 'WITH_DIFFERENCES' || status === 'RECEIVED') {
      return 'counted';
    }
    return side === 'SENT' ? 'sent' : 'names';
  });
  protected readonly lines = computed(() =>
    this.current()!.lines.map((line) => ({ ...line, quantity: line.sentQuantity })),
  );
  /** What happens if the difference is accepted. Only to explain it: the server does the sums. */
  protected readonly ifAccepted = computed(() => {
    const { lines } = this.current()!;
    return {
      received: sum(lines.map((line) => line.receivedQuantity ?? 0)),
      back: sum(lines.map(missingOf)),
      total: totalOf(
        lines.map((line) => ({ price: line.unitPrice, quantity: line.receivedQuantity ?? 0 })),
      ),
    };
  });

  protected readonly acceptDifference = () => this.send('accept-difference', {});
  protected readonly rejectDifference = (reason: string) =>
    this.send('reject-difference', { reason });

  protected readonly reject = (reason: string) => this.send('reject', { reason });
  /** Why the sender did not accept the last count, while it was not counted again. */
  protected readonly countAgain = computed(() => {
    const { side, status, events } = this.current()!;
    const last = events.at(-1);
    return side === 'RECEIVED' && status === 'IN_TRANSIT' && last?.type === 'DIFFERENCE_REJECTED'
      ? last
      : undefined;
  });

  protected ask(dialog: string): void {
    this.notice.set(undefined);
    this.warning.set('');
    this.dialog.set(dialog);
  }

  protected done(notice: string): void {
    this.notice.set(notice);
    this.shipment.reload();
  }

  protected outdated(warning: string): void {
    this.warning.set(warning);
    this.shipment.reload();
  }

  protected close(uncertain: boolean): void {
    this.dialog.set(null);
    if (uncertain) {
      this.shipment.reload();
    }
  }

  private send(action: string, body: object): Promise<unknown> {
    const { version } = this.current()!;
    return firstValueFrom(this.http.post(`${this.address()}/${action}`, { ...body, version }));
  }
}
