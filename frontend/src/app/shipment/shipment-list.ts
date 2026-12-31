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
import { STATUSES, ShipmentSummary } from './shipment.model';
import { EmptyState } from '../ui/empty-state';

const SIDES: Option[] = [
  { value: 'sent', label: 'Los que mando' },
  { value: 'received', label: 'Los que recibo' },
];
const STATUS_OPTIONS: Option[] = [
  { value: '', label: 'Todos' },
  ...Object.entries(STATUSES).map(([value, { label }]) => ({ value, label })),
];

@Component({
  selector: 'app-shipment-list',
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
  templateUrl: './shipment-list.html',
  styleUrl: '../ui/list.css',
})
export class ShipmentList {
  readonly side = input(SIDES[0].value, { transform: oneOf(SIDES) });
  readonly status = input('', { transform: oneOf(STATUS_OPTIONS) });
  readonly q = input('', { transform: searchText });
  readonly page = input(1, { transform: pageNumber });

  private readonly router = inject(Router);
  private readonly user = inject(Session).user;
  protected readonly sells = computed(() => this.user()?.sellsToCompanies ?? false);
  protected readonly statusOptions = STATUS_OPTIONS;
  protected readonly statuses = STATUSES;
  protected readonly money = moneyText;
  protected readonly when = whenText;
  protected readonly tabs = computed(() => sideTabs(SIDES, this.side()));

  /**
   * Who does not sell sees all together: they only receive, but if they stopped selling with
   * something on its way they still have to be able to find it.
   */
  protected readonly shipments = httpResource<ListPage<ShipmentSummary>>(() => ({
    url: '/api/v1/shipments',
    params: {
      ...(this.sells() && { side: this.side().toUpperCase() }),
      ...(this.status() && { status: this.status() }),
      ...(this.q() && { q: this.q() }),
      sort: 'createdAt,desc',
      page: this.page() - 1,
    },
  }));
  protected readonly list = shownPage(
    this.shipments,
    () => !!this.q() || !!this.status() || this.page() > 1,
  );
  /** Who does not sell only receives. */
  protected readonly explanation = computed(() =>
    this.sells() && this.side() === 'sent'
      ? 'Acá vas a ver los que mandes.'
      : 'Acá vas a ver los que recibas.',
  );
  protected readonly nothing = computed(() =>
    nothingIn(this.shipments, this.list(), 'Todavía no hay envíos'),
  );

  protected filterBy(status: string): void {
    filterList(this.router, { status });
  }
}
