import { DecimalPipe } from '@angular/common';
import { HttpClient, httpResource } from '@angular/common/http';
import {
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Subject, debounceTime, firstValueFrom } from 'rxjs';
import { Company, companyType } from '../core/company';
import { moneyText, unitsText } from '../core/formats';
import { RequestKey } from '../core/request-key';
import { Session } from '../core/session';
import { Product } from '../product/product.model';
import { wholeNumber } from '../product/quantity';
import { ActionBar } from '../ui/action-bar';
import { ActionDialog } from '../ui/action-dialog';
import { Back } from '../ui/back';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { Field } from '../ui/field';
import { ListPage, searchText, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageState } from '../ui/page-state';
import { SearchBox } from '../ui/search-box';
import { TakeFocus } from '../ui/take-focus';
import { Shipment, totalOf } from './shipment.model';

/** What was written for a product. It stays while the person searches others. */
interface Chosen {
  product: Product;
  text: string;
}

interface Problem {
  text: string;
  /** It may be in another page of the list, so it can be taken out from the message. */
  product?: Product;
}

/** Dispatches something that was agreed outside, such as by phone. */
@Component({
  selector: 'app-new-shipment',
  imports: [
    ActionBar,
    ActionDialog,
    Back,
    Banner,
    Button,
    DataTable,
    DecimalPipe,
    Field,
    PageState,
    Pager,
    RouterLink,
    SearchBox,
    TakeFocus,
  ],
  templateUrl: './new-shipment.html',
  styleUrl: './new-shipment.css',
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

  private readonly chosen = signal<ReadonlyMap<number, Chosen>>(new Map());
  /** With the stock of the list when it is there: it is newer than when the quantity was written. */
  private readonly latest = computed(() =>
    [...this.chosen().values()].map(({ product, text }) => ({
      product: this.list()?.content.find(({ id }) => id === product.id) ?? product,
      text,
    })),
  );
  protected readonly lines = computed(() =>
    this.latest()
      .map(({ product, text }) => ({ product, quantity: wholeNumber(text) ?? 0 }))
      .filter(({ quantity }) => quantity > 0),
  );
  protected readonly quantity = computed(() =>
    this.lines().reduce((total, { quantity }) => total + quantity, 0),
  );
  protected readonly summary = computed(() => {
    const lines = this.lines();
    if (!lines.length) {
      return '';
    }
    const total = totalOf(
      lines.map(({ product, quantity }) => ({ price: product.price, quantity })),
    );
    const products = lines.length === 1 ? '1 producto' : `${lines.length} productos`;
    return (
      `${products}, ${unitsText(this.quantity())}.` +
      (total === null ? '' : ` Total: ${moneyText(total)}`)
    );
  });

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

  protected readonly problem = signal<Problem | null>(null);
  protected readonly asking = signal(false);
  private readonly key = new RequestKey();
  private created?: number;
  private readonly injector = inject(Injector);
  private readonly banner = viewChild('problem', { read: ElementRef<HTMLElement> });
  private readonly searchBox = viewChild(SearchBox);
  private readonly companyField = viewChild<Field>('company');

  constructor() {
    this.typedCompany
      .pipe(debounceTime(300), takeUntilDestroyed())
      .subscribe((text) => this.companyText.set(text.trim()));
  }

  protected textOf(product: Product): string {
    return this.chosen().get(product.id)?.text ?? '';
  }

  protected problemOf(product: Product, text = this.textOf(product)): string {
    if (!text.trim()) {
      return '';
    }
    const quantity = wholeNumber(text);
    if (quantity === null) {
      return 'Escribí un número entero.';
    }
    if (quantity <= product.available) {
      return '';
    }
    return product.available ? `Solo hay ${unitsText(product.available)}.` : 'No queda ninguna.';
  }

  protected write(product: Product, text: string): void {
    this.chosen.update((chosen) => new Map(chosen).set(product.id, { product, text }));
  }

  protected remove(product: Product): void {
    this.chosen.update((chosen) => new Map([...chosen].filter(([id]) => id !== product.id)));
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
    if (!this.destination()) {
      this.complain({ text: 'Elegí a quién le mandás.' });
    } else if (this.complainOfQuantity(this.latest())) {
      return;
    } else if (!this.lines().length) {
      this.complain({ text: 'Escribí la cantidad de al menos un producto.' });
    } else {
      this.problem.set(null);
      this.asking.set(true);
    }
  }

  protected readonly dispatch = async () => {
    const body = {
      destinationId: this.destination()!.id,
      lines: this.lines().map(({ product, quantity }) => ({ productId: product.id, quantity })),
    };
    const headers = this.key.headersFor(body);
    const created = await firstValueFrom(
      this.http.post<Shipment>('/api/v1/shipments', body, { headers }),
    );
    this.created = created.id;
  };

  /** Somebody took the stock meanwhile. Reads again what was chosen, to say which one is short. */
  protected async outdated(message: string): Promise<void> {
    try {
      const products = await Promise.all(
        this.lines().map(({ product }) =>
          firstValueFrom(this.http.get<Product>(`/api/v1/products/${product.id}`)),
        ),
      );
      // Only the product: the quantity may have been written again while waiting.
      products.forEach((product) => this.write(product, this.textOf(product)));
      this.products.reload();
      if (!this.complainOfQuantity([...this.chosen().values()])) {
        this.complain({ text: message });
      }
    } catch {
      this.complain({ text: message });
    }
  }

  protected close(uncertain: boolean): void {
    this.asking.set(false);
    if (uncertain) {
      this.products.reload();
      this.complain({
        text: 'No sabemos si el envío salió. Fijate en Envíos antes de mandarlo de nuevo.',
      });
    }
  }

  private complainOfQuantity(chosen: Chosen[]): boolean {
    const wrong = chosen.find(({ product, text }) => this.problemOf(product, text));
    if (wrong) {
      const { product, text } = wrong;
      const problem = this.problemOf(product, text);
      this.complain({
        text: `«${product.name}»: ${problem[0].toLowerCase()}${problem.slice(1)}`,
        product,
      });
    }
    return !!wrong;
  }

  private complain(problem: Problem): void {
    this.problem.set(problem);
    this.focusAfterRender(() => this.banner()?.nativeElement);
  }

  private focusAfterRender(find: () => { focus(): void } | undefined): void {
    afterNextRender(() => find()?.focus(), { injector: this.injector });
  }

  protected dispatched(): void {
    this.router.navigate(['/shipments', this.created], {
      info: { notice: `Despachaste ${unitsText(this.quantity())}. Ya se descontó de tu stock.` },
    });
  }
}
