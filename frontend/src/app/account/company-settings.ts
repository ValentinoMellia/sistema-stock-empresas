import { HttpClient } from '@angular/common/http';
import { Component, inject, input, linkedSignal, signal } from '@angular/core';
import { FormField, FormRoot, TreeValidationResult, form } from '@angular/forms/signals';
import { firstValueFrom } from 'rxjs';
import { COMPANY_TYPES } from '../core/company';
import { errorMessage } from '../core/error-messages';
import { Session } from '../core/session';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Select } from '../ui/select';

export const SETTINGS = '/api/v1/company/settings';

export interface Settings {
  type: string;
  sellsToCompanies: boolean;
  delivers: boolean;
}

@Component({
  selector: 'app-company-settings',
  imports: [Banner, Button, FormField, FormRoot, Select],
  template: `
    @if (saved()) {
      <app-banner tone="ok" heading="Guardamos los cambios." />
    }
    @if (error()) {
      <app-banner tone="bad" [heading]="error()" />
    }
    <form [formRoot]="company">
      <app-select label="Tipo" [options]="types" [formField]="company.type" />
      <label for="sells">
        <input id="sells" type="checkbox" [formField]="company.sellsToCompanies" />
        Le vendo a otras empresas
      </label>
      <label for="delivers">
        <input id="delivers" type="checkbox" [formField]="company.delivers" />
        Llevo la mercadería
      </label>
      <button appButton type="submit" [working]="company().submitting()">Guardar cambios</button>
    </form>
  `,
  styles: `
    app-banner {
      margin-bottom: 14px;
    }
    form {
      display: grid;
      justify-items: start;
      gap: 8px;
    }
    app-select {
      width: 100%;
    }
    label {
      display: flex;
      align-items: center;
      gap: 10px;
      min-height: var(--touch);
    }
    input {
      width: 20px;
      height: 20px;
      margin: 0;
      accent-color: var(--ink);
    }
  `,
})
export class CompanySettings {
  private readonly http = inject(HttpClient);
  private readonly session = inject(Session);

  readonly settings = input.required<Settings>();

  protected readonly types = COMPANY_TYPES;
  protected readonly saved = signal(false);
  protected readonly error = signal('');
  protected readonly company = form(
    linkedSignal(() => ({ ...this.settings() })),
    { submission: { action: () => this.save() } },
  );

  private async save(): Promise<TreeValidationResult> {
    this.saved.set(false);
    this.error.set('');
    try {
      const { sellsToCompanies } = await firstValueFrom(
        this.http.put<Settings>(SETTINGS, this.company().value()),
      );
      // The other screens show or hide what is only for those who sell.
      this.session.update({ sellsToCompanies });
      this.saved.set(true);
    } catch (error) {
      this.error.set(errorMessage(error));
    }
    return undefined;
  }
}
