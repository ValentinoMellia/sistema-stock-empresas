import { Component, input, output } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { Icon } from '../../ui/icon';
import { IconName } from '../../ui/icons';

/** A place of the menu. */
export interface Place {
  label: string;
  icon: IconName;
  path: string;
}

/**
 * The frame around the screens: the menu goes on the left in a computer and below in a phone.
 * It shows the places it receives: whoever uses it decides which ones each role gets.
 */
@Component({
  selector: 'app-layout',
  imports: [Icon, RouterLink, RouterLinkActive],
  templateUrl: './layout.html',
  styleUrl: './layout.css',
})
export class Layout {
  readonly company = input.required<string>();
  readonly person = input.required<string>();
  readonly personRole = input.required<string>();
  readonly places = input.required<Place[]>();
  /** Turns off the button to sign out while it works. */
  readonly leaving = input(false);
  readonly signOut = output<void>();
}
