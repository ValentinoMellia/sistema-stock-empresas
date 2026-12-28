import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { IN_SIGHT, Place } from '../core/layout/layout';
import { placesOf } from '../core/places';
import { Session } from '../core/session';
import { Icon } from '../ui/icon';

const MY_ACCOUNT: Place = { label: 'Mi cuenta', icon: 'person', path: '/account' };

/** The places that do not fit in the menu of a phone. */
@Component({
  selector: 'app-more',
  imports: [Icon, RouterLink],
  template: `
    <h1>Más</h1>
    <ul>
      @for (place of places(); track place.path) {
        <li>
          <a [routerLink]="place.path"><app-icon [name]="place.icon" />{{ place.label }}</a>
        </li>
      }
    </ul>
  `,
  styles: `
    ul {
      padding: 0;
      list-style: none;
    }
    li {
      border-bottom: 1px solid var(--line);
    }
    a {
      display: flex;
      align-items: center;
      gap: 12px;
      min-height: 56px;
      color: var(--ink);
      font-weight: 700;
      text-decoration: none;
    }
  `,
})
export class More {
  private readonly user = inject(Session).user;
  protected readonly places = computed(() => [
    ...placesOf(this.user()!.role).slice(IN_SIGHT),
    MY_ACCOUNT,
  ]);
}
