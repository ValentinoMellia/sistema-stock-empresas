import { httpResource } from '@angular/common/http';
import { Component, computed, input, output, signal, viewChild } from '@angular/core';
import { cuitProblem } from '../account/cuit';
import { withoutMarks } from '../account/person-rules';
import { isGone, mayBeDone } from '../core/api-error.model';
import { Company } from '../core/company';
import { errorMessage, retryMessage } from '../core/error-messages';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Field } from '../ui/field';
import { ListPage } from '../ui/list-page';
import { Modal } from '../ui/modal';

/** By CUIT, because two companies can have the same name. It shows who it is before inviting. */
@Component({
  selector: 'app-invite-company',
  imports: [Banner, Button, Field, Modal],
  template: `
    <app-modal
      heading="Invitar una empresa"
      [busy]="working()"
      [(open)]="open"
      (closed)="closed.emit(uncertain)"
    >
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      }
      <form id="invite-company" (submit)="$event.preventDefault(); send()">
        <app-field
          label="CUIT"
          numeric
          [value]="cuit()"
          [error]="problem()"
          [disabled]="working()"
          (valueChange)="write($event)"
        />
        <p role="status">
          @if (found(); as company) {
            Encontramos: {{ company.name }}.
          } @else if (search.isLoading()) {
            Buscando...
          }
        </p>
      </form>
      <button
        actions
        appButton="secondary"
        type="button"
        [disabled]="working()"
        (click)="open.set(false)"
      >
        Cancelar
      </button>
      <button actions appButton type="submit" form="invite-company" [working]="working()">
        Mandar invitación
      </button>
    </app-modal>
  `,
  styles: `
    /* Out of the flow: the modal is not one more block of the screen, with its own gap. */
    :host {
      position: absolute;
    }
    app-banner {
      margin-bottom: 12px;
    }
    p {
      min-height: 1.5em;
      margin-top: 6px;
    }
  `,
})
export class InviteCompany {
  readonly run = input.required<(company: Company) => Promise<unknown>>();
  /** True if nobody knows whether it was done. */
  readonly closed = output<boolean>();

  protected readonly open = signal(true);
  protected readonly working = signal(false);
  protected readonly error = signal('');
  protected uncertain = false;
  protected readonly cuit = signal('');
  /** The problems wait until the person wants to send: nobody likes to be corrected while typing. */
  private readonly tried = signal(false);
  private readonly number = computed(() => withoutMarks(this.cuit()));
  protected readonly search = httpResource<ListPage<Company>>(() =>
    cuitProblem(this.number())
      ? undefined
      : { url: '/api/v1/companies', params: { q: this.number() } },
  );
  private readonly matches = computed(() =>
    this.search.hasValue() ? this.search.value().content : undefined,
  );
  /** Only if there is one: the search also looks in the names, and anyone chooses theirs. */
  protected readonly found = computed(() => {
    const matches = this.matches();
    return matches?.length === 1 ? matches[0] : undefined;
  });
  protected readonly problem = computed(() => {
    if (!this.tried()) {
      return '';
    }
    if (!this.number()) {
      return 'Escribí el CUIT.';
    }
    if (this.search.error()) {
      return errorMessage(this.search.error());
    }
    return (
      cuitProblem(this.number()) ||
      (this.matches()?.length === 0 ? 'No encontramos ninguna empresa con ese CUIT.' : '') ||
      (this.matches() && !this.found()
        ? 'Encontramos más de una empresa y no sabemos cuál es.'
        : '')
    );
  });
  private readonly field = viewChild.required(Field);

  protected write(cuit: string): void {
    this.tried.set(false);
    this.error.set('');
    this.cuit.set(cuit);
  }

  protected async send(): Promise<void> {
    const company = this.found();
    if (this.working()) {
      return;
    }
    if (!company) {
      this.tried.set(true);
      this.field().focus();
      if (this.search.error()) {
        this.search.reload();
      }
      return;
    }
    this.working.set(true);
    this.error.set('');
    try {
      await this.run()(company);
      this.uncertain = false;
      this.open.set(false);
    } catch (error) {
      this.uncertain ||= mayBeDone(error);
      // Here a 404 is about the company: it was there when the search found it.
      this.error.set(
        isGone(error) ? 'Esa empresa ya no está disponible.' : retryMessage(error, this.uncertain),
      );
    } finally {
      this.working.set(false);
    }
  }
}
