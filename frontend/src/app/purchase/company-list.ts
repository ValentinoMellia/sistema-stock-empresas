import { httpResource } from '@angular/common/http';
import { Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Company, companyType } from '../core/company';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { ListPage, nothingIn, searchText, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageError, PageState } from '../ui/page-state';
import { SearchBox } from '../ui/search-box';
import { EmptyState } from '../ui/empty-state';

/** A CUIT can be written with its dashes, but it is searched by its 11 numbers. */
const searched = (q: string) => {
  const cuit = q.replace(/[\s-]/g, '');
  return /^\d{11}$/.test(cuit) ? cuit : q;
};

/** Who can be bought from: any company that sells. */
@Component({
  selector: 'app-company-list',
  imports: [EmptyState, Button, DataTable, PageError, PageState, Pager, RouterLink, SearchBox],
  template: `
    <div>
      <h1>¿A quién le comprás?</h1>
      <p>Podés pedirle a cualquier empresa que venda.</p>
    </div>
    <app-search-box #search label="Buscar por nombre o CUIT" [q]="q()" />
    <!-- Always there: a screen reader only announces what changes inside it. -->
    <p class="only-read" role="status">{{ nothing() }}</p>
    @if (companies.error()) {
      <app-page-error [error]="companies.error()" (retry)="companies.reload()" />
    } @else if (list(); as list) {
      @if (list.content.length) {
        <table appDataTable [attr.aria-busy]="companies.isLoading()">
          <thead>
            <tr>
              <th scope="col">Empresa</th>
              <th scope="col">Tipo</th>
              <th scope="col">Entrega</th>
            </tr>
          </thead>
          <tbody>
            @for (company of list.content; track company.id) {
              <tr>
                <td class="title">
                  <!-- Where the list was goes in the address: the catalog has its own q and page. -->
                  <a
                    [routerLink]="['/companies', company.id]"
                    [queryParams]="{ listQ: q() || null, listPage: page() > 1 ? page() : null }"
                    >{{ company.name }}</a
                  >
                </td>
                <td>{{ companyType(company.type) }}</td>
                <td>{{ company.delivers ? 'Lleva la mercadería' : 'Se retira' }}</td>
              </tr>
            }
          </tbody>
        </table>
      } @else if (nothing()) {
        <app-empty-state
          icon="companies"
          [heading]="nothing()"
          [explanation]="
            list.filtered
              ? ''
              : 'Cuando una empresa venda en el sistema, vas a poder pedirle desde acá.'
          "
        >
          @if (list.filtered) {
            <a appButton="secondary" routerLink="." (click)="search.reset('')">Limpiar búsqueda</a>
          }
        </app-empty-state>
      }
      <!-- Only one, also for a page after the last one, so that it keeps the focus. -->
      @if (!nothing()) {
        <app-pager [page]="list.page" />
      }
    } @else {
      <app-page-state kind="loading" />
    }
  `,
  styleUrl: '../ui/list.css',
})
export class CompanyList {
  readonly q = input('', { transform: searchText });
  readonly page = input(1, { transform: pageNumber });

  protected readonly companyType = companyType;
  protected readonly companies = httpResource<ListPage<Company>>(() => ({
    url: '/api/v1/companies',
    params: { ...(this.q() && { q: searched(this.q()) }), sells: true, page: this.page() - 1 },
  }));
  protected readonly list = shownPage(this.companies, () => !!this.q() || this.page() > 1);
  protected readonly nothing = computed(() =>
    this.list()?.page.number
      ? ''
      : nothingIn(
          this.companies,
          this.list(),
          'Todavía no hay empresas que vendan',
          'No encontramos ninguna empresa que venda con ese nombre',
        ),
  );
}
