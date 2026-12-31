import { DecimalPipe } from '@angular/common';
import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, input, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Subject, debounceTime, firstValueFrom } from 'rxjs';
import { Shortage, apiErrorOf, productIdsOf, shortagesOf } from '../core/api-error.model';
import { Basket, Problem } from '../core/basket';
import { Company, companyType } from '../core/company';
import { errorMessage } from '../core/error-messages';
import { moneyText, unitsText } from '../core/formats';
import { RequestKey } from '../core/request-key';
import { Session } from '../core/session';
import { Product } from '../product/product.model';
import { MOST_STOCK } from '../product/quantity';
import { ActionBar } from '../ui/action-bar';
import { ActionDialog } from '../ui/action-dialog';
import { Back } from '../ui/back';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { Field } from '../ui/field';
import { focusLater } from '../ui/focus-later';
import { ListPage, searchText, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageError, PageState } from '../ui/page-state';
import { ProblemBanner } from '../ui/problem-banner';
import { SearchBox } from '../ui/search-box';
import { TakeFocus } from '../ui/take-focus';
import { Shipment } from './shipment.model';
import { EmptyState } from '../ui/empty-state';

/** The most different products, one line each, that the server takes in one shipment. */
const MAX_PRODUCTS = 100;

type ShipmentProblem = Problem<Product> & {
  /** Each one gets a link to load its barcode. */
  withoutBarcode?: Product[];
};

const names = new Intl.ListFormat('es');

/** Dispatches something that was agreed outside, such as by phone. */
@Component({
  selector: 'app-new-shipment',
  imports: [
    EmptyState,
    ActionBar,
    ActionDialog,
    Back,
    Banner,
    Button,
    DataTable,
    DecimalPipe,
    Field,
    PageError,
    PageState,
    Pager,
    ProblemBanner,
    RouterLink,
    SearchBox,
    TakeFocus,
  ],
  templateUrl: './new-shipment.html',
  styleUrls: ['./new-shipment.css', '../ui/quantities.css'],
})
export class NewShipment {
  readonly q = input('', { transform: searchText });
  readonly page = input(1, { transform: pageNumber });

  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly user = inject(Session).user;
  protected readonly sells = computed(() => this.user()?.sellsToCompanies ?? false);
  protected readonly money = moneyText;
  protected readonly units = unitsText;
  protected readonly companyType = companyType;

  protected readonly destination = signal<Company | null>(null);
  protected readonly typedCompany = new Subject<string>();
  private readonly companyText = signal('');
  protected readonly companies = httpResource<ListPage<Company>>(() =>
    this.companyText()
      ? { url: '/api/v1/companies', params: { q: this.companyText() } }
      : undefined,
  );

  protected readonly products = httpResource<ListPage<Product>>(() =>
    this.sells()
      ? {
          url: '/api/v1/products',
          params: {
            ...(this.q() && { q: this.q() }),
            withoutStock: false,
            sort: 'name,asc',
            page: this.page() - 1,
          },
        }
      : undefined,
  );
  protected readonly list = shownPage(this.products, () => !!this.q() || this.page() > 1);

  protected readonly basket = new Basket<Product>(
    () => this.list()?.content ?? [],
    ({ available }, quantity) => {
      if (quantity <= available) {
        return quantity > MOST_STOCK ? 'Se pueden mandar hasta 1.000.000.' : '';
      }
      return available ? `Solo hay ${unitsText(available)}.` : 'No queda ninguna.';
    },
  );

  protected readonly found = computed(() => {
    const found = this.companies.hasValue() ? this.companies.value() : undefined;
    if (!found) {
      return '';
    }
    if (!found.content.length) {
      return 'No encontramos ninguna empresa con ese nombre.';
    }
    if (found.page.totalPages > 1) {
      return 'Hay más. Escribí más letras para achicar la lista.';
    }
    const { length } = found.content;
    return length === 1 ? '1 empresa encontrada.' : `${length} empresas encontradas.`;
  });

  protected readonly problem = signal<ShipmentProblem | null>(null);
  protected readonly asking = signal(false);
  private readonly key = new RequestKey();
  private created?: number;
  private shortages: Shortage[] = [];
  private gone = false;
  private refused = false;
  private barcodeRefusal?: { ids: number[]; text: string };
  private readonly focusAfterRender = focusLater();
  private readonly banner = viewChild(ProblemBanner);
  private readonly searchBox = viewChild(SearchBox);
  private readonly companyField = viewChild<Field>('company');

  constructor() {
    this.typedCompany
      .pipe(debounceTime(300), takeUntilDestroyed())
      .subscribe((text) => this.companyText.set(searchText(text)));
  }

  protected remove(product: Product): void {
    this.basket.remove(product);
    this.problem.set(null);
    // The button that was used is gone.
    this.focusAfterRender(() => this.searchBox());
  }

  protected changeCompany(): void {
    this.destination.set(null);
    this.companyText.set('');
    this.focusAfterRender(() => this.companyField());
  }

  protected review(): void {
    const problem = this.basket.firstProblem();
    if (!this.destination()) {
      this.complain({ text: 'Elegí a quién le mandás.' });
    } else if (problem) {
      this.complain(problem);
    } else if (!this.basket.lines().length) {
      this.complain({ text: 'Escribí la cantidad de al menos un producto.' });
    } else if (this.basket.lines().length > MAX_PRODUCTS) {
      this.complain({
        text: `Un envío puede tener hasta ${MAX_PRODUCTS} productos. Sacá algunos.`,
      });
    } else {
      this.problem.set(null);
      this.asking.set(true);
    }
  }

  protected readonly dispatch = async () => {
    const body = {
      destinationId: this.destination()!.id,
      lines: this.basket
        .lines()
        .map(({ product, quantity }) => ({ productId: product.id, quantity })),
    };
    const headers = this.key.headersFor(body);
    try {
      const created = await firstValueFrom(
        this.http.post<Shipment>('/api/v1/shipments', body, { headers }),
      );
      this.created = created.id;
    } catch (error) {
      if (apiErrorOf(error)?.code === 'NOT_FOUND') {
        // The company is gone, so nothing was sent. The dialog closes as if it had finished:
        // its message for this code is for other screens.
        this.gone = true;
        return;
      }
      if (apiErrorOf(error)?.code === 'BARCODE_REQUIRED') {
        // Nothing was sent. The dialog closes here too: the way out is on the screen.
        this.barcodeRefusal = { ids: productIdsOf(error), text: errorMessage(error) };
        return;
      }
      // The dialog only passes on the words of the error: what is left is kept here.
      this.shortages = shortagesOf(error);
      throw error;
    }
  };

  /**
   * Somebody took the stock meanwhile. The answer says what is left of what is short: asking for
   * each product again would use up what a person can ask in a minute.
   */
  protected outdated(message: string): void {
    this.refused = true;
    for (const { product } of this.basket.lines()) {
      const short = this.shortages.find(({ productId }) => productId === product.id);
      if (short) {
        this.basket.refresh({ ...product, available: short.available });
      }
    }
    this.products.reload();
    this.complain(this.basket.firstProblem() ?? { text: message });
  }

  protected close(uncertain: boolean): void {
    this.asking.set(false);
    if (this.gone) {
      // Only now: the dialog names the company until it is closed.
      this.gone = false;
      this.changeCompany();
      this.complain({ text: 'Esa empresa ya no está disponible. Elegí otra.' });
    } else if (this.barcodeRefusal) {
      this.complain(this.missingBarcode(this.barcodeRefusal));
      this.barcodeRefusal = undefined;
    } else if (uncertain && !this.refused) {
      this.products.reload();
      this.complain({
        text: 'No sabemos si el envío salió. Fijate en Envíos antes de mandarlo de nuevo.',
      });
    }
    // After a lost answer, a refusal for the stock says that nothing was sent.
    this.refused = false;
  }

  private missingBarcode({ ids, text }: { ids: number[]; text: string }): ShipmentProblem {
    const chosen = this.basket.lines().map(({ product }) => product);
    const missing = ids.flatMap((id) => chosen.filter((product) => product.id === id));
    if (!missing.length) {
      return { text };
    }
    const named = names.format(missing.map(({ name }) => `«${name}»`));
    return missing.length === 1
      ? {
          text: `${named} no tiene código de barras. Cargáselo antes de mandarlo.`,
          product: missing[0],
          withoutBarcode: missing,
        }
      : {
          text: `${named} no tienen código de barras. Cargáselos antes de mandarlos.`,
          withoutBarcode: missing,
        };
  }

  private complain(problem: ShipmentProblem): void {
    this.problem.set(problem);
    this.focusAfterRender(() => this.banner());
  }

  protected dispatched(): void {
    if (this.gone || this.barcodeRefusal) {
      return;
    }
    this.router.navigate(['/shipments', this.created], {
      info: {
        notice: `Despachaste ${unitsText(this.basket.units())}. Ya se descontó de tu stock.`,
      },
    });
  }
}
