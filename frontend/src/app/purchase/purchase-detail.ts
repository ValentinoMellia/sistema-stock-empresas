import { DecimalPipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, computed, inject, input, linkedSignal, viewChild } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { apiErrorOf, doesNotExist, productIdsOf } from '../core/api-error.model';
import { Problem } from '../core/basket';
import { OTHER_SUSPENDED_MESSAGE, errorMessage } from '../core/error-messages';
import { moneyText, unitsText } from '../core/formats';
import { RequestKey } from '../core/request-key';
import { ActionBar } from '../ui/action-bar';
import { ActionDialog } from '../ui/action-dialog';
import { Back } from '../ui/back';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Chip } from '../ui/chip';
import { DataTable } from '../ui/data-table';
import { DetailActions } from '../ui/detail-actions';
import { focusLater } from '../ui/focus-later';
import { PageError, PageState } from '../ui/page-state';
import { PricedLines } from '../ui/priced-lines';
import { ProblemBanner } from '../ui/problem-banner';
import { TakeFocus } from '../ui/take-focus';
import { Timeline } from '../ui/timeline';
import { AnswerPurchase } from './answer-purchase';
import { Purchase, PurchaseLine, otherIsSuspended, stateOf, stepsOf } from './purchase.model';

type DispatchProblem = Problem<never> & {
  /** Each one gets a link to load its barcode. */
  withoutBarcode?: PurchaseLine[];
};

const names = new Intl.ListFormat('es');

@Component({
  selector: 'app-purchase-detail',
  imports: [
    ActionBar,
    ActionDialog,
    AnswerPurchase,
    Back,
    Banner,
    Button,
    Chip,
    DataTable,
    DecimalPipe,
    PageError,
    PageState,
    PricedLines,
    ProblemBanner,
    RouterLink,
    TakeFocus,
    Timeline,
  ],
  templateUrl: './purchase-detail.html',
  styleUrl: '../ui/detail.css',
})
export class PurchaseDetail {
  readonly id = input.required<string>();

  private readonly address = computed(() => `/api/v1/purchases/${encodeURIComponent(this.id())}`);
  private readonly router = inject(Router);
  protected readonly purchase = httpResource<Purchase>(() => this.address());
  private readonly current = computed(() =>
    this.purchase.hasValue() ? this.purchase.value() : undefined,
  );
  protected readonly missing = computed(() => doesNotExist(this.purchase.error()));

  protected readonly act = new DetailActions(this.purchase, this.address);
  protected readonly money = moneyText;
  protected readonly otherIsSuspended = otherIsSuspended;
  protected readonly suspendedMessage = OTHER_SUSPENDED_MESSAGE;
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
  protected readonly note = computed(() => {
    const { side, status, supplier } = this.current()!;
    const bought = side === 'BOUGHT';
    if (status === 'SENT') {
      return `${supplier} todavía no respondió. Podés cambiarlo.`;
    }
    if (status === 'ON_HOLD') {
      return bought
        ? 'Mientras tanto no hay mercadería reservada.'
        : 'La mercadería ya no está reservada.';
    }
    return status === 'ADJUSTED' && !bought ? 'Lo que mandás ya está reservado.' : '';
  });
  protected readonly whyOnHold = computed(
    () =>
      this.current()!
        .events.filter(({ type }) => type === 'PUT_ON_HOLD')
        .at(-1)?.reason,
  );

  /** Next to other things to do, "cancel" goes up: the bar below keeps to two buttons. */
  protected readonly cancelAbove = computed(() => {
    const { actions } = this.current()!;
    return (
      actions.includes('cancel') &&
      ['accept', 'dispatch', 'hold'].some((other) => actions.includes(other))
    );
  });

  protected readonly confirmChange = () => this.act.send('confirm-adjustment');
  protected readonly cancel = (reason: string) => this.act.send('cancel', { reason });
  protected readonly reject = (reason: string) => this.act.send('reject', { reason });
  protected readonly hold = (reason: string) => this.act.send('hold', { reason: reason || null });

  /** How many the supplier wrote for each product of this purchase. */
  protected readonly written = linkedSignal<string, Record<number, string>>({
    source: this.id,
    computation: () => ({}),
  });

  protected answered(notice: string): void {
    this.written.set({});
    this.act.done(notice);
  }

  /** What was accepted leaves as it is: nothing is written again. */
  protected readonly leaving = computed(() =>
    this.current()!
      .lines.map((line) => ({ ...line, quantity: line.acceptedQuantity ?? 0 }))
      .filter(({ quantity }) => quantity),
  );
  protected readonly units = computed(() =>
    unitsText(this.leaving().reduce((sum, { quantity }) => sum + quantity, 0)),
  );
  private readonly key = new RequestKey();
  private shipmentId = 0;
  protected readonly problem = linkedSignal<string, DispatchProblem | null>({
    source: this.id,
    computation: () => null,
  });
  private barcodeRefusal?: { ids: number[]; text: string };
  private readonly focusAfterRender = focusLater();
  private readonly banner = viewChild(ProblemBanner);

  protected askToDispatch(): void {
    this.problem.set(null);
    this.act.ask('dispatch');
  }

  protected readonly dispatch = async () => {
    // Without the version: a purchase leaves only once, whatever the screen was showing.
    const headers = this.key.headersFor({ url: `${this.address()}/dispatch` });
    try {
      const shipment = await this.act.send<{ id: number }>('dispatch', {}, headers);
      this.shipmentId = shipment.id;
    } catch (error) {
      if (apiErrorOf(error)?.code !== 'BARCODE_REQUIRED') {
        throw error;
      }
      // Nothing was sent. The dialog closes as if it had finished: the way out is on the screen.
      this.barcodeRefusal = { ids: productIdsOf(error), text: errorMessage(error) };
    }
  };

  protected closeDispatch(uncertain: boolean): void {
    this.act.close(uncertain);
    if (this.barcodeRefusal) {
      this.problem.set(this.missingBarcode(this.barcodeRefusal));
      this.barcodeRefusal = undefined;
      this.focusAfterRender(() => this.banner());
    }
  }

  private missingBarcode({ ids, text }: { ids: number[]; text: string }): DispatchProblem {
    const leaving = this.leaving();
    const missing = ids.flatMap((id) => leaving.filter(({ productId }) => productId === id));
    if (!missing.length) {
      return { text };
    }
    const named = names.format(missing.map(({ name }) => `«${name}»`));
    return {
      text:
        missing.length === 1
          ? `${named} no tiene código de barras. Cargáselo antes de mandarlo.`
          : `${named} no tienen código de barras. Cargáselos antes de mandarlos.`,
      withoutBarcode: missing,
    };
  }

  protected dispatched(): void {
    if (this.barcodeRefusal) {
      return;
    }
    const notice = `Despachaste el pedido ${this.id()}.`;
    this.router.navigate(['/shipments', this.shipmentId], { info: { notice } });
  }
}
