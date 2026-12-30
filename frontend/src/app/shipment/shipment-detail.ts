import { DecimalPipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { doesNotExist } from '../core/api-error.model';
import { totalOf } from '../core/basket';
import { OTHER_SUSPENDED_MESSAGE } from '../core/error-messages';
import { moneyText, unitsText } from '../core/formats';
import { ActionBar } from '../ui/action-bar';
import { ActionDialog } from '../ui/action-dialog';
import { Back } from '../ui/back';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Chip } from '../ui/chip';
import { DataTable } from '../ui/data-table';
import { DetailActions } from '../ui/detail-actions';
import { PageError, PageState } from '../ui/page-state';
import { PricedLines } from '../ui/priced-lines';
import { TakeFocus } from '../ui/take-focus';
import { Timeline } from '../ui/timeline';
import { REASONS, STATUSES, Shipment, isPaused, missingOf, stepsOf } from './shipment.model';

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
    PageError,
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

  private readonly address = computed(() => `/api/v1/shipments/${encodeURIComponent(this.id())}`);
  protected readonly shipment = httpResource<Shipment>(() => this.address());
  private readonly current = computed(() =>
    this.shipment.hasValue() ? this.shipment.value() : undefined,
  );
  protected readonly missing = computed(() => doesNotExist(this.shipment.error()));

  protected readonly act = new DetailActions(this.shipment, this.address);
  protected readonly statuses = STATUSES;
  protected readonly reasons = REASONS;
  protected readonly missingOf = missingOf;
  protected readonly isPaused = isPaused;
  protected readonly suspendedMessage = OTHER_SUSPENDED_MESSAGE;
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

  protected readonly acceptDifference = () => this.act.send('accept-difference');
  protected readonly rejectDifference = (reason: string) =>
    this.act.send('reject-difference', { reason });

  protected readonly reject = (reason: string) => this.act.send('reject', { reason });
  /** Why the sender did not accept the last count, while it was not counted again. */
  protected readonly countAgain = computed(() => {
    const { side, status, events } = this.current()!;
    const last = events.at(-1);
    return side === 'RECEIVED' && status === 'IN_TRANSIT' && last?.type === 'DIFFERENCE_REJECTED'
      ? last
      : undefined;
  });
}
