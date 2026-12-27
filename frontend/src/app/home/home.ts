import { httpResource } from '@angular/common/http';
import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { COMPANY_ROLES } from '../core/guards';
import { Session } from '../core/session';
import { ActionBar } from '../ui/action-bar';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { ListPage } from '../ui/list-page';
import { PageState } from '../ui/page-state';
import { BUYING, Pending, SELLING, Task, detailOf, nameOf } from './tasks';

/** What waits for this company, before anything else. */
@Component({
  selector: 'app-home',
  imports: [ActionBar, Button, DataTable, PageState, RouterLink],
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
  /** The platform has no purchases. Its screens are built by F13. */
  protected readonly inCompany = COMPANY_ROLES.includes(this.user.role);
  protected readonly sells = this.user.sellsToCompanies;
  protected readonly nameOf = nameOf;
  protected readonly detailOf = detailOf;

  /** A company that stopped selling still has to close what it had sent. */
  private readonly lists = (this.inCompany
    ? [...SELLING.filter(({ list }) => this.sells || list === 'shipments'), ...BUYING]
    : []
  ).map((task) => ({
    task,
    page: httpResource<ListPage<Pending>>(() => ({
      url: `/api/v1/${task.list}`,
      // The one that waits the longest goes first.
      params: { side: task.side, status: task.status, sort: 'createdAt,asc' },
    })),
  }));
  protected readonly failed = computed(() => this.lists.some(({ page }) => page.error()));
  protected readonly ready = computed(() => this.lists.every(({ page }) => page.hasValue()));
  private readonly found = computed(() =>
    this.lists
      .map(({ task, page }) => ({
        task,
        rows: page.value()!.content,
        total: page.value()!.page.totalElements,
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
    this.lists.filter(({ page }) => page.error()).forEach(({ page }) => page.reload());
  }
}
