import { Location } from '@angular/common';
import { HttpClient, httpResource } from '@angular/common/http';
import { Component, DestroyRef, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  FormField,
  FormRoot,
  TreeValidationResult,
  form,
  maxLength,
  required,
} from '@angular/forms/signals';
import {
  ActivatedRoute,
  NavigationEnd,
  NavigationSkipped,
  Router,
  RouterLink,
} from '@angular/router';
import { filter, firstValueFrom } from 'rxjs';
import { apiErrorOf, mayBeDone } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
import { Session } from '../core/session';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';
import { PageError, PageState } from '../ui/page-state';
import { newPasswordRules, phoneRules, withoutMarks } from './person-rules';

/** What one link of an invitation shows. Another link is another one of these, with nothing kept. */
@Component({
  selector: 'app-invitation-screen',
  imports: [Banner, Button, Field, FormField, FormRoot, PageError, PageState, RouterLink],
  template: `
    <main>
      <a routerLink="/">Pedidos y stock</a>
      @if (created()) {
        <h1>Tu cuenta ya está creada.</h1>
        <p>Ingresá con tu mail y la contraseña que elegiste.</p>
        <a appButton routerLink="/sign-in">Ingresar</a>
      } @else if (mayExist()) {
        <h1>Puede que tu cuenta ya esté creada.</h1>
        <p>
          Probá ingresar con tu mail y la contraseña que elegiste. Si no podés, pedile a tu
          administrador que te invite de nuevo.
        </p>
        <a appButton routerLink="/sign-in">Ingresar</a>
      } @else if (!token()) {
        <h1>Falta una parte del enlace.</h1>
        <p>Abrí de nuevo el enlace del mail.</p>
      } @else if (broken()) {
        <h1>Este enlace ya no sirve.</h1>
        <p>
          Vence en 48 horas y se usa una sola vez. Pedile a tu administrador que te invite de nuevo.
        </p>
        <a appButton="secondary" routerLink="/sign-in">Ingresar</a>
      } @else if (invitation.error()) {
        <app-page-error [error]="invitation.error()" (retry)="invitation.reload()" />
      } @else if (invitation.hasValue()) {
        <h1>Sumate a {{ invitation.value().company }}</h1>
        <p>Tu mail: {{ invitation.value().email }}</p>
        @if (error()) {
          <app-banner tone="bad" [heading]="error()" />
        }
        <form [formRoot]="person">
          <app-field label="Nombre y apellido" autocomplete="name" [formField]="person.name" />
          <app-field label="Teléfono" type="tel" autocomplete="tel" [formField]="person.phone" />
          <app-field
            label="Elegí tu contraseña"
            type="password"
            autocomplete="new-password"
            help="Al menos 12 caracteres."
            [formField]="person.password"
          />
          <button appButton type="submit" [working]="person().submitting()">Crear mi cuenta</button>
        </form>
      } @else {
        <app-page-state kind="loading" />
      }
    </main>
  `,
  styleUrl: './box.css',
})
class InvitationScreen {
  readonly token = input.required<string>();

  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly session = inject(Session);
  private readonly destroyRef = inject(DestroyRef);
  /** The first question to the server brings the protection against CSRF that any POST needs. */
  private readonly ready = signal(false);
  protected readonly invitation = httpResource<{ company: string; email: string }>(() =>
    this.token() && this.ready()
      ? { url: '/api/v1/invitations/check', method: 'POST', body: { token: this.token() } }
      : undefined,
  );
  private readonly used = signal(false);
  /** The account exists, but signing in with it failed. */
  protected readonly created = signal(false);
  /** An answer was lost, and then the link no longer worked: it may have been used by us. */
  protected readonly mayExist = signal(false);
  private uncertain = false;
  protected readonly error = signal('');
  protected readonly person = form(
    signal({ name: '', phone: '', password: '' }),
    (person) => {
      required(person.name, { message: 'Escribí tu nombre.' });
      maxLength(person.name, 120, { message: 'Puede tener hasta 120 caracteres.' });
      phoneRules(person.phone);
      newPasswordRules(person.password);
    },
    { submission: { action: () => this.accept(), onInvalid: focusFirstError } },
  );

  constructor() {
    this.session.whenKnown().then(() => this.ready.set(true));
  }

  protected broken(): boolean {
    // A value the server cannot even read (400) would fail again however many times it is tried.
    const unreadable = apiErrorOf(this.invitation.error())?.code === 'VALIDATION_ERROR';
    return this.used() || unreadable || isBroken(this.invitation.error());
  }

  private async accept(): Promise<TreeValidationResult> {
    const { name, phone, password } = this.person().value();
    this.error.set('');
    try {
      await firstValueFrom(
        this.http
          .post('/api/v1/invitations/accept', {
            token: this.token(),
            name,
            phone: withoutMarks(phone),
            password,
          })
          // If another link is pasted meanwhile, this answer must not change who is signed in.
          .pipe(takeUntilDestroyed(this.destroyRef)),
      );
    } catch (error) {
      if (isBroken(error) && this.uncertain) {
        await this.leaveOtherAccount();
        this.mayExist.set(true);
      } else {
        this.used.set(isBroken(error));
      }
      this.uncertain ||= mayBeDone(error);
      const errors = serverErrors(this.person, error);
      this.error.set(errors.length ? '' : errorMessage(error));
      return errors;
    }
    try {
      await this.session.signIn(this.invitation.value()!.email, password);
      await this.router.navigateByUrl('/');
    } catch {
      await this.leaveOtherAccount();
      this.created.set(true);
    }
    return undefined;
  }

  /** If another person was signed in, "Ingresar" would open their company instead of asking. */
  private async leaveOtherAccount(): Promise<void> {
    if (this.session.user()) {
      await this.session.signOut().catch(() => undefined);
    }
  }
}

/**
 * Where the link of an invitation arrives, as /invitation#token=... What follows the # never
 * leaves the browser, so the token does not end up written in the records of any server.
 */
@Component({
  selector: 'app-invitation',
  imports: [InvitationScreen],
  template: `
    @for (link of [token()]; track link) {
      <app-invitation-screen [token]="link" />
    }
  `,
})
export class Invitation {
  protected readonly token = signal('');

  constructor() {
    inject(ActivatedRoute)
      .fragment.pipe(takeUntilDestroyed())
      .subscribe((fragment) => {
        if (fragment !== null) {
          this.token.set(new URLSearchParams(fragment).get('token') ?? '');
        }
      });

    // The token stays only in memory: it is taken out of the address, and of the history of this
    // tab. The browser may already have saved the address it was opened with.
    // Skipped is the same link pasted again. Both come after the router writes the address.
    const location = inject(Location);
    inject(Router)
      .events.pipe(
        filter((event) => event instanceof NavigationEnd || event instanceof NavigationSkipped),
        takeUntilDestroyed(),
      )
      .subscribe(() => location.replaceState(location.path()));
  }
}

const isBroken = (error: unknown) => apiErrorOf(error)?.code === 'INVALID_INVITATION';
