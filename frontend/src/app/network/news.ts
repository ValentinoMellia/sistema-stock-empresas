import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { isGone, mayBeDone } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { moneyText, whenText } from '../core/formats';
import { Session } from '../core/session';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Chip } from '../ui/chip';
import { DataTable } from '../ui/data-table';
import { UNCERTAIN } from '../ui/list-actions';
import { ListPage, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageError, PageState } from '../ui/page-state';
import { TakeFocus } from '../ui/take-focus';
import { CHANGES, CatalogChange, Membership } from './network.model';
import { EmptyState } from '../ui/empty-state';

/** What the suppliers changed, in the networks this company is in. */
@Component({
  selector: 'app-news',
  imports: [
    EmptyState,
    Banner,
    Button,
    Chip,
    DataTable,
    PageError,
    PageState,
    Pager,
    RouterLink,
    TakeFocus,
  ],
  templateUrl: './news.html',
  styleUrl: '../ui/detail.css',
})
export class News {
  private readonly http = inject(HttpClient);

  readonly page = input(1, { transform: pageNumber });

  /** Joining a network is decided by whoever manages the company. */
  protected readonly isAdmin = inject(Session).user()?.role === 'ADMIN';
  protected readonly changes = CHANGES;
  protected readonly when = whenText;
  protected readonly money = (price: number | null) => (price === null ? '-' : moneyText(price));
  protected readonly news = httpResource<ListPage<CatalogChange>>(() => ({
    url: '/api/v1/news',
    params: { page: this.page() - 1 },
  }));
  protected readonly invitations = httpResource<ListPage<Membership>>(() =>
    this.isAdmin ? { url: '/api/v1/memberships', params: { status: 'INVITED' } } : undefined,
  );
  protected readonly list = shownPage(this.news, () => false);
  protected readonly invited = shownPage(this.invitations, () => false);
  /** The newest of all, which is only in the first page. Zero if there is nothing new to mark. */
  protected readonly newest = computed(() => {
    const list = this.list();
    const rows = list?.content ?? [];
    return list?.page.number === 0 && this.page() === 1 && rows.some(({ isNew }) => isNew)
      ? Math.max(...rows.map(({ id }) => id))
      : 0;
  });

  protected readonly working = signal(false);
  protected readonly notice = signal('');
  protected readonly warning = signal('');

  protected markSeen(): Promise<void> {
    return this.send(
      this.http.put('/api/v1/news/seen', { lastSeenId: this.newest() }),
      'Marcamos todas como vistas.',
    );
  }

  protected answer({ networkId, company }: Membership, accept: boolean): Promise<void> {
    return this.send(
      this.http.post(`/api/v1/memberships/${networkId}/${accept ? 'accept' : 'reject'}`, null),
      accept ? `Ya estás en la red de ${company}.` : `Rechazaste la invitación de ${company}.`,
      // The supplier cancelled it first.
      'Esa invitación ya no está disponible.',
    );
  }

  /** Reads all again also if it failed: another person may have answered, or the answer was lost. */
  private async send(
    request: ReturnType<HttpClient['put']>,
    notice: string,
    gone?: string,
  ): Promise<void> {
    if (this.working()) {
      return;
    }
    this.working.set(true);
    this.notice.set('');
    this.warning.set('');
    try {
      await firstValueFrom(request);
      this.notice.set(notice);
    } catch (error) {
      if (gone && isGone(error)) {
        this.warning.set(gone);
      } else {
        this.warning.set(mayBeDone(error) ? UNCERTAIN : errorMessage(error));
      }
    } finally {
      this.working.set(false);
      this.news.reload();
      this.invitations.reload();
    }
  }
}
