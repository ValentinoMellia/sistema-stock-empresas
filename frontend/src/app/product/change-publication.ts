import { Component, computed, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf } from '../core/api-error.model';
import { errorMessage } from '../core/error-messages';
import { moneyText } from '../core/formats';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Modal } from '../ui/modal';
import { ProductDialog } from './product-dialog';

/** Puts the product in the catalog that other companies see, or takes it out. */
@Component({
  selector: 'app-change-publication',
  imports: [Banner, Button, Modal],
  template: `
    <app-modal
      [heading]="
        product().published ? '¿Dejar de ofrecer este producto?' : '¿Publicar este producto?'
      "
      [(open)]="open"
      (closed)="closed.emit()"
    >
      @if (replaced()) {
        <app-banner tone="warn" heading="Otra persona cambió este producto. Mirá cómo quedó.">
          <button appButton="secondary" type="button" (click)="replaced.set(false)">
            Entendido
          </button>
        </app-banner>
      }
      @if (error()) {
        <app-banner tone="bad" [heading]="error()" />
      }
      @if (product().published) {
        <p>
          «{{ product().name }}» sale de tu catálogo. Tu stock y los pedidos ya hechos no cambian.
        </p>
      } @else {
        <p>
          Cualquier empresa va a ver «{{ product().name }}» en tu catálogo, a {{ price() }}. Tu
          stock no se muestra.
        </p>
      }
      <button actions appButton="secondary" type="button" (click)="open.set(false)">
        Cancelar
      </button>
      @if (!replaced()) {
        <button actions appButton type="button" [working]="working()" (click)="save()">
          {{ product().published ? 'Dejar de ofrecer' : 'Publicar' }}
        </button>
      }
    </app-modal>
  `,
  styleUrl: './product-dialog.css',
})
export class ChangePublication extends ProductDialog {
  protected readonly working = signal(false);
  protected readonly replaced = signal(false);
  protected readonly price = computed(() => {
    const { price } = this.product();
    return price === null ? 'un precio que falta poner' : moneyText(price);
  });

  protected async save(): Promise<void> {
    if (this.working()) {
      return;
    }
    const { name, version, published: before } = this.product();
    const published = !before;
    this.working.set(true);
    this.error.set('');
    try {
      await firstValueFrom(this.http.put(`${this.address()}/publication`, { published, version }));
      this.finish(`«${name}» ${published ? 'ya está en' : 'salió de'} tu catálogo.`);
    } catch (error) {
      if (apiErrorOf(error)?.code === 'VERSION_CONFLICT') {
        this.replaced.set(!!(await this.refresh()));
      } else {
        this.error.set(errorMessage(error));
      }
    } finally {
      this.working.set(false);
    }
  }
}
