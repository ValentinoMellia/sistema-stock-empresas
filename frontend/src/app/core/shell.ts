import { Component, computed, inject, signal } from '@angular/core';
import { Router, RouterOutlet } from '@angular/router';
import { Banner } from '../ui/banner';
import { errorMessage } from './error-messages';
import { Layout, Place } from './layout/layout';
import { Role, Session } from './session';

const ROLE_NAMES: Record<Role, string> = {
  PLATFORM_ADMIN: 'Administrador de la plataforma',
  ADMIN: 'Administrador',
  SUPERVISOR: 'Supervisor',
  OPERATOR: 'Operador',
};

/** Puts the frame around every screen of a signed in person. */
@Component({
  selector: 'app-shell',
  imports: [Banner, Layout, RouterOutlet],
  template: `
    @if (user(); as user) {
      <app-layout
        [company]="user.company ?? 'Pedidos y stock'"
        [person]="user.name"
        [personRole]="roleName()"
        [places]="places"
        [leaving]="leaving()"
        (signOut)="signOut()"
      >
        @if (signOutError(); as message) {
          <app-banner tone="bad" [heading]="message" />
        }
        <router-outlet />
      </app-layout>
    }
  `,
})
export class Shell {
  private readonly session = inject(Session);
  private readonly router = inject(Router);

  protected readonly user = this.session.user;
  protected readonly roleName = computed(() => ROLE_NAMES[this.user()!.role]);
  protected readonly leaving = signal(false);
  protected readonly signOutError = signal('');
  /** Each place is added by the task that builds its screen. */
  protected readonly places: Place[] = [];

  protected async signOut(): Promise<void> {
    this.leaving.set(true);
    this.signOutError.set('');
    try {
      await this.session.signOut();
      await this.router.navigateByUrl('/sign-in');
    } catch (error) {
      this.leaving.set(false);
      this.signOutError.set(errorMessage(error));
    }
  }
}
