import { httpResource } from '@angular/common/http';
import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { isGone } from '../core/api-error.model';
import { Session } from '../core/session';
import { ActionBar } from '../ui/action-bar';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { ListPage } from '../ui/list-page';
import { PageError, PageState } from '../ui/page-state';
import { BUYING, Pending, SELLING, Task, detailOf, nameOf } from './tasks';

/** What waits for this company, before anything else. */
@Component({
  selector: 'app-home',
  imports: [ActionBar, Button, DataTable, PageError, PageState, RouterLink],
  templateUrl: './home.html',
  styles: `
    h2 {
      margin-top: 14px;
    }
    a:not([appButton]) {
      display: inline-flex;
      align-items: center;
      min-height: var(--touch);
    }
  `,
})
export class Home {
  private readonly user = inject(Session).user()!;
  protected readonly sells = this.user.sellsToCompanies;
  protected readonly nameOf = nameOf;
  protected readonly detailOf = detailOf;

  /** A company that stopped selling still has to close what it had sent. */
  private readonly lists = [
    ...SELLING.filter(({ list }) => this.sells || list === 'shipments'),
    ...BUYING,
  ].map((task) => ({
    task,
    page: httpResource<ListPage<Pending>>(() => ({
      url: `/api/v1/${task.list}`,
      // The one that waits the longest goes first.
      params: { side: task.side, status: task.status, sort: 'createdAt,asc' },
    })),
  }));
  /** The error of the first list that failed. */
  protected readonly failure = computed(() =>
    this.lists.map((list) => this.errorOf(list)).find((error) => error),
  );
  protected readonly ready = computed(() =>
    this.lists.every(({ page }) => page.hasValue() || isGone(page.error())),
  );
  private readonly found = computed(() =>
    this.lists
      // The value of a list with an error cannot be read.
      .map(({ task, page }) => ({ task, value: page.hasValue() ? page.value() : undefined }))
      .map(({ task, value }) => ({
        task,
        rows: value?.content ?? [],
        total: value?.page.totalElements ?? 0,
      }))
      .filter(({ total }) => total),
  );
  protected readonly groups = computed(() =>
    [
      { heading: '', lists: this.found().filter(({ task }) => !task.others) },
      {
        heading: 'Esperando a otra empresa',
        lists: this.found().filter(({ task }) => task.others),
      },
    ].filter(({ lists }) => lists.length),
  );
  protected readonly heading = computed(() => {
    const count = this.found()
      .filter(({ task }) => !task.others)
      .reduce((sum, { total }) => sum + total, 0);
    if (!count) {
      return 'No tenés nada pendiente';
    }
    return count === 1 ? 'Tenés 1 cosa para hacer' : `Tenés ${count} cosas para hacer`;
  });

  protected readonly addressOf = ({ list, screen }: Task, { id }: Pending) => [
    ...[`/${list}`, id],
    ...(screen ? [screen] : []),
  ];

  protected readonly filterOf = ({ side, status }: Task) => ({
    ...{ side: side.toLowerCase(), status },
  });

  protected retry(): void {
    this.lists.filter((list) => this.errorOf(list)).forEach(({ page }) => page.reload());
  }

  /** The server does not have purchases yet: a 404 of them is an empty list, not an error. */
  private errorOf({ task, page }: (typeof this.lists)[number]) {
    const error = page.error();
    return task.list === 'purchases' && isGone(error) ? undefined : error;
  }
}
