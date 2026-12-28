import { HttpClient } from '@angular/common/http';
import { Component, inject, output, signal } from '@angular/core';
import {
  FormField,
  FormRoot,
  TreeValidationResult,
  form,
  maxLength,
  required,
} from '@angular/forms/signals';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf, mayBeDone } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';
import { UNCERTAIN } from '../ui/list-actions';

/** What to say once the form is gone. */
export interface Created {
  notice?: string;
  warning?: string;
}

@Component({
  selector: 'app-create-network',
  imports: [Banner, Button, Field, FormField, FormRoot],
  template: `
    <h2>Todavía no tenés una red</h2>
    <p>
      Las empresas que invites reciben un aviso cuando cambiás precios o tu catálogo. Nadie ve tu
      stock.
    </p>
    @if (error()) {
      <app-banner tone="bad" [heading]="error()" />
    }
    <form [formRoot]="network">
      <app-field
        label="Nombre"
        help="Lo ven las empresas que invites."
        [formField]="network.name"
      />
      <button appButton type="submit" [working]="network().submitting()">Crear mi red</button>
    </form>
  `,
  styles: `
    :host,
    form {
      display: grid;
      justify-items: start;
      gap: 14px;
      max-width: 520px;
    }
    form,
    app-field {
      width: 100%;
    }
  `,
})
export class CreateNetwork {
  private readonly http = inject(HttpClient);

  /** There is one now, or there may be: it has to be read. */
  readonly created = output<Created>();

  protected readonly error = signal('');
  protected readonly network = form(
    signal({ name: '' }),
    ({ name }) => {
      required(name, { message: 'Escribí un nombre.' });
      maxLength(name, 120, { message: 'Puede tener hasta 120 caracteres.' });
    },
    { submission: { action: () => this.create(), onInvalid: focusFirstError } },
  );

  private async create(): Promise<TreeValidationResult> {
    this.error.set('');
    try {
      const name = this.network.name().value().trim();
      await firstValueFrom(this.http.post('/api/v1/network', { name }));
      this.created.emit({ notice: 'Creaste tu red. Ya podés invitar empresas.' });
    } catch (error) {
      if (mayBeDone(error)) {
        this.created.emit({ warning: UNCERTAIN });
        return undefined;
      }
      if (apiErrorOf(error)?.code === 'NETWORK_EXISTS') {
        this.created.emit({ warning: errorMessage(error) });
        return undefined;
      }
      const errors = serverErrors(this.network, error);
      this.error.set(errors.length ? '' : errorMessage(error));
      return errors;
    }
    return undefined;
  }
}
