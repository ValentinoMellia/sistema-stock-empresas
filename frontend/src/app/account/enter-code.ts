import { HttpClient } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import {
  FormField,
  FormRoot,
  SchemaPath,
  TreeValidationResult,
  email,
  form,
  hidden,
  required,
  validate,
} from '@angular/forms/signals';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf, minutesToWait } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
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

/** Tells the sign in screen that the time to write the code is over. */
export const TOO_LATE = 'too-late';

/** The code that arrives by mail: to confirm it, or as the second step to sign in. */
@Component({
  selector: 'app-enter-code',
  imports: [Banner, Button, Field, FormField, FormRoot, RouterLink],
  template: `
    <main>
      <a routerLink="/">Pedidos y stock</a>
      @if (confirmed()) {
        <h1>Tu mail ya está confirmado.</h1>
        <p>Ingresá con tu contraseña.</p>
        <a appButton routerLink="/sign-in">Ingresar</a>
      } @else {
        <h1>Escribí el código</h1>
        <p>
          @if (!known) {
            {{ confirming() ? 'Lo mandamos a tu mail.' : 'Lo mandamos al mail de tu cuenta.' }}
          } @else if (!known.mailFailed) {
            Lo mandamos a {{ known.email }}.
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
      }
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
  /** The mail is confirmed, but signing in failed. */
  protected readonly confirmed = signal(false);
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
      codeRules(step.code);
    },
    { submission: { action: () => this.confirm(), onInvalid: focusFirstError } },
  );

  private async confirm(): Promise<TreeValidationResult> {
    const { email, password } = this.codeForm().value();
    const code = withoutSpaces(this.codeForm().value().code);
    this.clear();
    try {
      await (this.confirming()
        ? firstValueFrom(this.http.post('/api/v1/email-confirmations', { email, password, code }))
        : this.session.enterCode(code));
    } catch (error) {
      const errors = serverErrors(this.codeForm, error);
      this.error.set(errors.length ? '' : this.explain(error));
      return errors;
    }
    if (this.confirming()) {
      try {
        await this.session.signIn(email, password);
      } catch {
        // The code was already used: asking for it again would only confuse.
        this.confirmed.set(true);
        return undefined;
      }
    }
    await this.router.navigateByUrl(this.returnTo() ?? '/');
    return undefined;
  }

  /** The server does not say which of the two is wrong. */
  private explain(error: unknown): string {
    return !this.codeForm.password().hidden() && apiErrorOf(error)?.code === 'INVALID_CODE'
      ? 'El código o la contraseña no coinciden, o el código venció.'
      : errorMessage(error);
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
      this.notice.set(
        this.confirming()
          ? // The server answers the same whether or not there is an account to confirm.
            'Si tu cuenta está esperando confirmación, te mandamos otro código y el anterior deja de servir.'
          : 'Te mandamos otro código. El anterior ya no sirve.',
      );
    } catch (error) {
      if (apiErrorOf(error)?.code === 'SESSION_REQUIRED') {
        // The server forgot the password: no code can work any more.
        await this.router.navigate(['/sign-in'], {
          queryParamsHandling: 'preserve',
          info: TOO_LATE,
        });
        return;
      }
      this.error.set(waitForAnotherCode(error) ?? errorMessage(error));
    } finally {
      this.resending.set(false);
    }
  }

  private clear(): void {
    this.error.set('');
    this.notice.set('');
  }
}

/** The limit of codes can ask for almost an hour: "a moment" would not be true. */
export function waitForAnotherCode(error: unknown): string | undefined {
  if (apiErrorOf(error)?.code !== 'TOO_MANY_REQUESTS') {
    return undefined;
  }
  const minutes = minutesToWait(error);
  if (!minutes) {
    return undefined;
  }
  return `Podés pedir otro código en ${minutes} ${minutes === 1 ? 'minuto' : 'minutos'}.`;
}

/** In the mail it may be written in two groups. */
export const withoutSpaces = (code: string) => code.replace(/\s/g, '');

export function codeRules(code: SchemaPath<string>): void {
  validate(code, ({ value }) =>
    /^\d{6}$/.test(withoutSpaces(value()))
      ? undefined
      : { kind: 'code', message: 'Tiene que tener 6 números.' },
  );
}
