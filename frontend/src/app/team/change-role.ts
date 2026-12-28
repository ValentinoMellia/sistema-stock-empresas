import { Component, input, linkedSignal, output, signal } from '@angular/core';
import { mayBeDone } from '../core/api-error.model';
import { retryMessage } from '../core/error-messages';
import { Role } from '../core/session';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Modal } from '../ui/modal';
import { RadioGroup } from '../ui/radio-group';
import { Member, ROLE_OPTIONS } from './member.model';

/** What an administrator can do with somebody of the company. */
@Component({
  selector: 'app-change-role',
  imports: [Banner, Button, Modal, RadioGroup],
  template: `
    <app-modal
      [heading]="member().name"
      [busy]="working()"
      [(open)]="open"
      (closed)="closed.emit(uncertain)"
    >
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      }
      <app-radio-group label="Rol" [options]="roles" [(value)]="role" focusChecked />
      <button
        class="deactivate"
        appButton="secondary"
        type="button"
        [disabled]="working()"
        (click)="deactivate.emit(); open.set(false)"
      >
        Desactivar a {{ member().name }}
      </button>
      <button
        actions
        appButton="secondary"
        type="button"
        [disabled]="working()"
        (click)="open.set(false)"
      >
        Cancelar
      </button>
      <button actions appButton type="button" [working]="working()" (click)="save()">
        Guardar rol
      </button>
    </app-modal>
  `,
  styles: `
    .deactivate {
      margin-top: 14px;
    }
    app-banner {
      margin-bottom: 12px;
    }
  `,
})
export class ChangeRole {
  readonly member = input.required<Member>();
  readonly run = input.required<(role: Role) => Promise<unknown>>();
  /** They want to deactivate instead: it is asked in another dialog, after closing this one. */
  readonly deactivate = output<void>();
  /** True if nobody knows whether it was done. */
  readonly closed = output<boolean>();

  protected readonly roles = ROLE_OPTIONS;
  protected readonly role = linkedSignal<string>(() => this.member().role);
  protected readonly open = signal(true);
  protected readonly working = signal(false);
  protected readonly error = signal('');
  protected uncertain = false;

  protected async save(): Promise<void> {
    if (this.working()) {
      return;
    }
    this.working.set(true);
    this.error.set('');
    try {
      // After a lost answer, the one of before may no longer be true.
      if (this.uncertain || this.role() !== this.member().role) {
        await this.run()(this.role() as Role);
      }
      this.uncertain = false;
      this.open.set(false);
    } catch (error) {
      this.uncertain ||= mayBeDone(error);
      this.error.set(retryMessage(error, this.uncertain));
    } finally {
      this.working.set(false);
    }
  }
}
