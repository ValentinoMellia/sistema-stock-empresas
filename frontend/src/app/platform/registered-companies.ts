import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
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

  /** The one that is being suspended or brought back. */
  protected readonly chosen = signal<RegisteredCompany | null>(null);
  protected readonly notice = signal('');
  protected readonly warning = signal('');
  /** It is shown when the dialog is closed and gave the focus back. */
  private done = '';

  protected ask(company: RegisteredCompany): void {
    this.notice.set('');
    this.warning.set('');
    this.chosen.set(company);
  }

  protected readonly change = async (reason: string) => {
    const { id, name, suspended } = this.chosen()!;
    const address = `/api/v1/platform/companies/${id}`;
    if (suspended) {
      await firstValueFrom(this.http.post(`${address}/reactivate`, null));
      this.done = `${name} ya puede volver a trabajar.`;
    } else {
      await firstValueFrom(this.http.post(`${address}/suspend`, { reason }));
      this.done = `${name} quedó suspendida.`;
    }
  };

  protected closed(uncertain: boolean): void {
    this.chosen.set(null);
    this.notice.set(this.done);
    if (this.done || this.warning() || uncertain) {
      this.companies.reload();
    }
    this.done = '';
  }

  protected filterBy(status: string): void {
    this.router.navigate([], {
      queryParams: { status: status || null, page: null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }
}
