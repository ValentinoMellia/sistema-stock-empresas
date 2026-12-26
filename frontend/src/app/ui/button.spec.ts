import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Button } from './button';

@Component({
  imports: [Button],
  template: `<button appButton type="button" [working]="working()" (click)="send()">
    Mandar
  </button>`,
})
class Screen {
  readonly working = signal(false);
  sent = 0;

  send(): void {
    this.sent++;
    this.working.set(true);
  }
}

@Component({
  imports: [Button],
  template: `<button appButton type="button" [disabled]="true">Mandar</button>`,
})
class OffScreen {}

describe('Button', () => {
  it('sends once although it is clicked twice', async () => {
    const fixture = TestBed.createComponent(Screen);
    await fixture.whenStable();
    const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');

    button.click();
    await fixture.whenStable();
    button.click();

    expect(fixture.componentInstance.sent).toBe(1);
  });

  it('respects a screen that turns it off for another reason', async () => {
    const fixture = TestBed.createComponent(OffScreen);
    await fixture.whenStable();

    expect(fixture.nativeElement.querySelector('button').disabled).toBe(true);
  });

  it('works again when the operation ends', async () => {
    const fixture = TestBed.createComponent(Screen);
    fixture.componentInstance.working.set(true);
    await fixture.whenStable();

    fixture.componentInstance.working.set(false);
    await fixture.whenStable();
    fixture.nativeElement.querySelector('button').click();

    expect(fixture.componentInstance.sent).toBe(1);
  });
});
