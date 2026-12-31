import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf, isGone } from '../core/api-error.model';
import { Company, companyType } from '../core/company';
import { Session } from '../core/session';
import { TEAM_TABS } from '../team/team-tabs';
import { ActionDialog } from '../ui/action-dialog';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Chip } from '../ui/chip';
import { DataTable } from '../ui/data-table';
import { ListActions } from '../ui/list-actions';
import { ListPage, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageError, PageState } from '../ui/page-state';
import { Tabs } from '../ui/tabs';
import { TakeFocus } from '../ui/take-focus';
import { CreateNetwork, Created } from './create-network';
import { InviteCompany } from './invite-company';
import { MEMBER_STATUSES, NetworkMember } from './network.model';
import { EmptyState } from '../ui/empty-state';

const MEMBERS = '/api/v1/network/members';

/** Who hears of the changes of this company. Only for the administrator of one that sells. */
@Component({
  selector: 'app-my-network',
  imports: [
    EmptyState,
    ...[
      ActionDialog,
      Banner,
      Button,
      Chip,
      CreateNetwork,
      DataTable,
      InviteCompany,
      PageError,
      PageState,
    ],
    ...[Pager, RouterLink, Tabs, TakeFocus],
  ],
  templateUrl: './my-network.html',
  styleUrls: ['../ui/detail.css', '../ui/row-button.css'],
})
export class MyNetwork {
  private readonly http = inject(HttpClient);

  readonly page = input(1, { transform: pageNumber });

  private readonly user = inject(Session).user()!;
  protected readonly sells = this.user.sellsToCompanies;
  protected readonly company = this.user.company;
  protected readonly tabs = TEAM_TABS;
  protected readonly companyType = companyType;
  protected readonly statuses = MEMBER_STATUSES;
  protected readonly network = httpResource<{ id: number; name: string }>(() =>
    this.sells ? '/api/v1/network' : undefined,
  );
  protected readonly none = computed(() => isGone(this.network.error()));
  protected readonly members = httpResource<ListPage<NetworkMember>>(() =>
    this.network.hasValue() ? { url: MEMBERS, params: { page: this.page() - 1 } } : undefined,
  );
  protected readonly list = shownPage(this.members, () => false);
  protected readonly act = new ListActions<NetworkMember | 'invite'>(() => this.members.reload());
  /** The one that is being taken out. */
  protected readonly member = computed(() => {
    const chosen = this.act.chosen();
    return chosen === 'invite' ? null : chosen;
  });

  protected created({ notice = '', warning = '' }: Created): void {
    this.act.notice.set(notice);
    this.act.warning.set(warning);
    this.network.reload();
  }

  protected readonly invite = async ({ id, name }: Company) => {
    try {
      await firstValueFrom(this.http.post(MEMBERS, { companyId: id }));
    } catch (error) {
      // Another administrator did it, and the list does not have it yet.
      if (apiErrorOf(error)?.code === 'ALREADY_INVITED') {
        this.members.reload();
      }
      throw error;
    }
    this.act.finish(`Invitaste a ${name}.`);
  };

  protected readonly takeOut = async () => {
    const { companyId, company, status } = this.member()!;
    try {
      // With what they saw: if it changed, the server refuses instead of taking out a member.
      await firstValueFrom(this.http.delete(`${MEMBERS}/${companyId}`, { params: { status } }));
    } catch (error) {
      // It was already out: that is what they wanted.
      if (!isGone(error)) {
        throw error;
      }
    }
    this.act.finish(
      status === 'INVITED'
        ? `${company} ya no está invitada a tu red.`
        : `${company} ya no está en tu red.`,
    );
  };
}
