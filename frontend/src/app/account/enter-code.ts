import { HttpClient } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import {
  FormField,
  FormRoot,
  email,
  form,
  hidden,
  required,
  validate,
} from '@angular/forms/signals';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { errorMessage } from '../core/error-messages';
import { Session } from '../core/session';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';

/**
 * What the previous screen knows. It travels with the navigation, which only lives in memory: the
 * password never reaches the address nor the history.
 */
export interface Arrival {
  email: string;
  password: string;
  mailFailed?: boolean;
  /** The person tried to sign in without having confirmed. */
  unconfirmed?: boolean;
}

/** The code that arrives by mail: to confirm it, or as the second step to sign in. */
@Component({
  selector: 'app-enter-code',
  imports: [Banner, Button, Field, FormField, FormRoot, RouterLink],
  template: `
    <main>
      <a routerLink="/">Pedidos y stock</a>
      <h1>Escribí el código</h1>
      <p>
        @if (known) {
          Lo mandamos a {{ known.email }}.
        } @else if (confirming()) {
          Lo mandamos a tu mail.
        } @else {
          Lo mandamos al mail de tu cuenta.
        }
        Vence en 5 minutos y sirve una sola vez.
      </p>
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      } @else if (notice()) {
        <app-banner tone="ok" [heading]="notice()" />
      } @else if (known?.mailFailed) {
        <app-banner tone="warn" heading="Tu cuenta está creada, pero el mail no salió.">
          Pedí otro código en unos minutos.
        </app-banner>
      } @else if (known?.unconfirmed) {
        <app-banner tone="info" heading="Falta confirmar tu mail.">
          Si el código ya venció, pedí otro.
        </app-banner>
      }
      <form [formRoot]="codeForm">
        @if (!codeForm.email().hidden()) {
          <app-field
            label="Mail"
            type="email"
            autocomplete="username"
            [formField]="codeForm.email"
          />
        }
        @if (!codeForm.password().hidden()) {
          <app-field
            label="Contraseña"
            type="password"
            autocomplete="current-password"
            [formField]="codeForm.password"
          />
        }
        <app-field
          label="Código de 6 números"
          autocomplete="one-time-code"
          numeric
          [formField]="codeForm.code"
        />
        <button appButton type="submit" [working]="codeForm().submitting()">Confirmar</button>
        <button appButton="secondary" type="button" [working]="resending()" (click)="resend()">
          Pedir otro código
        </button>
      </form>
      <a routerLink="/sign-in">Volver a ingresar</a>
    </main>
  `,
  styleUrl: './box.css',
})
export class EnterCode {
  /** Comes from the route. */
  readonly purpose = input.required<'email' | 'two-factor'>();
  readonly returnTo = input<string>();

  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly session = inject(Session);

  protected readonly known = this.router.currentNavigation()?.extras.info as Arrival | undefined;
  protected readonly confirming = computed(() => this.purpose() === 'email');
  protected readonly error = signal('');
  protected readonly notice = signal('');
  protected readonly resending = signal(false);
  protected readonly codeForm = form(
    signal({ email: this.known?.email ?? '', password: this.known?.password ?? '', code: '' }),
    (step) => {
      // Only after reloading, or when opening the address by hand.
      const notNeeded = () => !this.confirming() || !!this.known;
      hidden(step.email, notNeeded);
      hidden(step.password, notNeeded);
      required(step.email, { message: 'Escribí tu mail.' });
      email(step.email, { message: 'Tiene que ser como nombre@empresa.com.' });
      required(step.password, { message: 'Escribí tu contraseña.' });
      validate(step.code, ({ value }) =>
        /^\d{6}$/.test(withoutSpaces(value()))
          ? undefined
          : { kind: 'code', message: 'Tiene que tener 6 números.' },
      );
    },
    { submission: { action: () => this.confirm(), onInvalid: focusFirstError } },
  );

  private async confirm(): Promise<undefined> {
    const { email, password } = this.codeForm().value();
    const code = withoutSpaces(this.codeForm().value().code);
    this.clear();
    try {
      if (this.confirming()) {
        await firstValueFrom(
          this.http.post('/api/v1/email-confirmations', { email, password, code }),
        );
        await this.session.signIn(email, password);
      } else {
        await this.session.enterCode(code);
      }
    } catch (error) {
      this.error.set(errorMessage(error));
      return;
    }
    await this.router.navigateByUrl(this.returnTo() ?? '/');
  }

  protected async resend(): Promise<void> {
    if (this.codeForm.email().invalid()) {
      this.codeForm.email().markAsTouched();
      this.codeForm.email().focusBoundControl();
      return;
    }
    this.clear();
    this.resending.set(true);
    try {
      await firstValueFrom(
        this.confirming()
          ? this.http.post('/api/v1/email-confirmations/resend', {
              email: this.codeForm.email().value(),
            })
          : this.http.post('/api/v1/session/code/resend', null),
      );
      this.notice.set('Te mandamos otro código. El anterior ya no sirve.');
    } catch (error) {
      this.error.set(errorMessage(error));
    } finally {
      this.resending.set(false);
    }
  }

  private clear(): void {
    this.error.set('');
    this.notice.set('');
  }
}

/** In the mail it may be written in two groups. */
const withoutSpaces = (code: string) => code.replace(/\s/g, '');
