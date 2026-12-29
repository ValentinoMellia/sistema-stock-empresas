import { Directive, ElementRef, afterNextRender, inject } from '@angular/core';

/** For what appears by surprise, such as a conflict: takes the person there. */
@Directive({ selector: '[appTakeFocus]', host: { tabindex: '-1' } })
export class TakeFocus {
  constructor() {
    const element = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    afterNextRender(() => element.focus());
  }
}
