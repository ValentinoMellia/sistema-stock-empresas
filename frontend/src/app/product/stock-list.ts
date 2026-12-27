import { DecimalPipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import {
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Subject, debounceTime, filter } from 'rxjs';
import { moneyText } from '../core/formats';
import { Session } from '../core/session';
import { ActionBar } from '../ui/action-bar';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { Field } from '../ui/field';
import { PageInfo, Pager, pageNumber } from '../ui/pager';
import { PageState } from '../ui/page-state';
import { Option, Select } from '../ui/select';
import { Product } from './product.model';

interface ProductPage {
  content: Product[];
  page: PageInfo;
}

interface ShownPage extends ProductPage {
  filtered: boolean;
}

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

/** What the address says, if it is one of the options. Anyone can write there. */
const oneOf = (options: Option[]) => (value: string | undefined) =>
  options.some((option) => option.value === value) ? value! : options[0].value;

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
  protected readonly products = httpResource<ProductPage>(() => ({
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
  /**
   * Keeps the previous rows until the new ones arrive, so the screen does not jump. Each answer
   * remembers if it was filtered: the address may already say something else.
   */
  protected readonly list = linkedSignal<ProductPage | undefined, ShownPage | undefined>({
    source: () => (this.products.hasValue() ? this.products.value() : undefined),
    computation: (arrived, previous) =>
      arrived ? { ...arrived, filtered: untracked(this.filtered) } : previous?.value,
  });
  protected readonly nothing = computed(() => {
    const list = this.list();
    if (this.products.error() || !list || list.content.length) {
      return '';
    }
    return list.filtered ? 'No encontramos nada con esos filtros' : 'Todavía no tenés productos';
  });

  /** What is in the search box. It runs ahead of the address while the person types. */
  protected readonly text = signal('');
  /** A null forgets what was waiting. */
  private readonly typed = new Subject<string | null>();
  private sent?: string;

  constructor() {
    this.typed
      .pipe(
        debounceTime(300),
        filter((text) => text !== null),
        takeUntilDestroyed(),
      )
      .subscribe((text) => this.search(text.trim()));
    effect(() => {
      const q = this.q();
      // The search of this box coming back: writing it again would erase what was typed since.
      if (q !== this.sent) {
        this.reset(q);
      }
      this.sent = undefined;
    });
  }

  protected type(text: string): void {
    this.text.set(text);
    this.typed.next(text);
  }

  /** Leaves the box with this text and forgets what was waiting to be searched. */
  protected reset(text: string): void {
    this.text.set(text);
    this.typed.next(null);
  }

  private search(q: string): void {
    if (q !== this.q()) {
      this.sent = q;
      this.change({ q: q || null });
    }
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
