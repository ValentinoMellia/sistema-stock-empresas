import { HttpClient } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { FormField, FormRoot, TreeValidationResult, form } from '@angular/forms/signals';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf, mayBeDone } from '../core/api-error.model';
import { errorMessage, retryMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';
import { codeRules, waitForAnotherCode, withoutSpaces } from './enter-code';
import { mailRules, newPasswordRules } from './person-rules';
import { PASSWORD_CHANGED } from './sign-in';

/** The code of the mail and the new password, for who forgot theirs. */
@Component({
  selector: 'app-reset-password',
  imports: [Banner, Button, Field, FormField, FormRoot, RouterLink],
  template: `
    <main>
      <a routerLink="/">Pedidos y stock</a>
      <h1>Elegí tu contraseña nueva</h1>
      <p>
        Si hay una cuenta con ese mail, te mandamos un código. Vence en 5 minutos y sirve una sola
        vez.
      </p>
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      } @else if (notice()) {
        <app-banner tone="ok" [heading]="notice()" />
      }
      <form [formRoot]="resetForm">
        <app-field
          label="Mail"
          type="email"
          autocomplete="username"
          [formField]="resetForm.email"
        />
        <app-field
          label="Código de 6 números"
          autocomplete="one-time-code"
          numeric
          [formField]="resetForm.code"
        />
        <app-field
          label="Contraseña nueva"
          type="password"
          autocomplete="new-password"
          help="Al menos 12 caracteres."
          [formField]="resetForm.password"
        />
        <!-- Another code voids the one being sent: crossed, they would give a false error. -->
        <button
          appButton
          type="submit"
          [disabled]="resending()"
          [working]="resetForm().submitting()"
        >
          Cambiar mi contraseña
        </button>
        <button
          appButton="secondary"
          type="button"
          [disabled]="resetForm().submitting()"
          [working]="resending()"
          (click)="resend()"
        >
          Pedir otro código
        </button>
      </form>
      <a routerLink="/sign-in" queryParamsHandling="preserve">Volver a ingresar</a>
    </main>
  `,
  styleUrl: './box.css',
})
export class ResetPassword {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  /** An answer was lost: the password may have changed, and the code be used up by us. */
  private uncertain = false;
  protected readonly error = signal('');
  protected readonly notice = signal('');
  protected readonly resending = signal(false);
  protected readonly resetForm = form(
    signal({
      // It travels with the navigation, never in the address. Unknown after reloading.
      email: (this.router.currentNavigation()?.extras.info as string | undefined) ?? '',
      code: '',
      password: '',
    }),
    (reset) => {
      mailRules(reset.email);
      codeRules(reset.code);
      newPasswordRules(reset.password);
    },
    { submission: { action: () => this.change(), onInvalid: focusFirstError } },
  );

  private async change(): Promise<TreeValidationResult> {
    // In case the form is sent before the button is drawn as disabled.
    if (this.resending()) {
      return undefined;
    }
    const { email, code, password } = this.resetForm().value();
    this.clear();
    try {
      await firstValueFrom(
        this.http.post('/api/v1/password-resets/confirmations', {
          email,
          code: withoutSpaces(code),
          password,
        }),
      );
    } catch (error) {
      const lost = mayBeDone(error);
      if (lost || (this.uncertain && apiErrorOf(error)?.code === 'INVALID_CODE')) {
        this.uncertain = true;
        this.error.set('No sabemos si se llegó a cambiar. Probá ingresar con la contraseña nueva.');
        return undefined;
      }
      const errors = serverErrors(this.resetForm, error);
      this.error.set(errors.length ? '' : retryMessage(error, this.uncertain));
      return errors;
    }
    // Signing in alone would skip the double check.
    await this.router.navigate(['/sign-in'], {
      queryParamsHandling: 'preserve',
      info: PASSWORD_CHANGED,
    });
    return undefined;
  }

  protected async resend(): Promise<void> {
    const mail = this.resetForm.email();
    if (mail.invalid()) {
      mail.markAsTouched();
      mail.focusBoundControl();
      return;
    }
    this.clear();
    this.resending.set(true);
    try {
      await firstValueFrom(this.http.post('/api/v1/password-resets', { email: mail.value() }));
      // The new code has not been used by anything.
      this.uncertain = false;
      this.notice.set(
        'Si hay una cuenta con ese mail, te mandamos otro código y el anterior deja de servir.',
      );
    } catch (error) {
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
