import { httpResource } from '@angular/common/http';
import { Component, computed, inject, input, linkedSignal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { whenText } from '../core/formats';
import { Member } from '../team/member.model';
import { Button } from '../ui/button';
import { Chip } from '../ui/chip';
import { DataTable } from '../ui/data-table';
import { Field } from '../ui/field';
import { ListPage, filterList, nothingIn, oneOf, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageState } from '../ui/page-state';
import { Option, Select } from '../ui/select';
import { Done, TYPES, TYPE_NAMES, TYPE_OPTIONS, whatOf, whoOf } from './activity.model';
import { dayOf, daysProblem, endOf, isDay, startOf } from './days';

const URL = '/api/v1/activity';
const dayOrNothing = (value: string | undefined) => (isDay(value ?? '') ? value! : '');

/** Who did what. For a supervisor or an administrator. It does not measure anybody. */
@Component({
  selector: 'app-activity',
  imports: [Button, Chip, DataTable, Field, PageState, Pager, RouterLink, Select],
  templateUrl: './activity.html',
  styleUrls: ['../ui/list.css', './activity.css'],
})
export class Activity {
  private readonly router = inject(Router);

  readonly userId = input('', {
    transform: (value: string | undefined) => (/^\d{1,15}$/.test(value ?? '') ? value! : ''),
  });
  readonly type = input('', { transform: oneOf(TYPE_OPTIONS) });
  readonly from = input('', { transform: dayOrNothing });
  readonly to = input('', { transform: dayOrNothing });
  readonly page = input(1, { transform: pageNumber });

  protected readonly types = TYPES;
  protected readonly typeOptions = TYPE_OPTIONS;
  protected readonly when = whenText;
  protected readonly whatOf = whatOf;
  protected readonly whoOf = whoOf;

  /** What the boxes say, which may be half written. Without an address, the last seven days. */
  protected readonly days = linkedSignal(() => {
    const today = dayOf(new Date());
    const to = this.to() || today;
    return { from: this.from() || dayOf(startOf(to, -6)), to };
  });
  protected readonly problem = computed(() => daysProblem(this.days().from, this.days().to));

  /** The person and the days. The totals do not look at the type: they are there to choose it. */
  private readonly filters = computed(
    () => {
      const { from, to } = this.days();
      return this.problem()
        ? undefined
        : {
            ...(this.userId() && { userId: this.userId() }),
            from: startOf(from).toISOString(),
            to: endOf(to).toISOString(),
          };
    },
    { equal: (a, b) => JSON.stringify(a) === JSON.stringify(b) },
  );
  protected readonly activity = httpResource<ListPage<Done>>(() => {
    const filters = this.filters();
    return (
      filters && {
        url: URL,
        params: { ...filters, ...(this.type() && { type: this.type() }), page: this.page() - 1 },
      }
    );
  });
  protected readonly list = shownPage(
    this.activity,
    () => !!(this.userId() || this.type() || this.from() || this.to()) || this.page() > 1,
  );
  protected readonly nothing = computed(() =>
    nothingIn(this.activity, this.list(), 'Nadie hizo nada en los últimos 7 días'),
  );

  /** The contract has no totals, but each list says how many it has. */
  protected readonly totals = TYPE_NAMES.map((type) => ({
    type,
    page: httpResource<ListPage<Done>>(() => {
      const filters = this.filters();
      return filters && { url: URL, params: { ...filters, type, size: 1 } };
    }),
  }));

  protected readonly people = httpResource<ListPage<Member>>(() => ({
    url: '/api/v1/users',
    params: { size: 100 },
  }));
  protected readonly peopleOptions = computed<Option[]>(() => [
    { value: '', label: 'Todas' },
    ...(this.people.hasValue() ? this.people.value().content : []).map(({ id, name }) => ({
      ...{ value: String(id), label: name },
    })),
  ]);

  protected filterBy(filters: Record<string, string>): void {
    filterList(this.router, filters);
  }

  protected chooseDays(change: { from?: string; to?: string }): void {
    this.days.update((days) => ({ ...days, ...change }));
    if (!this.problem()) {
      this.filterBy(this.days());
    }
  }
}
