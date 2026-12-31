import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, input, linkedSignal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Observable, Subject, debounceTime, forkJoin, map, of, switchMap } from 'rxjs';
import { whenText } from '../core/formats';
import { Member } from '../team/member.model';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Chip } from '../ui/chip';
import { DataTable } from '../ui/data-table';
import { Field } from '../ui/field';
import { ListPage, filterList, nothingIn, oneOf, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageError, PageState } from '../ui/page-state';
import { Option, Select } from '../ui/select';
import { Done, TYPES, TYPE_NAMES, TYPE_OPTIONS, whatOf, whoOf } from './activity.model';
import { dayOf, daysProblem, endOf, isDay, startOf } from './days';
import { EmptyState } from '../ui/empty-state';

const URL = '/api/v1/activity';
const dayOrNothing = (value: string | undefined) => (isDay(value ?? '') ? value! : '');

/** Who did what. For a supervisor or an administrator. It does not measure anybody. */
@Component({
  selector: 'app-activity',
  imports: [
    EmptyState,
    Banner,
    Button,
    Chip,
    DataTable,
    Field,
    PageError,
    PageState,
    Pager,
    RouterLink,
    Select,
  ],
  templateUrl: './activity.html',
  styleUrls: ['../ui/list.css', './activity.css'],
})
export class Activity {
  private readonly router = inject(Router);
  private readonly http = inject(HttpClient);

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

  /** What is being shown. Without an address, the last seven days. */
  private readonly shown = computed(() => {
    const to = this.to() || dayOf(new Date());
    return { from: this.from() || dayOf(startOf(to, -6)), to };
  });
  /** What the boxes say. */
  protected readonly days = linkedSignal(() => this.shown());
  protected readonly problem = computed(() => daysProblem(this.days().from, this.days().to));
  /** Which of the two boxes has the problem. */
  protected readonly missingEnd = computed(() => isDay(this.days().from) && !isDay(this.days().to));
  /** Each key gives a whole date: without waiting, writing one would ask for several. */
  private readonly written = new Subject<void>();
  private waiting: { from?: string; to?: string } = {};

  /** The person and the days. The totals do not look at the type: they are there to choose it. */
  private readonly filters = computed(
    () => {
      const { from, to } = this.shown();
      return daysProblem(from, to)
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

  /** Everybody, to choose from. If one page is missing, all of them are: a part would look complete. */
  protected readonly people = rxResource({ stream: () => this.everybody() });
  private readonly names = computed<Option[]>(() =>
    (this.people.hasValue() ? this.people.value() : []).map(({ id, name }) => ({
      ...{ value: String(id), label: name },
    })),
  );
  protected readonly peopleOptions = computed<Option[]>(() => [
    { value: '', label: 'Todas' },
    ...this.names(),
    // The list is filtered by them, so the box cannot say that it shows everybody.
    ...(this.userId() &&
    !this.people.isLoading() &&
    !this.names().some(({ value }) => value === this.userId())
      ? [
          {
            value: this.userId(),
            label: this.people.error() ? 'Persona elegida' : 'Persona no encontrada',
          },
        ]
      : []),
  ]);

  private readonly optional = [this.people, ...this.totals.map(({ page }) => page)];
  protected readonly incomplete = computed(() => this.optional.some((one) => one.error()));

  constructor() {
    this.written.pipe(debounceTime(300), takeUntilDestroyed()).subscribe(() => {
      this.days.update((days) => ({ ...days, ...this.waiting }));
      this.waiting = {};
      if (!this.problem()) {
        this.filterBy(this.days());
      }
    });
  }

  /** The server gives up to 100 at a time. The first page says how many more there are. */
  private everybody(): Observable<Member[]> {
    const ask = (params: Record<string, number>) =>
      this.http.get<ListPage<Member>>('/api/v1/users', { params: { size: 100, ...params } });
    return ask({}).pipe(
      switchMap((first) => {
        const rest = Array.from({ length: Math.max(first.page.totalPages - 1, 0) }, (_, i) =>
          ask({ page: i + 1 }),
        );
        return rest.length ? forkJoin([of(first), ...rest]) : of([first]);
      }),
      map((pages) => {
        // If somebody joins between two pages, one person comes in both.
        const people = pages.flatMap(({ content }) => content);
        return [...new Map(people.map((person) => [person.id, person])).values()];
      }),
    );
  }

  protected retry(): void {
    [this.activity, ...this.optional].filter((one) => one.error()).forEach((one) => one.reload());
  }

  protected filterBy(filters: Record<string, string>): void {
    filterList(this.router, filters);
  }

  protected chooseDays(change: { from?: string; to?: string }): void {
    this.waiting = { ...this.waiting, ...change };
    this.written.next();
  }
}
