import { inputBinding, signal, twoWayBinding } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Modal } from './modal';

// jsdom has no showModal. The focus and the Escape key belong to the browser: they are tried by hand.
beforeAll(() => {
  HTMLDialogElement.prototype.showModal = function () {
    this.open = true;
  };
  HTMLDialogElement.prototype.close = function () {
    this.open = false;
    this.dispatchEvent(new Event('close'));
  };
});

async function createModal(startsOpen: boolean) {
  const open = signal(startsOpen);
  const fixture = TestBed.createComponent(Modal, {
    bindings: [inputBinding('heading', () => '¿Rechazar el envío?'), twoWayBinding('open', open)],
  });
  await fixture.whenStable();
  const dialog: HTMLDialogElement = fixture.nativeElement.querySelector('dialog');
  return { fixture, dialog, open };
}

describe('Modal', () => {
  it('opens and closes when the screen says so', async () => {
    const { fixture, dialog, open } = await createModal(false);
    expect(dialog.open).toBe(false);

    open.set(true);
    await fixture.whenStable();
    expect(dialog.open).toBe(true);

    open.set(false);
    await fixture.whenStable();
    expect(dialog.open).toBe(false);
  });

  it('tells the screen when the browser closes it, as with Escape', async () => {
    const { dialog, open } = await createModal(true);

    dialog.close();

    expect(open()).toBe(false);
  });

  it('is named by its heading', async () => {
    const { dialog } = await createModal(true);

    const name = dialog.querySelector(`#${dialog.getAttribute('aria-labelledby')}`);
    expect(name?.textContent).toBe('¿Rechazar el envío?');
  });
});
