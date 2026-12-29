import { Component, input, output, signal } from '@angular/core';
import { FormField, FormRoot, TreeValidationResult, form, required } from '@angular/forms/signals';
import { apiErrorOf } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';
import { Modal } from '../ui/modal';

/**
 * Asks for the password, so nobody can turn it off in a session that was left open. The password
 * only lives here: it is gone when the screen removes this dialog.
 */
@Component({
  selector: 'app-turn-off-two-factor',
  imports: [Banner, Button, Field, FormField, FormRoot, Modal],
  template: `
    <app-modal
      heading="Desactivar la doble verificación"
      [busy]="passwordForm().submitting()"
      [(open)]="open"
      (closed)="closed.emit()"
    >
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      }
      <form id="turn-off-two-factor" [formRoot]="passwordForm">
        <p>Al ingresar te vamos a pedir solo el mail y la contraseña, sin el código.</p>
        <app-field
          label="Tu contraseña"
          type="password"
          autocomplete="current-password"
          [formField]="passwordForm.password"
        />
      </form>
      <button
        actions
        appButton="secondary"
        type="button"
        [disabled]="passwordForm().submitting()"
        (click)="open.set(false)"
      >
        Cancelar
      </button>
      <button
        actions
        appButton
        type="submit"
        form="turn-off-two-factor"
        [working]="passwordForm().submitting()"
      >
        Desactivar
      </button>
    </app-modal>
  `,
  styles: `
    form {
      display: grid;
      gap: 14px;
    }
    p {
      color: var(--muted);
    }
    app-banner {
      margin-bottom: 12px;
    }
  `,
})
export class TurnOffTwoFactor {
  /** Fails only when the server refused: then the person can correct it here. */
  readonly run = input.required<(password: string) => Promise<void>>();
  readonly closed = output<void>();

  protected readonly open = signal(true);
  protected readonly error = signal('');
  protected readonly passwordForm = form(
    signal({ password: '' }),
    (person) => {
      required(person.password, { message: 'Escribí tu contraseña.' });
    },
    { submission: { action: () => this.send(), onInvalid: focusFirstError } },
  );

  private async send(): Promise<TreeValidationResult> {
    this.error.set('');
    try {
      await this.run()(this.passwordForm.password().value());
    } catch (error) {
      if (apiErrorOf(error)?.code === 'BAD_CREDENTIALS') {
        const fieldTree = this.passwordForm.password;
        fieldTree().focusBoundControl();
        // The usual message also speaks of the mail, and here nobody wrote one.
        return { kind: 'server', fieldTree, message: 'La contraseña no es correcta.' };
      }
      const errors = serverErrors(this.passwordForm, error);
      this.error.set(errors.length ? '' : errorMessage(error));
      return errors;
    }
    this.open.set(false);
    return undefined;
  }
}
