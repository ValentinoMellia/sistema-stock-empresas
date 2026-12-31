import { DecimalPipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import {
  Component,
  ElementRef,
  afterRenderEffect,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { doesNotExist } from '../core/api-error.model';
import { moneyText, whenText } from '../core/formats';
import { Session } from '../core/session';
import { ActionBar } from '../ui/action-bar';
import { Back } from '../ui/back';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { Pager, pageNumber } from '../ui/pager';
import { ListPage } from '../ui/list-page';
import { PageError, PageState } from '../ui/page-state';
import { ChangePrice } from './change-price';
import { ChangePublication } from './change-publication';
import { CorrectStock } from './correct-stock';
import { MoveStock } from './move-stock';
import { Product } from './product.model';
import { EmptyState } from '../ui/empty-state';

interface Movement {
  id: number;
  type: string;
  quantity: number;
  resultingStock: number;
  reason: string | null;
  /** Only one of the two: the person, or the company when it is another one. */
  user: string | null;
  otherCompany: string | null;
  createdAt: string;
}

interface PriceChange {
  id: number;
  oldPrice: number | null;
  newPrice: number;
  user: string;
  createdAt: string;
}

type Dialog = 'in' | 'out' | 'correction' | 'price' | 'price-to-publish' | 'publication';

const TYPES = new Map([
  ['INITIAL_STOCK', 'Stock inicial'],
  ['INBOUND', 'Entrada'],
  ['OUTBOUND', 'Salida'],
  ['CORRECTION', 'Corrección'],
  ['SHIPMENT_DISPATCHED', 'Salió en un envío'],
  ['SHIPMENT_RECEIVED', 'Llegó en un envío'],
  ['SHIPMENT_RETURNED', 'Volvió de un envío'],
]);

@Component({
  selector: 'app-product-detail',
  imports: [
    EmptyState,
    ActionBar,
    Back,
    Banner,
    Button,
    ChangePrice,
    ChangePublication,
    CorrectStock,
    DataTable,
    DecimalPipe,
    MoveStock,
    PageError,
    PageState,
    Pager,
    RouterLink,
  ],
  templateUrl: './product-detail.html',
  styleUrl: './product-detail.css',
})
export class ProductDetail {
  readonly id = input.required<string>();
  readonly movementsPage = input(1, { transform: pageNumber });
  readonly pricesPage = input(1, { transform: pageNumber });

  private readonly user = inject(Session).user;
  protected readonly sells = computed(() => this.user()?.sellsToCompanies ?? false);
  protected readonly corrects = computed(() =>
    ['SUPERVISOR', 'ADMIN'].includes(this.user()?.role ?? ''),
  );

  private readonly address = computed(() => `/api/v1/products/${encodeURIComponent(this.id())}`);
  protected readonly product = httpResource<Product>(() => this.address());
  protected readonly movements = httpResource<ListPage<Movement>>(() => ({
    url: `${this.address()}/movements`,
    params: { page: this.movementsPage() - 1 },
  }));
  protected readonly prices = httpResource<ListPage<PriceChange>>(() => ({
    url: `${this.address()}/price-changes`,
    params: { page: this.pricesPage() - 1 },
  }));
  protected readonly missing = computed(() => doesNotExist(this.product.error()));

  protected readonly notice = signal(
    (inject(Router).currentNavigation()?.extras.info as { notice?: string } | undefined)?.notice,
  );
  protected readonly dialog = signal<Dialog | null>(null);
  /** Something was saved: it is read again once the dialog that saved it is gone. */
  private changed = false;

  protected readonly money = moneyText;
  protected readonly when = whenText;
  protected readonly whatHappened = ({ type, reason }: Movement) =>
    [TYPES.get(type) ?? 'Cambio de stock', reason].filter((part) => part).join(': ');

  private readonly done = viewChild('done', { read: ElementRef<HTMLElement> });

  constructor() {
    // In a phone the buttons can be used far below the notice. The browser of the tests cannot scroll.
    afterRenderEffect(() => this.done()?.nativeElement.scrollIntoView?.({ block: 'nearest' }));
  }

  protected show(dialog: Dialog): void {
    this.notice.set(undefined);
    this.dialog.set(dialog);
  }

  protected askPublication({ published, price }: Product): void {
    this.show(published || price !== null ? 'publication' : 'price-to-publish');
  }

  protected close(uncertain: boolean): void {
    this.dialog.set(null);
    if (this.changed || uncertain) {
      this.changed = false;
      this.reload();
    }
  }

  protected saved(notice: string): void {
    this.notice.set(notice);
    this.changed = true;
  }

  /** The history is asked for together with the product: one touch reads again what failed. */
  protected retry(): void {
    [this.product, this.movements, this.prices]
      .filter((one) => one.error())
      .forEach((one) => one.reload());
  }

  private reload(): void {
    this.product.reload();
    this.reloadHistory();
  }

  protected refreshed(latest: Product): void {
    this.product.set(latest);
    this.reloadHistory();
  }

  private reloadHistory(): void {
    this.movements.reload();
    this.prices.reload();
  }
}
