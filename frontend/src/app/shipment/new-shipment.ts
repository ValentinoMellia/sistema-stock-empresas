import { DecimalPipe } from '@angular/common';
import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Subject, debounceTime, firstValueFrom, map } from 'rxjs';
import { apiErrorOf } from '../core/api-error.model';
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
import { Shipment } from './shipment.model';

/** What was written for a product. It stays while the person searches others. */
interface Chosen {
  product: Product;
  text: string;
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
  private readonly companyText = toSignal(
    this.typedCompany.pipe(
      debounceTime(300),
      map((text) => text.trim()),
    ),
    { initialValue: '' },
  );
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
    const total = lines.reduce((sum, line) => sum + line.quantity * (line.product.price ?? 0), 0);
    const products = lines.length === 1 ? '1 producto' : `${lines.length} productos`;
    return `${products}, ${unitsText(this.quantity())}. Total: ${moneyText(total)}`;
  });

  protected readonly error = signal('');
  protected readonly asking = signal(false);
  private readonly key = new RequestKey();
  private created?: number;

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
    return quantity > product.available ? `Solo hay ${unitsText(product.available)}.` : '';
  }

  protected write(product: Product, text: string): void {
    this.chosen.update((chosen) => new Map(chosen).set(product.id, { product, text }));
  }

  protected review(): void {
    const wrong = this.latest().find(({ product, text }) => this.problemOf(product, text));
    if (!this.destination()) {
      this.error.set('Elegí a quién le mandás.');
    } else if (wrong) {
      this.error.set(`Revisá la cantidad de «${wrong.product.name}».`);
    } else if (!this.lines().length) {
      this.error.set('Escribí la cantidad de al menos un producto.');
    } else {
      this.error.set('');
      this.asking.set(true);
    }
  }

  protected readonly dispatch = async () => {
    const body = {
      destinationId: this.destination()!.id,
      lines: this.lines().map(({ product, quantity }) => ({ productId: product.id, quantity })),
    };
    try {
      const headers = this.key.headersFor(body);
      const created = await firstValueFrom(
        this.http.post<Shipment>('/api/v1/shipments', body, { headers }),
      );
      this.created = created.id;
    } catch (error) {
      if (apiErrorOf(error)?.code === 'NOT_ENOUGH_STOCK') {
        this.products.reload();
      }
      throw error;
    }
  };

  protected dispatched(): void {
    this.router.navigate(['/shipments', this.created], {
      info: { notice: `Despachaste ${unitsText(this.quantity())}. Ya no están en tu stock.` },
    });
  }
}
