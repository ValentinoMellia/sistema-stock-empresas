import { Component, signal } from '@angular/core';
import { Layout, Place } from '../core/layout/layout';
import { ActionBar } from '../ui/action-bar';
import { Banner } from '../ui/banner';
import { Button } from '../ui/button';
import { DataTable } from '../ui/data-table';
import { Field } from '../ui/field';
import { Modal } from '../ui/modal';
import { PageError, PageState } from '../ui/page-state';

/** Shows every piece with made-up data, to try them by hand. It is only for development. */
@Component({
  selector: 'app-pieces',
  imports: [ActionBar, Banner, Button, DataTable, Field, Layout, Modal, PageError, PageState],
  templateUrl: './pieces.html',
})
export class Pieces {
  protected readonly places: Place[] = [
    { label: 'Piezas', icon: 'tasks', path: '/pieces' },
    { label: 'Stock', icon: 'stock', path: '/stock' },
    { label: 'Pedidos', icon: 'orders', path: '/purchases' },
    { label: 'Envíos', icon: 'shipments', path: '/shipments' },
  ];
  protected readonly products = [
    { code: 'A-03', name: 'Alfajor triple', stock: 1260, reserved: 0 },
    { code: 'G-10', name: 'Gaseosa cola 2,25 L', stock: 300, reserved: 10 },
  ];
  protected readonly name = signal('Alfajor triple');
  protected readonly quantity = signal('0');
  protected readonly asking = signal(false);
  protected readonly sending = signal(false);
  protected readonly timesSent = signal(0);

  protected send(): void {
    this.timesSent.update((times) => times + 1);
    this.sending.set(true);
    setTimeout(() => this.sending.set(false), 2000);
  }
}
