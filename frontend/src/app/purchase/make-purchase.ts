import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, effect, inject, input, signal, viewChild } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf, doesNotExist, mayBeDone } from '../core/api-error.model';
import { Basket, Problem } from '../core/basket';
import { Company, companyType } from '../core/company';
import { errorMessage } from '../core/error-messages';
import { moneyText } from '../core/formats';
import { RequestKey } from '../core/request-key';
import { MOST_STOCK } from '../product/quantity';
import { ActionBar } from '../ui/action-bar';
import { Back } from '../ui/back';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { Field } from '../ui/field';
import { focusLater } from '../ui/focus-later';
import { ListPage, searchText, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageState } from '../ui/page-state';
import { PricedLines } from '../ui/priced-lines';
import { ProblemBanner } from '../ui/problem-banner';
import { SearchBox } from '../ui/search-box';
import { TakeFocus } from '../ui/take-focus';
import { CatalogProduct, Purchase } from './purchase.model';

/** What comes with a refusal, to say which products it is about. */
interface Refused {
  prices?: { productId: number; currentPrice: number }[];
  productIds?: number[];
}

/** The catalog of a company is the purchase: the quantities are written in it. Also changes one. */
@Component({
  selector: 'app-make-purchase',
  imports: [
    ActionBar,
    Back,
    Banner,
    Button,
    DataTable,
    Field,
    PageState,
    Pager,
    PricedLines,
    ProblemBanner,
    RouterLink,
    SearchBox,
    TakeFocus,
  ],
  templateUrl: './make-purchase.html',
  styleUrls: ['./make-purchase.css', '../ui/quantities.css'],
})
export class MakePurchase {
  /** To make a new one. */
  readonly companyId = input<string>();
  /** To change one that was already sent. */
  readonly purchaseId = input<string>();
  readonly q = input('', { transform: searchText });
  readonly page = input(1, { transform: pageNumber });

  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly focusAfterRender = focusLater();
  protected readonly money = moneyText;
  protected readonly companyType = companyType;

  private readonly purchaseAddress = computed(
    () => `/api/v1/purchases/${encodeURIComponent(this.purchaseId()!)}`,
  );
  protected readonly purchase = httpResource<Purchase>(() =>
    this.purchaseId() ? this.purchaseAddress() : undefined,
  );
  private readonly changing = computed(() =>
    this.purchase.hasValue() ? this.purchase.value() : undefined,
  );
  protected readonly closed = computed(
    () => !!this.changing() && !this.changing()!.actions.includes('lines'),
  );
  private readonly supplierId = computed(() => this.companyId() ?? this.changing()?.supplierId);
  private readonly supplierAddress = computed(() =>
    this.supplierId() === undefined
      ? undefined
      : `/api/v1/companies/${encodeURIComponent(this.supplierId()!)}`,
  );
  protected readonly company = httpResource<Company>(() => this.supplierAddress());
  protected readonly catalog = httpResource<ListPage<CatalogProduct>>(() =>
    this.supplierAddress()
      ? {
          url: `${this.supplierAddress()}/catalog`,
          params: { ...(this.q() && { q: this.q() }), sort: 'name,asc', page: this.page() - 1 },
        }
      : undefined,
  );
  protected readonly list = shownPage(this.catalog, () => !!this.q() || this.page() > 1);
  protected readonly missing = computed(
    () => doesNotExist(this.purchase.error()) || doesNotExist(this.company.error()),
  );

  protected readonly basket = new Basket<CatalogProduct>(
    () => this.list()?.content ?? [],
    (_product, quantity) => (quantity > MOST_STOCK ? 'Puede ser hasta 1.000.000.' : ''),
  );
  protected readonly lines = computed(() =>
    this.basket.lines().map(({ product: { name, barcode, price }, quantity }) => ({
      ...{ name, barcode, quantity, unitPrice: price },
    })),
  );

  protected readonly step = signal<'choose' | 'review'>('choose');
  protected readonly problem = signal<Problem<CatalogProduct> | null>(null);
  protected readonly working = signal(false);
  private readonly key = new RequestKey();
  private readonly banner = viewChild(ProblemBanner);
  private readonly searchBox = viewChild(SearchBox);

  constructor() {
    let filled = false;
    effect(() => {
      const purchase = this.changing();
      if (purchase && !filled) {
        filled = true;
        purchase.lines.forEach(({ productId, name, barcode, unitPrice, requestedQuantity }) =>
          this.basket.write(
            { id: productId, name, barcode, price: unitPrice },
            `${requestedQuantity}`,
          ),
        );
      }
    });
  }

  protected review(): void {
    const problem = this.basket.firstProblem();
    if (problem) {
      this.complain(problem);
    } else if (!this.lines().length) {
      this.complain({ text: 'Escribí la cantidad de al menos un producto.' });
    } else {
      this.problem.set(null);
      this.step.set('review');
    }
  }

  protected choose(): void {
    this.problem.set(null);
    this.step.set('choose');
    this.focusAfterRender(() => this.searchBox());
  }

  protected remove(product: CatalogProduct): void {
    this.basket.remove(product);
    this.choose();
  }

  protected async send(): Promise<void> {
    if (this.working()) {
      return;
    }
    this.working.set(true);
    this.problem.set(null);
    try {
      const id = await (this.changing() ? this.change() : this.create());
      const notice = this.changing()
        ? 'Mandamos tu pedido con los cambios.'
        : 'Mandamos tu pedido. Te van a responder desde la otra empresa.';
      this.router.navigate(['/purchases', id], { info: { notice } });
    } catch (error) {
      this.explain(error);
    } finally {
      this.working.set(false);
    }
  }

  private async create(): Promise<number> {
    const body = { supplierId: Number(this.supplierId()), lines: this.wanted() };
    const headers = this.key.headersFor(body);
    const created = await firstValueFrom(
      this.http.post<Purchase>('/api/v1/purchases', body, { headers }),
    );
    return created.id;
  }

  private async change(): Promise<number> {
    const { id, version } = this.changing()!;
    const body = { lines: this.wanted(), version };
    await firstValueFrom(this.http.put(`${this.purchaseAddress()}/lines`, body));
    return id;
  }

  private wanted() {
    return this.basket.lines().map(({ product, quantity }) => ({
      ...{ productId: product.id, quantity, seenPrice: product.price },
    }));
  }

  private explain(error: unknown): void {
    const { code, data } = apiErrorOf(error) ?? {};
    const refused = (data ?? {}) as Refused;
    if (code === 'VERSION_CONFLICT' || code === 'INVALID_STATUS') {
      this.router.navigate(['/purchases', this.changing()!.id], {
        info: { warning: errorMessage(error) },
      });
    } else if (code === 'PRICE_CHANGED' && refused.prices?.length) {
      this.complain({ text: this.takePrices(refused.prices) });
    } else if (code === 'PRODUCT_UNAVAILABLE') {
      const product = this.basket
        .lines()
        .map((line) => line.product)
        .find(({ id }) => refused.productIds?.includes(id));
      this.complain(
        product
          ? { text: `«${product.name}» ya no está a la venta.`, product }
          : { text: errorMessage(error) },
      );
    } else if (mayBeDone(error)) {
      this.complain({
        text: 'No sabemos si el pedido salió. Mandalo de nuevo sin cambiarlo: no se repite.',
      });
    } else {
      this.complain({ text: errorMessage(error) });
    }
  }

  private takePrices(prices: NonNullable<Refused['prices']>): string {
    const news = this.basket.lines().flatMap(({ product }) => {
      const change = prices.find(({ productId }) => productId === product.id);
      if (!change) {
        return [];
      }
      this.basket.refresh({ ...product, price: change.currentPrice });
      return `«${product.name}» ahora sale ${moneyText(change.currentPrice)}.`;
    });
    return `${news.join(' ')} Revisá el total antes de mandar.`;
  }

  private complain(problem: Problem<CatalogProduct>): void {
    this.problem.set(problem);
    this.focusAfterRender(() => this.banner());
  }
}
