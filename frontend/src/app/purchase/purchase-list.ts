import { httpResource } from '@angular/common/http';
import { Component, computed, inject, input } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { moneyText, whenText } from '../core/formats';
import { Session } from '../core/session';
import { ActionBar } from '../ui/action-bar';
import { Button } from '../ui/button';
import { Chip } from '../ui/chip';
import { DataTable } from '../ui/data-table';
import { ListPage, filterList, nothingIn, oneOf, searchText, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageError, PageState } from '../ui/page-state';
import { SearchBox } from '../ui/search-box';
import { Option, Select } from '../ui/select';
import { Tabs, sideTabs } from '../ui/tabs';
import { PurchaseSummary, stateOf, statusOptions } from './purchase.model';
import { EmptyState } from '../ui/empty-state';

const SIDES: Option[] = [
  { value: 'sold', label: 'Los que me hicieron' },
  { value: 'bought', label: 'Los que hice' },
];

@Component({
  selector: 'app-purchase-list',
  imports: [
    EmptyState,
    ActionBar,
    Button,
    Chip,
    DataTable,
    PageError,
    PageState,
    Pager,
    RouterLink,
    SearchBox,
    Select,
    Tabs,
  ],
  templateUrl: './purchase-list.html',
  styleUrl: '../ui/list.css',
})
export class PurchaseList {
  readonly side = input(SIDES[0].value, { transform: oneOf(SIDES) });
  readonly status = input('', { transform: oneOf(statusOptions('BOUGHT')) });
  readonly q = input('', { transform: searchText });
  readonly page = input(1, { transform: pageNumber });

  private readonly router = inject(Router);
  private readonly user = inject(Session).user;
  protected readonly sells = computed(() => this.user()?.sellsToCompanies ?? false);
  protected readonly money = moneyText;
  protected readonly when = whenText;
  protected readonly stateOf = stateOf;
  protected readonly tabs = computed(() => sideTabs(SIDES, this.side()));
  protected readonly seenFrom = computed(() =>
    this.sells() && this.side() === 'sold' ? 'SOLD' : 'BOUGHT',
  );
  protected readonly statusOptions = computed(() => statusOptions(this.seenFrom()));

  /** Who does not sell only has one side, so they see everything without choosing. */
  protected readonly purchases = httpResource<ListPage<PurchaseSummary>>(() => ({
    url: '/api/v1/purchases',
    params: {
      ...(this.sells() && { side: this.seenFrom() }),
      ...(this.status() && { status: this.status() }),
      ...(this.q() && { q: this.q() }),
      sort: 'createdAt,desc',
      page: this.page() - 1,
    },
  }));
  protected readonly list = shownPage(
    this.purchases,
    () => !!this.q() || !!this.status() || this.page() > 1,
  );
  protected readonly explanation = computed(() =>
    this.seenFrom() === 'SOLD' ? 'Acá vas a ver los que te hagan.' : 'Acá vas a ver los que hagas.',
  );
  protected readonly nothing = computed(() =>
    nothingIn(this.purchases, this.list(), 'Todavía no hay pedidos'),
  );

  protected filterBy(status: string): void {
    filterList(this.router, { status });
  }
}
