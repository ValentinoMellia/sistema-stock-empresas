import { DecimalPipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, computed, inject, input, linkedSignal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Subject, debounceTime } from 'rxjs';
import { Session } from '../core/session';
import { ActionBar } from '../ui/action-bar';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { Field } from '../ui/field';
import { PageInfo, Pager } from '../ui/pager';
import { PageState } from '../ui/page-state';
import { Option, Select } from '../ui/select';
import { Product } from './product.model';

interface ProductPage {
  content: Product[];
  page: PageInfo;
}

const FILTERS: Option[] = [
  { value: '', label: 'Todos' },
  { value: 'with-stock', label: 'Con stock' },
  { value: 'without-stock', label: 'Sin stock' },
];
const SORTS: Option[] = [
  { value: 'name,asc', label: 'Nombre' },
  { value: 'code,asc', label: 'Código' },
  { value: 'stock,asc', label: 'Menos stock' },
  { value: 'stock,desc', label: 'Más stock' },
];

/** What the address says, if it is one of the options. Anyone can write there. */
const oneOf = (options: Option[]) => (value: string | undefined) =>
  options.some((option) => option.value === value) ? value! : options[0].value;

const pageNumber = (value: string | undefined) =>
  /^[1-9]\d{0,5}$/.test(value ?? '') ? +value! : 1;

/**
 * The search, the filter, the order and the page live in the address: going back, reloading or
 * sharing it gives the same list.
 */
@Component({
  selector: 'app-stock-list',
  imports: [
    ActionBar,
    Banner,
    Button,
    DataTable,
    DecimalPipe,
    Field,
    PageState,
    Pager,
    RouterLink,
    Select,
  ],
  templateUrl: './stock-list.html',
  styleUrl: './stock-list.css',
})
export class StockList {
  readonly q = input('', { transform: (value: string | undefined) => (value ?? '').slice(0, 160) });
  readonly show = input('', { transform: oneOf(FILTERS) });
  readonly sort = input(SORTS[0].value, { transform: oneOf(SORTS) });
  readonly page = input(1, { transform: pageNumber });

  private readonly router = inject(Router);
  private readonly user = inject(Session).user;
  protected readonly sells = computed(() => this.user()?.sellsToCompanies ?? false);
  protected readonly filters = FILTERS;
  protected readonly sorts = SORTS;
  protected readonly notice = this.router.currentNavigation()?.extras.state?.['notice'] as
    string | undefined;
  protected readonly filtered = computed(() => !!this.q() || !!this.show() || this.page() > 1);

  /** When the question changes, the resource drops the answer of the previous one. */
  protected readonly products = httpResource<ProductPage>(() => ({
    url: '/api/v1/products',
    params: {
      ...(this.q() && { q: this.q() }),
      ...(this.show() && { withoutStock: this.show() === 'without-stock' }),
      sort: this.sort(),
      page: this.page() - 1,
    },
  }));
  /** Keeps the previous rows until the new ones arrive, so the screen does not jump. */
  protected readonly list = linkedSignal<ProductPage | undefined, ProductPage | undefined>({
    source: () => (this.products.hasValue() ? this.products.value() : undefined),
    computation: (arrived, previous) => arrived ?? previous?.value,
  });

  protected readonly typed = new Subject<string>();

  constructor() {
    this.typed
      .pipe(debounceTime(300), takeUntilDestroyed())
      .subscribe((text) => this.change({ q: text.trim() || null }));
  }

  /** A null takes it out of the address. Any change goes back to the first page. */
  protected change(params: { q?: string | null; show?: string | null; sort?: string }): void {
    this.router.navigate([], {
      queryParams: { ...params, page: null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }
}
