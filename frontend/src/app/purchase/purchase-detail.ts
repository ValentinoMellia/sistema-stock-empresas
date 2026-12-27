import { DecimalPipe } from '@angular/common';
import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { doesNotExist } from '../core/api-error.model';
import { moneyText } from '../core/formats';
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
import { Purchase, stateOf, stepsOf } from './purchase.model';

@Component({
  selector: 'app-purchase-detail',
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
  templateUrl: './purchase-detail.html',
  styleUrl: '../ui/detail.css',
})
export class PurchaseDetail {
  readonly id = input.required<string>();

  private readonly http = inject(HttpClient);
  private readonly address = computed(() => `/api/v1/purchases/${encodeURIComponent(this.id())}`);
  protected readonly purchase = httpResource<Purchase>(() => this.address());
  private readonly current = computed(() =>
    this.purchase.hasValue() ? this.purchase.value() : undefined,
  );
  protected readonly missing = computed(() => doesNotExist(this.purchase.error()));

  /** What another screen did, or could not do, before coming here. */
  private readonly brought = inject(Router).currentNavigation()?.extras.info as
    { notice?: string; warning?: string } | undefined;
  protected readonly notice = signal(this.brought?.notice);
  protected readonly warning = signal(this.brought?.warning);
  protected readonly dialog = signal<string | null>(null);

  protected readonly money = moneyText;
  protected readonly state = computed(() => {
    const { side, status, shipment } = this.current()!;
    return stateOf(side, status, shipment?.status);
  });
  protected readonly steps = computed(() => stepsOf(this.current()!));
  /** If the supplier lowered something, what was asked is shown next to what they send. */
  protected readonly adjusted = computed(() =>
    this.current()!.lines.some(
      ({ requestedQuantity, acceptedQuantity }) =>
        acceptedQuantity !== null && acceptedQuantity !== requestedQuantity,
    ),
  );
  protected readonly lines = computed(() =>
    this.current()!.lines.map((line) => ({ ...line, quantity: line.requestedQuantity })),
  );
  protected readonly whyOnHold = computed(
    () =>
      this.current()!
        .events.filter(({ type }) => type === 'PUT_ON_HOLD')
        .at(-1)?.reason,
  );

  protected readonly confirmChange = () => this.send('confirm-adjustment', {});
  protected readonly cancel = (reason: string) => this.send('cancel', { reason });

  protected ask(dialog: string): void {
    this.notice.set(undefined);
    this.warning.set(undefined);
    this.dialog.set(dialog);
  }

  protected done(notice: string): void {
    this.notice.set(notice);
    this.purchase.reload();
  }

  protected outdated(warning: string): void {
    this.warning.set(warning);
    this.purchase.reload();
  }

  protected close(uncertain: boolean): void {
    this.dialog.set(null);
    if (uncertain) {
      this.purchase.reload();
    }
  }

  private send(action: string, body: object): Promise<unknown> {
    const { version } = this.current()!;
    return firstValueFrom(this.http.post(`${this.address()}/${action}`, { ...body, version }));
  }
}
