import { DecimalPipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, computed, inject, input } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { moneyText } from '../core/formats';
import { Session } from '../core/session';
import { ActionBar } from '../ui/action-bar';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { ListPage, oneOf, searchText, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageState } from '../ui/page-state';
import { SearchBox } from '../ui/search-box';
import { Option, Select } from '../ui/select';
import { Product } from './product.model';

const FILTERS: Option[] = [
  { value: '', label: 'Todos' },
  { value: 'with-stock', label: 'Con stock' },
  { value: 'without-stock', label: 'Sin stock' },
];
const PUBLISHED: Option = { value: 'published', label: 'Publicados' };
const SORTS: Option[] = [
  { value: 'name,asc', label: 'Nombre' },
  { value: 'code,asc', label: 'Código' },
  { value: 'stock,asc', label: 'Menos stock' },
  { value: 'stock,desc', label: 'Más stock' },
];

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
    PageState,
    Pager,
    RouterLink,
    SearchBox,
    Select,
  ],
  templateUrl: './stock-list.html',
  styleUrl: './stock-list.css',
})
export class StockList {
  readonly q = input('', { transform: searchText });
  readonly show = input('', { transform: oneOf([...FILTERS, PUBLISHED]) });
  readonly sort = input(SORTS[0].value, { transform: oneOf(SORTS) });
  readonly page = input(1, { transform: pageNumber });

  private readonly router = inject(Router);
  private readonly user = inject(Session).user;
  protected readonly sells = computed(() => this.user()?.sellsToCompanies ?? false);
  protected readonly filters = computed(() => (this.sells() ? [...FILTERS, PUBLISHED] : FILTERS));
  protected readonly money = moneyText;
  protected readonly sorts = SORTS;
  /** It comes with the navigation and not with the history, which would repeat it when going back. */
  protected readonly notice = (
    this.router.currentNavigation()?.extras.info as { notice?: string } | undefined
  )?.notice;
  private readonly filtered = computed(() => !!this.q() || !!this.show() || this.page() > 1);

  /** When the question changes, the resource drops the answer of the previous one. */
  protected readonly products = httpResource<ListPage<Product>>(() => ({
    url: '/api/v1/products',
    params: {
      ...(this.q() && { q: this.q() }),
      ...(this.show() === PUBLISHED.value
        ? { published: true }
        : this.show() && { withoutStock: this.show() === 'without-stock' }),
      sort: this.sort(),
      page: this.page() - 1,
    },
  }));
  protected readonly list = shownPage(this.products, () => this.filtered());
  protected readonly nothing = computed(() => {
    const list = this.list();
    if (this.products.error() || !list || list.content.length) {
      return '';
    }
    return list.filtered ? 'No encontramos nada con esos filtros' : 'Todavía no tenés productos';
  });

  /** A null takes it out of the address. Any change goes back to the first page. */
  protected change(params: { show?: string | null; sort?: string }): void {
    this.router.navigate([], {
      queryParams: { ...params, page: null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }
}
