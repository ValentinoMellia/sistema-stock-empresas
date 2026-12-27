import { HttpClient, httpResource } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { mayBeDone } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { ROLE_NAMES } from '../core/roles';
import { Session } from '../core/session';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { PageState } from '../ui/page-state';
import { CompanySettings, SETTINGS, Settings } from './company-settings';

/** What each person decides about their account, and an administrator about the company. */
@Component({
  selector: 'app-my-account',
  imports: [Banner, Button, CompanySettings, PageState],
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
        <p>No sabemos si el cambio se hizo.</p>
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
          <app-page-state kind="error" (retry)="settings.reload()" />
        } @else if (settings.hasValue()) {
          <app-company-settings [settings]="settings.value()" />
        } @else {
          <app-page-state kind="loading" />
        }
      </section>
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
  protected readonly error = signal('');
  /** The answer was lost, and so was the question of how it is now. */
  protected readonly unknown = signal(false);

  protected async change(): Promise<void> {
    if (this.working()) {
      return;
    }
    const twoFactor = !this.user()?.twoFactor;
    this.working.set(true);
    this.error.set('');
    try {
      await firstValueFrom(this.http.put('/api/v1/session/two-factor', { enabled: twoFactor }));
      this.session.update({ twoFactor });
    } catch (error) {
      this.error.set(errorMessage(error));
      // Saying that it is on when it is off would leave the person less protected than they think.
      if (mayBeDone(error)) {
        this.unknown.set(!(await this.session.refresh()));
      }
    } finally {
      this.working.set(false);
    }
  }

  protected async check(): Promise<void> {
    this.working.set(true);
    const answered = await this.session.refresh();
    this.unknown.set(!answered);
    this.error.set(answered ? '' : this.error());
    this.working.set(false);
  }
}
