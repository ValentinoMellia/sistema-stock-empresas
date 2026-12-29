import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';
import { apiErrorOf, mayBeDone } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { whenText } from '../core/formats';
import { ROLE_NAMES } from '../core/roles';
import { Role, Session } from '../core/session';
import { ActionDialog } from '../ui/action-dialog';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Chip } from '../ui/chip';
import { DataTable } from '../ui/data-table';
import { ListPage, shownPage } from '../ui/list-page';
import { Pager, pageNumber } from '../ui/pager';
import { PageError, PageState } from '../ui/page-state';
import { Tabs } from '../ui/tabs';
import { TakeFocus } from '../ui/take-focus';
import { ChangeRole } from './change-role';
import { Invite } from './invite';
import { Invited, Member } from './member.model';
import { TEAM_TABS } from './team-tabs';

type Dialog = { kind: 'invite' } | { kind: 'role' | 'deactivate'; member: Member };

/** The people of the company. Only for its administrator. */
@Component({
  selector: 'app-team',
  imports: [
    ...[ActionDialog, Banner, Button, ChangeRole, Chip, DataTable, Invite, PageState, Pager],
    ...[PageError, Tabs, TakeFocus],
  ],
  templateUrl: './team.html',
  styleUrls: ['../ui/detail.css', '../ui/row-button.css'],
  styles: `
    h2 {
      margin-top: 14px;
    }
  `,
})
export class Team {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly session = inject(Session);

  readonly page = input(1, { transform: pageNumber });
  /** The page of the second list. */
  readonly invitations = input(1, { transform: pageNumber });

  protected readonly sells = computed(() => this.session.user()?.sellsToCompanies);
  protected readonly tabs = TEAM_TABS;
  protected readonly roleNames = ROLE_NAMES;
  protected readonly whenText = whenText;
  protected readonly isPast = (date: string) => new Date(date) <= new Date();
  protected readonly users = httpResource<ListPage<Member>>(() => ({
    url: '/api/v1/users',
    params: { page: this.page() - 1 },
  }));
  protected readonly invited = httpResource<ListPage<Invited>>(() => ({
    url: '/api/v1/invitations',
    params: { page: this.invitations() - 1 },
  }));
  protected readonly people = shownPage(this.users, () => false);
  protected readonly waiting = shownPage(this.invited, () => false);

  protected readonly dialog = signal<Dialog | null>(null);
  protected readonly notice = signal('');
  protected readonly error = signal('');
  /** The mail that is being invited again. */
  protected readonly inviting = signal('');
  /** They are shown when the dialog is closed and gave the focus back. */
  private done = '';
  private next: Dialog | null = null;
  /** The server said no: what this person may do is not what this screen was opened with. */
  private refused = false;

  protected ask(dialog: Dialog): void {
    this.forget();
    this.dialog.set(dialog);
  }

  protected askToDeactivate(member: Member): void {
    this.next = { kind: 'deactivate', member };
  }

  protected closed(uncertain: boolean): void {
    const inviting = this.dialog()?.kind === 'invite';
    this.dialog.set(this.next);
    this.next = null;
    if (this.done || uncertain || this.refused) {
      this.notice.set(this.done);
      this.done = '';
      if (inviting && !this.refused) {
        this.invited.reload();
      } else {
        this.readAgain();
      }
      this.refused = false;
    }
  }

  protected readonly invite = async (email: string, role: Role) => {
    await this.send(this.http.post('/api/v1/invitations', { email, role }));
    // The server answers the same when that mail already has an account.
    this.done = `Si ${email} todavía no tiene cuenta, le llega un enlace que vence en 48 horas.`;
  };

  protected readonly changeRole = async (role: Role) => {
    const { id, name } = this.member();
    await this.send(this.http.put(`/api/v1/users/${id}/role`, { role }));
    this.done = `${name} ahora es ${ROLE_NAMES[role].toLowerCase()}.`;
  };

  protected readonly deactivate = async () => {
    const { id, name } = this.member();
    await this.send(this.http.post(`/api/v1/users/${id}/deactivate`, null));
    this.done = `${name} ya no puede entrar.`;
  };

  protected async inviteAgain({ email, role }: Invited): Promise<void> {
    if (this.inviting()) {
      return;
    }
    this.forget();
    this.inviting.set(email);
    try {
      await this.invite(email, role);
      this.notice.set(this.done);
      this.invited.reload();
    } catch (error) {
      this.error.set(errorMessage(error));
      if (this.refused) {
        this.refused = false;
        await this.readAgain();
      } else if (mayBeDone(error)) {
        this.invited.reload();
      }
    } finally {
      this.done = '';
      this.inviting.set('');
    }
  }

  private async send(request: Observable<unknown>): Promise<void> {
    try {
      await firstValueFrom(request);
    } catch (error) {
      this.refused ||= apiErrorOf(error)?.code === 'NOT_ALLOWED';
      throw error;
    }
  }

  private member(): Member {
    return (this.dialog() as { member: Member }).member;
  }

  private forget(): void {
    this.notice.set('');
    this.error.set('');
  }

  /** The role of this person may be another one now: then this screen is no longer for them. */
  protected async readAgain(): Promise<void> {
    await this.session.refresh();
    const role = this.session.user()?.role;
    if (role === 'ADMIN') {
      this.users.reload();
      this.invited.reload();
    } else if (role) {
      await this.router.navigateByUrl('/home');
    }
  }
}
