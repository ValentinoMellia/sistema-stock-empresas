import { HttpClient } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import {
  FormField,
  FormRoot,
  TreeValidationResult,
  email,
  form,
  maxLength,
  required,
  validate,
} from '@angular/forms/signals';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';
import { RadioGroup } from '../ui/radio-group';
import { cuitProblem } from './cuit';
import { Arrival } from './enter-code';
import { newPasswordRules, phoneRules, withoutMarks } from './person-rules';

/** Creates a company with its first administrator. The account works after confirming its mail. */
@Component({
  selector: 'app-register',
  imports: [Banner, Button, Field, FormField, FormRoot, RadioGroup, RouterLink],
  template: `
    <main class="wide">
      <a routerLink="/">Pedidos y stock</a>
      <h1>Registrá tu empresa</h1>
      <p>Vas a quedar como administrador.</p>
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      }
      <form [formRoot]="registration">
        <h2>Tu empresa</h2>
        <div class="pair">
          <app-field
            label="Nombre"
            autocomplete="organization"
            [formField]="registration.company.name"
          />
          <app-field label="CUIT" numeric [formField]="registration.company.cuit" />
        </div>
        <app-radio-group
          label="¿Qué hace tu empresa?"
          [options]="types"
          [formField]="registration.company.type"
        />
        <h2>Tu cuenta</h2>
        <div class="pair">
          <app-field
            label="Nombre y apellido"
            autocomplete="name"
            [formField]="registration.person.name"
          />
          <app-field
            label="Teléfono"
            type="tel"
            autocomplete="tel"
            [formField]="registration.person.phone"
          />
          <app-field
            label="Mail"
            type="email"
            autocomplete="username"
            [formField]="registration.person.email"
          />
          <app-field
            label="Contraseña"
            type="password"
            autocomplete="new-password"
            help="Al menos 12 caracteres."
            [formField]="registration.person.password"
          />
        </div>
        <div class="buttons">
          <a appButton="secondary" routerLink="/sign-in">Volver</a>
          <button appButton type="submit" [working]="registration().submitting()">
            Crear mi cuenta
          </button>
        </div>
      </form>
    </main>
  `,
  styleUrl: './box.css',
})
export class Register {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  protected readonly types = [
    { value: 'RETAILER', label: 'Comercio: le vende al público' },
    { value: 'DISTRIBUTOR', label: 'Distribuidor: les vende a comercios' },
    { value: 'SUBDISTRIBUTOR', label: 'Subdistribuidor: compra, revende y lleva' },
    { value: 'MANUFACTURER', label: 'Fábrica: les vende a distribuidores' },
  ];
  protected readonly error = signal('');
  protected readonly registration = form(
    signal({
      company: { name: '', cuit: '', type: '' },
      person: { name: '', phone: '', email: '', password: '' },
    }),
    ({ company, person }) => {
      required(company.name, { message: 'Escribí el nombre de tu empresa.' });
      maxLength(company.name, 120, { message: 'Puede tener hasta 120 caracteres.' });
      required(company.cuit, { message: 'Escribí el CUIT.' });
      validate(company.cuit, ({ value }) => {
        const message = value() && cuitProblem(withoutMarks(value()));
        return message ? { kind: 'cuit', message } : undefined;
      });
      required(company.type, { message: 'Elegí una opción.' });
      required(person.name, { message: 'Escribí tu nombre.' });
      maxLength(person.name, 120, { message: 'Puede tener hasta 120 caracteres.' });
      phoneRules(person.phone);
      required(person.email, { message: 'Escribí tu mail.' });
      email(person.email, { message: 'Tiene que ser como nombre@empresa.com.' });
      newPasswordRules(person.password);
    },
    { submission: { action: () => this.register(), onInvalid: focusFirstError } },
  );

  private async register(): Promise<TreeValidationResult> {
    const { company, person } = this.registration().value();
    this.error.set('');
    let mailFailed = false;
    try {
      await firstValueFrom(
        this.http.post('/api/v1/registrations', {
          company: { ...company, cuit: withoutMarks(company.cuit) },
          person: { ...person, phone: withoutMarks(person.phone) },
        }),
      );
    } catch (error) {
      // The account was created all the same: only its mail is missing.
      mailFailed = apiErrorOf(error)?.code === 'MAIL_UNAVAILABLE';
      if (!mailFailed) {
        const errors = serverErrors(this.registration, error, { CUIT_TAKEN: 'company.cuit' });
        this.error.set(errors.length ? '' : errorMessage(error));
        return errors;
      }
    }
    const info: Arrival = { email: person.email, password: person.password, mailFailed };
    await this.router.navigateByUrl('/confirm-email', { info });
    return undefined;
  }
}
