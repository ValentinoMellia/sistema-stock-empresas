import { Component, booleanAttribute, input, output, signal } from '@angular/core';
import {
  FormField,
  FormRoot,
  TreeValidationResult,
  form,
  maxLength,
  validate,
} from '@angular/forms/signals';
import { apiErrorOf, mayBeDone } from '../core/api-error.model';
import { errorMessage, retryMessage } from '../core/error-messages';
import { serverErrors } from '../core/form-errors';
import { Banner } from './banner';
import { Button } from './button';
import { Field } from './field';
import { focusFirstError } from './forms';
import { Modal } from './modal';

/** What the screen showed is no longer true: it has to be read again before trying again. */
export const OUTDATED = ['VERSION_CONFLICT', 'INVALID_STATUS', 'NOT_ENOUGH_STOCK'];

/**
 * Asks before doing something that others will see, and for the reason when there has to be one.
 * If another person was faster it closes: what the screen showed is no longer true.
 */
@Component({
  selector: 'app-action-dialog',
  imports: [Banner, Button, Field, FormField, FormRoot, Modal],
  template: `
    <app-modal
      [heading]="heading()"
      [busy]="actionForm().submitting()"
      [(open)]="open"
      (closed)="closed.emit(uncertain)"
    >
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      }
      <ng-content />
      <form id="action-dialog" [formRoot]="actionForm">
        @if (reason()) {
          <app-field [label]="reason()" [formField]="actionForm.reason" />
        }
      </form>
      <button
        actions
        appButton="secondary"
        type="button"
        [disabled]="actionForm().submitting()"
        (click)="open.set(false)"
      >
        Volver
      </button>
      <button
        actions
        appButton
        type="submit"
        form="action-dialog"
        [working]="actionForm().submitting()"
      >
        {{ button() }}
      </button>
    </app-modal>
  `,
  styles: `
    app-banner {
      margin-bottom: 12px;
    }
    form:not(:empty) {
      margin-top: 14px;
    }
  `,
})
export class ActionDialog {
  readonly heading = input.required<string>();
  /** The same words of what it does: never "yes" or "accept". */
  readonly button = input.required<string>();
  /** The label of the reason. Without it, no reason is asked. */
  readonly reason = input('');
  readonly optional = input(false, { transform: booleanAttribute });
  readonly run = input.required<(reason: string) => Promise<unknown>>();

  readonly done = output<void>();
  /** Another person changed it first. Says it in words. */
  readonly outdated = output<string>();
  /** True if nobody knows whether something was done: the answer was lost. */
  readonly closed = output<boolean>();

  protected readonly open = signal(true);
  protected readonly error = signal('');
  protected uncertain = false;
  protected readonly actionForm = form(
    signal({ reason: '' }),
    (action) => {
      validate(action.reason, ({ value }) =>
        this.reason() && !this.optional() && !value().trim()
          ? { kind: 'required', message: 'Escribí el motivo.' }
          : undefined,
      );
      maxLength(action.reason, 500, { message: 'Puede tener hasta 500 caracteres.' });
    },
    { submission: { action: () => this.act(), onInvalid: focusFirstError } },
  );

  private async act(): Promise<TreeValidationResult> {
    this.error.set('');
    try {
      await this.run()(this.actionForm.reason().value().trim());
    } catch (error) {
      if (OUTDATED.includes(apiErrorOf(error)?.code ?? '')) {
        this.open.set(false);
        this.outdated.emit(errorMessage(error));
        return undefined;
      }
      this.uncertain ||= mayBeDone(error);
      const errors = serverErrors(this.actionForm, error);
      this.error.set(errors.length ? '' : retryMessage(error, this.uncertain));
      return errors;
    }
    this.uncertain = false;
    this.open.set(false);
    this.done.emit();
    return undefined;
  }
}
