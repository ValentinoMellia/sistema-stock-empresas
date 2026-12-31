import { HttpClient, httpResource } from '@angular/common/http';
import { Component, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { isGone } from '../core/api-error.model';
import { whenText } from '../core/formats';
import { ActionDialog } from '../ui/action-dialog';
import { Back } from '../ui/back';
import { Banner } from '../ui/banner';
import { DataTable } from '../ui/data-table';
import { ListActions } from '../ui/list-actions';
import { ListPage, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageError, PageState } from '../ui/page-state';
import { TakeFocus } from '../ui/take-focus';
import { Membership } from './network.model';
import { EmptyState } from '../ui/empty-state';

/** The networks of others that this company joined. Only for its administrator. */
@Component({
  selector: 'app-my-networks',
  imports: [
    EmptyState,
    ActionDialog,
    Back,
    Banner,
    DataTable,
    PageError,
    PageState,
    Pager,
    RouterLink,
    TakeFocus,
  ],
  template: `
    <a appBack routerLink="/news">Novedades</a>
    <h1>Redes en las que estás</h1>
    @if (act.notice(); as notice) {
      <app-banner appTakeFocus tone="ok" [heading]="notice" />
    }
    @if (act.warning(); as warning) {
      <app-banner appTakeFocus tone="warn" [heading]="warning" />
    }
    @if (memberships.error()) {
      <app-page-error [error]="memberships.error()" (retry)="memberships.reload()" />
    } @else if (list(); as list) {
      @if (list.content.length) {
        <table appDataTable [attr.aria-busy]="memberships.isLoading()">
          <thead>
            <tr>
              <th scope="col">Proveedor</th>
              <th scope="col">Red</th>
              <th scope="col">Desde</th>
              <th scope="col"><span class="only-read">Salir</span></th>
            </tr>
          </thead>
          <tbody>
            @for (membership of list.content; track membership.networkId) {
              <tr>
                <td class="title">{{ membership.company }}</td>
                <td>{{ membership.network }}</td>
                <td class="keep" data-label="Desde">
                  {{ membership.since && when(membership.since) }}
                </td>
                <td class="aside">
                  <button
                    type="button"
                    [attr.aria-label]="'Salir de la red de ' + membership.company"
                    (click)="act.ask(membership)"
                  >
                    Salir
                  </button>
                </td>
              </tr>
            }
          </tbody>
        </table>
        <app-pager [page]="list.page" />
      } @else if (list.page.totalElements) {
        <app-empty-state icon="news" heading="No queda nada en esta página">
          <a routerLink=".">Ver la primera página</a>
        </app-empty-state>
      } @else {
        <app-empty-state
          icon="news"
          heading="No estás en ninguna red"
          explanation="Sirven para enterarte de los cambios de tus proveedores. Las invitaciones llegan a Novedades."
        />
      }
    } @else {
      <app-page-state kind="loading" />
    }
    @if (act.chosen(); as membership) {
      <app-action-dialog
        [heading]="'¿Salir de la red de ' + membership.company + '?'"
        button="Salir de la red"
        [run]="leave"
        (outdated)="act.warning.set($event)"
        (closed)="act.closed($event)"
      >
        <p>No vas a recibir sus avisos. Podés seguir pidiéndole.</p>
      </app-action-dialog>
    }
  `,
  styleUrl: '../ui/row-button.css',
})
export class MyNetworks {
  private readonly http = inject(HttpClient);

  readonly page = input(1, { transform: pageNumber });

  protected readonly when = whenText;
  protected readonly memberships = httpResource<ListPage<Membership>>(() => ({
    url: '/api/v1/memberships',
    params: { status: 'ACTIVE', page: this.page() - 1 },
  }));
  protected readonly list = shownPage(this.memberships, () => false);
  protected readonly act = new ListActions<Membership>(() => this.memberships.reload());

  protected readonly leave = async () => {
    const { networkId, company } = this.act.chosen()!;
    try {
      await firstValueFrom(this.http.post(`/api/v1/memberships/${networkId}/leave`, null));
    } catch (error) {
      // The supplier took them out first: that is what they wanted.
      if (!isGone(error)) {
        throw error;
      }
    }
    this.act.finish(`Ya no estás en la red de ${company}.`);
  };
}
