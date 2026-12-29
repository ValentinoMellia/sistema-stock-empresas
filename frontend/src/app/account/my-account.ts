import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { mayBeDone } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { ROLE_NAMES } from '../core/roles';
import { Session } from '../core/session';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { PageError, PageState } from '../ui/page-state';
import { TakeFocus } from '../ui/take-focus';
import { CompanySettings, SETTINGS, Settings } from './company-settings';
import { TurnOffTwoFactor } from './turn-off-two-factor';

/** What each person decides about their account, and an administrator about the company. */
@Component({
  selector: 'app-my-account',
  imports: [Banner, Button, CompanySettings, PageError, PageState, TakeFocus, TurnOffTwoFactor],
  template: `
    <h1>Mi cuenta</h1>
    <section>
      <h2>Tus datos</h2>
      <p>{{ user()?.name }} · {{ role() }}</p>
    </section>
    <section>
      <h2>Doble verificación</h2>
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      }
      @if (unknown()) {
        <p appTakeFocus>No sabemos si está activada.</p>
        <button appButton="secondary" type="button" [working]="working()" (click)="check()">
          Probar de nuevo
        </button>
      } @else {
        <p role="status">
          @if (user()?.twoFactor) {
            Está activada: al ingresar te vamos a pedir un código que llega a tu mail.
          } @else {
            Está apagada. Si la activás, al ingresar también te pedimos un código que llega a tu
            mail.
          }
        </p>
        <button appButton="secondary" type="button" [working]="working()" (click)="change()">
          {{ user()?.twoFactor ? 'Desactivar' : 'Activar' }}
        </button>
      }
    </section>
    @if (isAdmin()) {
      <section>
        <h2>Tu empresa</h2>
        @if (settings.error()) {
          <app-page-error [error]="settings.error()" (retry)="settings.reload()" />
        } @else if (settings.hasValue()) {
          <app-company-settings [settings]="settings.value()" />
        } @else {
          <app-page-state kind="loading" />
        }
      </section>
    }
    @if (turningOff()) {
      <app-turn-off-two-factor [run]="turnOff" (closed)="turningOff.set(false)" />
    }
  `,
  styles: `
    section {
      display: grid;
      justify-items: start;
      gap: 10px;
      max-width: 640px;
      padding: 20px;
      border: 1px solid var(--line);
      border-radius: var(--radius);
    }
    app-company-settings {
      width: 100%;
    }
  `,
})
export class MyAccount {
  private readonly http = inject(HttpClient);
  private readonly session = inject(Session);

  protected readonly user = this.session.user;
  protected readonly role = computed(() => ROLE_NAMES[this.user()?.role ?? 'OPERATOR']);
  protected readonly isAdmin = computed(() => this.user()?.role === 'ADMIN');
  protected readonly settings = httpResource<Settings>(() =>
    this.isAdmin() ? SETTINGS : undefined,
  );
  protected readonly working = signal(false);
  protected readonly turningOff = signal(false);
  protected readonly error = signal('');
  protected readonly unknown = computed(() => this.user()?.twoFactor === undefined);

  protected async change(): Promise<void> {
    if (this.working()) {
      return;
    }
    this.error.set('');
    if (this.user()?.twoFactor) {
      this.turningOff.set(true);
      return;
    }
    this.working.set(true);
    try {
      await this.save(true);
    } catch (error) {
      this.error.set(errorMessage(error));
    } finally {
      this.working.set(false);
    }
  }

  protected readonly turnOff = (password: string) => this.save(false, password);

  /** Fails only when the server refused. If nobody knows what happened, it asks how it is. */
  private async save(enabled: boolean, password?: string): Promise<void> {
    try {
      await firstValueFrom(this.http.put('/api/v1/session/two-factor', { enabled, password }));
      this.session.update({ twoFactor: enabled });
    } catch (error) {
      if (!mayBeDone(error)) {
        throw error;
      }
      // Saying that it is on when it is off would leave the person less protected than they think.
      if (!(await this.session.refresh())) {
        this.session.update({ twoFactor: undefined });
      }
      // If it was done after all, "try again" would take the person to undo it.
      if (this.user()?.twoFactor !== enabled) {
        this.error.set(errorMessage(error));
      }
    }
  }

  protected async check(): Promise<void> {
    this.working.set(true);
    if (await this.session.refresh()) {
      this.error.set('');
    }
    this.working.set(false);
  }
}
