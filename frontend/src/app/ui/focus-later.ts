import { Injector, afterNextRender, inject } from '@angular/core';

/** Moves the focus to something that is still about to be drawn. */
export function focusLater(): (find: () => { focus(): void } | undefined) => void {
  const injector = inject(Injector);
  return (find) => {
    afterNextRender(() => find()?.focus(), { injector });
  };
}
