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
  const closed = vi.fn();
  fixture.componentInstance.closed.subscribe(closed);
  return { fixture, dialog, open, closed };
}

/** jsdom does not animate: this is the exit that a browser would be playing. */
function animate(dialog: HTMLDialogElement) {
  let finish!: () => void;
  let cancel!: () => void;
  const finished = new Promise<void>((resolve, reject) => {
    finish = resolve;
    cancel = () => reject(new DOMException('Cancelled', 'AbortError'));
  });
  dialog.getAnimations = () => [{ finished } as unknown as Animation];
  return { finish, cancel };
}

const settle = () => new Promise((resolve) => setTimeout(resolve));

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

  it('lets Escape close it, unless it is saving', async () => {
    const busy = signal(false);
    const fixture = TestBed.createComponent(Modal, {
      bindings: [inputBinding('heading', () => 'Cargando'), inputBinding('busy', busy)],
    });
    const escape = async () => {
      await fixture.whenStable();
      const cancel = new Event('cancel', { cancelable: true });
      fixture.nativeElement.querySelector('dialog').dispatchEvent(cancel);
      return cancel.defaultPrevented;
    };

    expect(await escape()).toBe(false);

    busy.set(true);
    expect(await escape()).toBe(true);
  });

  it('lets a box know that the person left it only while it is open', async () => {
    const { dialog } = await createModal(true);
    const box = document.createElement('input');
    const left = vi.fn();
    box.addEventListener('blur', left);
    dialog.append(box);

    box.dispatchEvent(new FocusEvent('blur'));
    expect(left).toHaveBeenCalledTimes(1);

    // The browser takes [open] away before it moves the focus out of the dialog.
    dialog.close();
    box.dispatchEvent(new FocusEvent('blur'));
    expect(left).toHaveBeenCalledTimes(1);
  });

  it('covers the screen behind only while it is leaving', async () => {
    const { fixture, dialog } = await createModal(true);
    const leave = animate(dialog);
    const shield = () => fixture.nativeElement.querySelector('.shield') as HTMLElement | null;
    expect(shield()).toBeNull();

    dialog.close();
    await fixture.whenStable();
    const press = new MouseEvent('mousedown', { bubbles: true, cancelable: true });
    shield()!.dispatchEvent(press);
    // Without this, a click there would take the focus away from the button that opened it.
    expect(press.defaultPrevented).toBe(true);

    leave.finish();
    await settle();
    await fixture.whenStable();
    expect(shield()).toBeNull();
  });

  it('is named by its heading', async () => {
    const { dialog } = await createModal(true);

    const name = dialog.querySelector(`#${dialog.getAttribute('aria-labelledby')}`);
    expect(name?.textContent).toBe('¿Rechazar el envío?');
  });

  it('tells at once that it closed when nothing is animating', async () => {
    const { dialog, closed } = await createModal(true);

    dialog.close();

    expect(closed).toHaveBeenCalledTimes(1);
  });

  it('tells that it closed when it has finished leaving', async () => {
    const { dialog, closed, open } = await createModal(true);
    const leave = animate(dialog);

    dialog.close();
    expect(open()).toBe(false);
    await settle();
    expect(closed).not.toHaveBeenCalled();

    leave.finish();
    await settle();
    expect(closed).toHaveBeenCalledTimes(1);
  });

  it('does not wait forever for an animation that was cancelled', async () => {
    const { dialog, closed } = await createModal(true);
    const leave = animate(dialog);

    dialog.close();
    leave.cancel();
    await settle();

    expect(closed).toHaveBeenCalledTimes(1);
  });

  it('says nothing if the screen is gone before it finished leaving', async () => {
    const { fixture, dialog, closed } = await createModal(true);
    const leave = animate(dialog);

    dialog.close();
    fixture.destroy();
    leave.finish();
    await settle();

    expect(closed).not.toHaveBeenCalled();
  });

  it('does not say it closed if it was opened again while leaving', async () => {
    const { fixture, dialog, closed, open } = await createModal(true);
    const leave = animate(dialog);

    dialog.close();
    await fixture.whenStable();
    open.set(true);
    await fixture.whenStable();
    leave.cancel();
    await settle();

    expect(dialog.open).toBe(true);
    expect(closed).not.toHaveBeenCalled();
  });

  it('says it once when it is closed again before the first exit finished', async () => {
    const { fixture, dialog, closed, open } = await createModal(true);
    const leave = animate(dialog);

    dialog.close();
    await fixture.whenStable();
    open.set(true);
    await fixture.whenStable();
    dialog.close();
    leave.finish();
    await settle();

    expect(closed).toHaveBeenCalledTimes(1);
  });
});
