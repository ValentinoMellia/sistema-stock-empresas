import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, input } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { cuitText } from '../account/cuit';
import { companyType } from '../core/company';
import { whenText } from '../core/formats';
import { ActionDialog } from '../ui/action-dialog';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Chip } from '../ui/chip';
import { DataTable } from '../ui/data-table';
import { ListActions } from '../ui/list-actions';
import { ListPage, oneOf, searchText, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageState } from '../ui/page-state';
import { SearchBox } from '../ui/search-box';
import { Option, Select } from '../ui/select';
import { TakeFocus } from '../ui/take-focus';

/** What the platform knows of a company. Nothing of its stock, purchases or shipments. */
interface RegisteredCompany {
  id: number;
  name: string;
  cuit: string;
  type: string;
  createdAt: string;
  suspended: boolean;
  suspensionReason: string | null;
}

const STATUS_OPTIONS: Option[] = [
  { value: '', label: 'Todas' },
  { value: 'active', label: 'Activas' },
  { value: 'suspended', label: 'Suspendidas' },
];

@Component({
  selector: 'app-registered-companies',
  imports: [
    ...[ActionDialog, Banner, Button, Chip, DataTable, PageState, Pager, RouterLink, SearchBox],
    ...[Select, TakeFocus],
  ],
  templateUrl: './registered-companies.html',
  styleUrls: ['../ui/list.css', '../ui/row-button.css'],
})
export class RegisteredCompanies {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  readonly q = input('', { transform: searchText });
  readonly status = input('', { transform: oneOf(STATUS_OPTIONS) });
  readonly page = input(1, { transform: pageNumber });

  protected readonly statusOptions = STATUS_OPTIONS;
  protected readonly companyType = companyType;
  protected readonly cuitText = cuitText;
  protected readonly whenText = whenText;
  protected readonly companies = httpResource<ListPage<RegisteredCompany>>(() => ({
    url: '/api/v1/platform/companies',
    params: {
      ...(this.q() && { q: this.q() }),
      ...(this.status() && { suspended: this.status() === 'suspended' }),
      page: this.page() - 1,
    },
  }));
  protected readonly list = shownPage(
    this.companies,
    () => !!this.q() || !!this.status() || this.page() > 1,
  );
  protected readonly nothing = computed(() => {
    const list = this.list();
    if (this.companies.error() || !list || list.content.length) {
      return '';
    }
    return list.filtered
      ? 'No encontramos nada con esos filtros'
      : 'Todavía no hay empresas registradas';
  });

  protected readonly act = new ListActions<RegisteredCompany>(() => this.companies.reload());

  protected readonly change = async (reason: string) => {
    const { id, name, suspended } = this.act.chosen()!;
    const address = `/api/v1/platform/companies/${id}`;
    if (suspended) {
      await firstValueFrom(this.http.post(`${address}/reactivate`, null));
      this.act.finish(`${name} ya puede volver a trabajar.`);
    } else {
      await firstValueFrom(this.http.post(`${address}/suspend`, { reason }));
      this.act.finish(`${name} quedó suspendida.`);
    }
  };

  protected filterBy(status: string): void {
    this.router.navigate([], {
      queryParams: { status: status || null, page: null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }
}
