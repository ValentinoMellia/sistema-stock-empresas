import { HttpClient, httpResource } from '@angular/common/http';
import {
  Component,
  booleanAttribute,
  computed,
  effect,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf, doesNotExist, isGone, mayBeDone } from '../core/api-error.model';
import { Basket, Problem, totalOf } from '../core/basket';
import { Company, companyType } from '../core/company';
import { GENERAL_MESSAGE, errorMessage, retryMessage } from '../core/error-messages';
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
import { ListPage, nothingIn, searchText, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageError, PageState } from '../ui/page-state';
import { PricedLines } from '../ui/priced-lines';
import { ProblemBanner } from '../ui/problem-banner';
import { SearchBox } from '../ui/search-box';
import { TakeFocus } from '../ui/take-focus';
import { CatalogProduct, Purchase } from './purchase.model';
import { EmptyState } from '../ui/empty-state';

/** What comes with a refusal, to say which products it is about. */
interface Refused {
  prices?: { productId: number; currentPrice: number }[];
  productIds?: number[];
}

/** The most different products, one line each, that the server takes in one purchase. */
const MAX_PRODUCTS = 100;

/**
 * Answered to the doubted purchase, these say that it was not saved. The server looks for the key
 * first, except for some VALIDATION_ERROR: then it would have refused it the first time too.
 */
const NOT_SENT = ['PRICE_CHANGED', 'PRODUCT_UNAVAILABLE', 'NOT_FOUND', 'VALIDATION_ERROR'];

interface Wanted {
  productId: number;
  quantity: number;
  seenPrice: number;
}

/** Their message asks to reload the page, which loses the key and what was written. */
const ASKS_TO_RELOAD = ['INVALID_CSRF', 'KEY_REUSED'];

/** The catalog of a company is the purchase: the quantities are written in it. Also changes one. */
@Component({
  selector: 'app-make-purchase',
  imports: [
    EmptyState,
    ActionBar,
    Back,
    Banner,
    Button,
    DataTable,
    Field,
    PageError,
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
  /** How the list of companies was, to go back to it. */
  readonly listQ = input('', { transform: searchText });
  readonly listPage = input(1, { transform: pageNumber });
  /** In the address, so the back button of the browser returns to the catalog. */
  readonly reviewing = input(false, { transform: booleanAttribute });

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
  /** It can be suspended while its catalog is open: then only the next search finds out. */
  private readonly noSupplier = computed(
    // Only a 404 for the catalog: its 400 is a refused search.
    () => doesNotExist(this.company.error()) || isGone(this.catalog.error()),
  );
  /** Suspended: the purchase is still there, but its supplier cannot be found. */
  protected readonly supplierGone = computed(() => !!this.changing() && this.noSupplier());
  protected readonly missing = computed(
    () => doesNotExist(this.purchase.error()) || (!this.purchaseId() && this.noSupplier()),
  );
  protected readonly nothing = computed(() =>
    this.list()?.page.number
      ? ''
      : nothingIn(
          this.catalog,
          this.list(),
          'Esta empresa todavía no publicó productos',
          'No encontramos nada con esa búsqueda',
        ),
  );

  protected readonly basket = new Basket<CatalogProduct>(
    () => this.list()?.content ?? [],
    (_product, quantity) => (quantity > MOST_STOCK ? 'Puede ser hasta 1.000.000.' : ''),
  );
  /** A new purchase whose answer was lost, as it was sent: it may have been saved. */
  private readonly doubted = signal<Wanted[] | null>(null);
  /**
   * The doubted one, while the same products and quantities are chosen: it goes again with its
   * prices, also if the catalog shows other ones now. With another body it would be saved twice.
   */
  private readonly held = computed(() => {
    const doubted = this.doubted();
    const chosen = this.basket.lines();
    const same =
      doubted?.length === chosen.length &&
      chosen.every(({ product, quantity }) =>
        doubted.some((line) => line.productId === product.id && line.quantity === quantity),
      );
    return same ? doubted : null;
  });
  /** What leaves, with the price that goes with each one. */
  private readonly leaving = computed(() =>
    this.basket.lines().map(({ product, quantity }) => {
      const held = this.held()?.find(({ productId }) => productId === product.id);
      return { ...product, price: held?.seenPrice ?? product.price, quantity };
    }),
  );
  protected readonly lines = computed(() =>
    this.leaving().map(({ name, barcode, price, quantity }) => ({
      ...{ name, barcode, quantity, unitPrice: price },
    })),
  );
  protected readonly total = computed(() => totalOf(this.leaving()) ?? 0);
  protected readonly summary = computed(() => this.basket.summary(this.total()));

  /** What was written had nothing wrong. The address alone cannot say it: anyone can open it. */
  private readonly reviewed = signal(false);
  protected readonly step = computed(() =>
    this.reviewing() && this.reviewed() ? 'review' : 'choose',
  );
  protected readonly problem = signal<Problem<CatalogProduct> | null>(null);
  /** The purchase is not as it was when this person began to change it. */
  protected readonly changed = signal(false);
  protected readonly working = signal(false);
  /** The answer to a purchase other than the doubted one was lost too. */
  private lostAnother = false;
  /** The answer to a change was lost: it may have been saved. */
  private uncertain = false;
  private readonly key = new RequestKey();
  private sent: Wanted[] = [];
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

  /** The company and its catalog are asked for together: one touch reads again what failed. */
  protected retrySupplier(): void {
    [this.company, this.catalog].filter((one) => one.error()).forEach((one) => one.reload());
  }

  protected review(): void {
    const problem = this.basket.firstProblem();
    if (problem) {
      this.complain(problem);
    } else if (!this.lines().length) {
      this.complain({ text: 'Escribí la cantidad de al menos un producto.' });
    } else if (this.lines().length > MAX_PRODUCTS) {
      this.complain({
        text: `Un pedido puede tener hasta ${MAX_PRODUCTS} productos. Sacá algunos.`,
      });
    } else {
      this.problem.set(null);
      this.reviewed.set(true);
      this.goTo('review');
    }
  }

  protected write(product: CatalogProduct, text: string): void {
    this.reviewed.set(false);
    this.basket.write(product, text);
  }

  protected async choose(): Promise<void> {
    this.problem.set(null);
    await this.goTo('choose');
    this.focusAfterRender(() => this.searchBox());
  }

  protected remove(product: CatalogProduct): void {
    this.reviewed.set(false);
    this.basket.remove(product);
    this.choose();
  }

  protected async send(): Promise<void> {
    if (this.working()) {
      return;
    }
    this.working.set(true);
    this.problem.set(null);
    this.changed.set(false);
    try {
      const id = await (this.changing() ? this.change() : this.create());
      const notice = this.changing()
        ? 'Mandamos tu pedido con los cambios.'
        : 'Mandamos tu pedido. Te van a responder desde la otra empresa.';
      this.router.navigate(['/purchases', id], { info: { notice } });
    } catch (error) {
      await this.explain(error);
    } finally {
      this.working.set(false);
    }
  }

  private goTo(step: 'choose' | 'review'): Promise<boolean> {
    return this.router.navigate([], {
      queryParams: { reviewing: step === 'review' || null },
      queryParamsHandling: 'merge',
    });
  }

  private async create(): Promise<number> {
    const body = { supplierId: Number(this.supplierId()), lines: this.wanted() };
    const headers = this.key.headersFor(body);
    this.sent = body.lines;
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

  private wanted(): Wanted[] {
    return (
      this.held() ??
      this.leaving().map(({ id, quantity, price }) => ({
        ...{ productId: id, quantity, seenPrice: price },
      }))
    );
  }

  private async explain(error: unknown): Promise<void> {
    const code = apiErrorOf(error)?.code;
    if (this.changing() && (code === 'VERSION_CONFLICT' || code === 'INVALID_STATUS')) {
      await this.lookAgain(errorMessage(error));
    } else if (!mayBeDone(error)) {
      const refusal = this.refusalOf(error);
      this.complain(this.changing() ? refusal : this.withDoubt(code, refusal));
    } else if (this.changing()) {
      this.uncertain = true;
      this.complain({ text: 'No sabemos si se guardó el cambio. Mandalo de nuevo: no se repite.' });
    } else {
      // The first one to be lost stays: another one does not take its place.
      this.doubted.update((doubted) => doubted ?? this.sent);
      this.lostAnother ||= this.sent !== this.doubted();
      this.complain({ text: this.doubt() });
    }
  }

  /** Why the server did not take it, with what the screen has to do about it. */
  private refusalOf(error: unknown): Problem<CatalogProduct> {
    const { code, data, errors } = apiErrorOf(error) ?? {};
    const refused = (data ?? {}) as Refused;
    if (
      !this.changing() &&
      (code === 'NOT_FOUND' || errors?.some(({ field }) => field === 'supplierId'))
    ) {
      // Suspended, or it stopped selling to other companies.
      return { text: 'Esta empresa ya no está recibiendo pedidos.' };
    }
    if (code === 'PRICE_CHANGED' && refused.prices?.length) {
      this.catalog.reload();
      return { text: this.takePrices(refused.prices) };
    }
    if (code === 'PRODUCT_UNAVAILABLE') {
      this.catalog.reload();
      const product = this.basket
        .lines()
        .map((line) => line.product)
        .find(({ id }) => refused.productIds?.includes(id));
      if (product) {
        return { text: `«${product.name}» ya no está a la venta.`, product };
      }
    }
    return { text: retryMessage(error, this.uncertain) };
  }

  /** While a new purchase may have been saved, every refusal has to say so. */
  private withDoubt(
    code: string | undefined,
    refusal: Problem<CatalogProduct>,
  ): Problem<CatalogProduct> {
    if (!this.doubted()) {
      return refusal;
    }
    const same = this.sent === this.doubted();
    if (same && NOT_SENT.includes(code ?? '')) {
      this.doubted.set(null);
      this.lostAnother = false;
      return refusal;
    }
    if (ASKS_TO_RELOAD.includes(code ?? '')) {
      return {
        text:
          'Puede que el pedido haya salido. ' +
          'Actualizá la página y fijate en Pedidos antes de mandarlo de nuevo.',
      };
    }
    const nothingToAdd = code === 'BUSY' || refusal.text === GENERAL_MESSAGE;
    return { ...refusal, text: nothingToAdd ? this.doubt() : `${this.doubt()} ${refusal.text}` };
  }

  private doubt(): string {
    if (this.sent === this.doubted()) {
      return 'No sabemos si el pedido salió. Mandalo de nuevo sin cambiarlo: no se repite.';
    }
    return this.lostAnother
      ? 'Puede que este pedido y el anterior hayan salido. Fijate en Pedidos antes de mandar de nuevo.'
      : 'Puede que el pedido anterior haya salido. Fijate en Pedidos antes de mandar este.';
  }

  /** What was written stays, unless the purchase can no longer be changed. */
  private async lookAgain(warning: string): Promise<void> {
    try {
      const now = await firstValueFrom(this.http.get<Purchase>(this.purchaseAddress()));
      if (!now.actions.includes('lines')) {
        this.router.navigate(['/purchases', now.id], { info: { warning } });
        return;
      }
      this.purchase.set(now);
      this.changed.set(true);
      this.complain({
        text: this.uncertain
          ? 'El pedido cambió. Puede que ya se haya guardado lo que mandaste.'
          : 'Otra persona cambió este pedido. Si lo mandás, queda como lo escribiste vos.',
      });
    } catch (error) {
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
