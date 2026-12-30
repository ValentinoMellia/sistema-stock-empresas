import { Component, inject, signal } from '@angular/core';
import {
  FormField,
  FormRoot,
  SchemaPath,
  TreeValidationResult,
  email,
  form,
  required,
} from '@angular/forms/signals';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { apiErrorOf, minutesToWait } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
import { Session } from '../core/session';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';
import { Arrival, TOO_LATE } from './enter-code';

/** Tells this screen that the person has just chosen a new password. */
export const PASSWORD_CHANGED = 'password-changed';

/** The mail of an account that already exists, asked for the same way everywhere. */
export function mailRules(mail: SchemaPath<string>): void {
  required(mail, { message: 'Escribí tu mail.' });
  email(mail, { message: 'Tiene que ser como nombre@empresa.com.' });
}

@Component({
  selector: 'app-sign-in',
  imports: [Banner, Button, Field, FormField, FormRoot, RouterLink],
  template: `
    <main>
      <a routerLink="/">Pedidos y stock</a>
      <h1>Ingresar</h1>
      @if (wait(); as minutes) {
        <app-banner
          tone="bad"
          [heading]="
            'Podés volver a ingresar en ' + minutes + (minutes === 1 ? ' minuto.' : ' minutos.')
          "
        >
          Pasa después de varios intentos, o si te mandamos un código hace muy poco.
        </app-banner>
      } @else if (blocked()) {
        <app-banner tone="bad" heading="Probaste muchas veces.">
          Esperá unos minutos y volvé a intentar.
        </app-banner>
      } @else if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      } @else if (tooLate) {
        <app-banner
          tone="info"
          heading="Se venció el tiempo para escribir el código. Volvé a ingresar."
        />
      } @else if (passwordChanged) {
        <app-banner tone="ok" heading="Ya cambiaste tu contraseña. Ingresá con la nueva." />
      } @else if (session.expired()) {
        <app-banner tone="info" heading="Tu sesión venció. Volvé a ingresar." />
      }
      <form [formRoot]="signInForm">
        <app-field
          label="Mail"
          type="email"
          autocomplete="username"
          [formField]="signInForm.email"
        />
        <app-field
          label="Contraseña"
          type="password"
          autocomplete="current-password"
          [formField]="signInForm.password"
        />
        <button appButton type="submit" [working]="signInForm().submitting()">Ingresar</button>
      </form>
      <a routerLink="/forgot-password" queryParamsHandling="preserve">Olvidé mi contraseña</a>
      <p>¿Tu empresa todavía no está?</p>
      <a appButton="secondary" routerLink="/register">Registrar mi empresa</a>
      <p>Si trabajás en una empresa que ya está, pedile a tu administrador que te invite.</p>
    </main>
  `,
  styleUrl: './box.css',
})
export class SignIn {
  protected readonly session = inject(Session);
  private readonly router = inject(Router);
  /** The presentation sends whoever is signed in to the first screen of their role. */
  private readonly returnTo = inject(ActivatedRoute).snapshot.queryParamMap.get('returnTo') ?? '/';

  protected readonly error = signal('');
  protected readonly blocked = signal(false);
  /** How many minutes the limit asks to wait, if it says. */
  protected readonly wait = signal<number | undefined>(undefined);
  private readonly arrivedWith = this.router.currentNavigation()?.extras.info;
  protected readonly tooLate = this.arrivedWith === TOO_LATE;
  protected readonly passwordChanged = this.arrivedWith === PASSWORD_CHANGED;
  protected readonly signInForm = form(
    signal({ email: '', password: '' }),
    (person) => {
      mailRules(person.email);
      required(person.password, { message: 'Escribí tu contraseña.' });
    },
    { submission: { action: () => this.signIn(), onInvalid: focusFirstError } },
  );

  private async signIn(): Promise<TreeValidationResult> {
    const { email, password } = this.signInForm().value();
    this.error.set('');
    this.blocked.set(false);
    this.wait.set(undefined);
    try {
      if ((await this.session.signIn(email, password)) === 'code-required') {
        await this.router.navigate(['/sign-in/code'], { queryParamsHandling: 'preserve' });
        return undefined;
      }
    } catch (error) {
      if (apiErrorOf(error)?.code === 'EMAIL_NOT_CONFIRMED') {
        const info: Arrival = { email, password, unconfirmed: true };
        await this.router.navigateByUrl('/confirm-email', { info });
        return undefined;
      }
      const errors = serverErrors(this.signInForm, error);
      this.blocked.set(apiErrorOf(error)?.code === 'TOO_MANY_REQUESTS');
      this.wait.set(this.blocked() ? minutesToWait(error) : undefined);
      this.error.set(errors.length ? '' : errorMessage(error));
      return errors;
    }
    // The router only knows addresses of this web, so a made-up one cannot take the person outside.
    await this.router.navigateByUrl(this.returnTo);
    return undefined;
  }
}
