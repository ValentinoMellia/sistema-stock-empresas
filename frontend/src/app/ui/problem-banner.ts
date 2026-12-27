import { Component, ElementRef, input, output, viewChild } from '@angular/core';
import { Problem } from '../core/basket';
import { Banner } from './banner';
import { Button } from './button';

/** Why a list of quantities cannot go on, with the way out when it is because of one product. */
@Component({
  selector: 'app-problem-banner',
  imports: [Banner, Button],
  template: `
    <app-banner #banner tabindex="-1" tone="bad" [heading]="problem().text">
      @if (problem().product; as product) {
        <button appButton="secondary" type="button" (click)="remove.emit(product)">
          {{ button() }}
        </button>
      }
      <ng-content />
    </app-banner>
  `,
})
export class ProblemBanner<T> {
  readonly problem = input.required<Problem<T>>();
  readonly button = input.required<string>();
  readonly remove = output<T>();
  private readonly banner = viewChild.required<unknown, ElementRef<HTMLElement>>('banner', {
    read: ElementRef,
  });

  focus(): void {
    this.banner().nativeElement.focus();
  }
}
