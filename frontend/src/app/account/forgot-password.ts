import { HttpClient } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { FormField, FormRoot, TreeValidationResult, form } from '@angular/forms/signals';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { errorMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';
import { waitForAnotherCode } from './enter-code';
import { mailRules } from './person-rules';

/** Asks for the code that lets who forgot their password choose another one. */
@Component({
  selector: 'app-forgot-password',
  imports: [Banner, Button, Field, FormField, FormRoot, RouterLink],
  template: `
    <main>
      <a routerLink="/">Pedidos y stock</a>
      <h1>Olvidé mi contraseña</h1>
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      }
      <form [formRoot]="requestForm">
        <app-field
          label="Mail"
          type="email"
          autocomplete="username"
          [formField]="requestForm.email"
        />
        <button appButton type="submit" [working]="requestForm().submitting()">
          Mandarme un código
        </button>
      </form>
      <a routerLink="/sign-in" queryParamsHandling="preserve">Volver a ingresar</a>
    </main>
  `,
  styleUrl: './box.css',
})
export class ForgotPassword {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  protected readonly error = signal('');
  protected readonly requestForm = form(
    signal({ email: '' }),
    (request) => mailRules(request.email),
    { submission: { action: () => this.ask(), onInvalid: focusFirstError } },
  );

  private async ask(): Promise<TreeValidationResult> {
    const { email } = this.requestForm().value();
    this.error.set('');
    try {
      await firstValueFrom(this.http.post('/api/v1/password-resets', { email }));
    } catch (error) {
      const errors = serverErrors(this.requestForm, error);
      this.error.set(errors.length ? '' : (waitForAnotherCode(error) ?? errorMessage(error)));
      return errors;
    }
    // The mail goes with the navigation, which only lives in memory.
    await this.router.navigate(['/forgot-password/code'], {
      queryParamsHandling: 'preserve',
      info: email,
    });
    return undefined;
  }
}
