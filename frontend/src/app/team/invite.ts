import { Component, input, output, signal } from '@angular/core';
import {
  FormField,
  FormRoot,
  TreeValidationResult,
  email,
  form,
  required,
} from '@angular/forms/signals';
import { mayBeDone } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
import { Role } from '../core/session';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { focusFirstError } from '../ui/forms';
import { Modal } from '../ui/modal';
import { RadioGroup } from '../ui/radio-group';
import { ROLE_OPTIONS } from './member.model';

/** Only the mail and the role: the rest is written by whoever accepts. */
@Component({
  selector: 'app-invite',
  imports: [Banner, Button, Field, FormField, FormRoot, Modal, RadioGroup],
  template: `
    <app-modal
      heading="Invitar empleado"
      [busy]="invitation().submitting()"
      [(open)]="open"
      (closed)="closed.emit(uncertain)"
    >
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      }
      <form id="invite" [formRoot]="invitation">
        <app-field label="Mail" type="email" [formField]="invitation.email" />
        <app-radio-group label="Rol" [options]="roles" [formField]="invitation.role" />
        <p>Le llega un enlace que vence en 48 horas.</p>
      </form>
      <button
        actions
        appButton="secondary"
        type="button"
        [disabled]="invitation().submitting()"
        (click)="open.set(false)"
      >
        Cancelar
      </button>
      <button actions appButton type="submit" form="invite" [working]="invitation().submitting()">
        Mandar invitación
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
export class Invite {
  readonly run = input.required<(email: string, role: Role) => Promise<unknown>>();
  /** True if nobody knows whether it was done. */
  readonly closed = output<boolean>();

  protected readonly roles = ROLE_OPTIONS;
  protected readonly open = signal(true);
  protected readonly error = signal('');
  protected uncertain = false;
  protected readonly invitation = form(
    signal({ email: '', role: '' }),
    (invitation) => {
      required(invitation.email, { message: 'Escribí su mail.' });
      email(invitation.email, { message: 'Tiene que ser como nombre@empresa.com.' });
      required(invitation.role, { message: 'Elegí un rol.' });
    },
    { submission: { action: () => this.send(), onInvalid: focusFirstError } },
  );

  private async send(): Promise<TreeValidationResult> {
    const { email: address, role } = this.invitation().value();
    this.error.set('');
    try {
      await this.run()(address.trim(), role as Role);
    } catch (error) {
      // Without the mail the invitation may be there all the same.
      this.uncertain ||= mayBeDone(error);
      const errors = serverErrors(this.invitation, error);
      this.error.set(errors.length ? '' : errorMessage(error));
      return errors;
    }
    this.uncertain = false;
    this.open.set(false);
    return undefined;
  }
}
