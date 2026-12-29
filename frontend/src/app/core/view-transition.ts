import { inject } from '@angular/core';
import { Router, ViewTransitionInfo } from '@angular/router';

/** Searching, filtering and changing the page keep the person on the same screen. */
export function isSameScreen(from: string, to: string): boolean {
  const screen = (address: string) => address.split(/[?#]/)[0];
  return screen(from) === screen(to);
}

/** Without this, every letter typed in a search would fade the whole screen. */
export function skipNeedlessTransition({ transition }: ViewTransitionInfo): void {
  const navigation = inject(Router).currentNavigation();
  const from = navigation?.previousNavigation?.finalUrl?.toString();
  const to = navigation?.finalUrl?.toString() ?? '';
  const stays = from !== undefined && isSameScreen(from, to);
  if (stays || matchMedia('(prefers-reduced-motion: reduce)').matches) {
    transition.skipTransition();
  }
}
