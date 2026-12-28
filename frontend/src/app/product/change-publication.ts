import {
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { apiErrorOf } from '../core/api-error.model';
import { moneyText } from '../core/formats';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { Modal } from '../ui/modal';
import { TakeFocus } from '../ui/take-focus';
import { ProductDialog } from './product-dialog';

/** Puts the product in the catalog that other companies see, or takes it out. */
@Component({
  selector: 'app-change-publication',
  imports: [Banner, Button, Modal, TakeFocus],
  template: `
    <app-modal
      [heading]="
        product().published ? '¿Dejar de ofrecer este producto?' : '¿Publicar este producto?'
      "
      [(open)]="open"
      [busy]="working()"
      (closed)="closed.emit(uncertain)"
    >
      @if (replaced()) {
        <app-banner
          appTakeFocus
          tone="warn"
          heading="Otra persona cambió este producto. Mirá cómo quedó."
        >
          <button appButton="secondary" type="button" (click)="understood()">Entendido</button>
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
      <button
        #cancel
        actions
        appButton="secondary"
        type="button"
        [disabled]="working()"
        (click)="open.set(false)"
      >
        Cancelar
      </button>
      @if (!replaced()) {
        <button #main actions appButton type="button" [working]="working()" (click)="save()">
          {{ product().published ? 'Dejar de ofrecer' : 'Publicar' }}
        </button>
      }
    </app-modal>
  `,
  styleUrl: './product-dialog.css',
})
export class ChangePublication extends ProductDialog {
  private readonly injector = inject(Injector);
  private readonly main = viewChild('main', { read: ElementRef<HTMLElement> });
  private readonly cancel = viewChild('cancel', { read: ElementRef<HTMLElement> });
  private wanted?: boolean;
  protected readonly working = signal(false);
  protected readonly replaced = signal(false);
  protected readonly price = computed(() => {
    const { price } = this.product();
    return price === null ? 'un precio que falta poner' : moneyText(price);
  });

  protected understood(): void {
    this.replaced.set(false);
    // If it is already as asked, the main button now does the opposite: an Enter must not undo it.
    const safe = this.product().published === this.wanted ? this.cancel : this.main;
    afterNextRender(() => safe()?.nativeElement.focus(), { injector: this.injector });
  }

  protected async save(): Promise<void> {
    if (this.working()) {
      return;
    }
    const { name, version, published: before } = this.product();
    const published = !before;
    this.wanted = published;
    this.working.set(true);
    this.error.set('');
    try {
      await firstValueFrom(this.http.put(`${this.address()}/publication`, { published, version }));
      this.done(name, published);
    } catch (error) {
      if (apiErrorOf(error)?.code === 'VERSION_CONFLICT') {
        const latest = await this.refresh();
        // With a lost answer before, it was most likely this person. If not, the result is the same.
        if (this.uncertain && latest?.published === published) {
          this.done(name, published);
        } else {
          this.replaced.set(!!latest);
        }
      } else {
        this.error.set(this.explain(error));
      }
    } finally {
      this.working.set(false);
    }
  }

  private done(name: string, published: boolean): void {
    this.finish(`«${name}» ${published ? 'ya está en' : 'salió de'} tu catálogo.`);
  }
}
