import { Component, input } from '@angular/core';
import { IsActiveMatchOptions, Params, RouterLink, RouterLinkActive } from '@angular/router';
import { Option } from './select';

export interface Tab {
  label: string;
  /** What it leaves in the address. The other filters are forgotten. */
  params?: Params;
  current?: boolean;
  /** Another screen, instead of another side of this one: the address says which is the current. */
  path?: string;
}

/** The first side is what the address without anything shows. */
export const sideTabs = (sides: Option[], current: string): Tab[] =>
  sides.map(({ value, label }, i) => ({
    ...{ label, params: i ? { side: value } : {}, current: value === current },
  }));

/** Links between the two sides of a list. Each one has its address, so going back works. */
@Component({
  selector: 'app-tabs',
  imports: [RouterLink, RouterLinkActive],
  template: `
    <nav [attr.aria-label]="label()">
      @for (tab of tabs(); track tab.label) {
        @if (tab.path) {
          <a
            [routerLink]="tab.path"
            routerLinkActive
            [routerLinkActiveOptions]="EXACT"
            ariaCurrentWhenActive="page"
            >{{ tab.label }}</a
          >
        } @else {
          <a
            routerLink="."
            [queryParams]="tab.params"
            [attr.aria-current]="tab.current ? 'page' : null"
            >{{ tab.label }}</a
          >
        }
      }
    </nav>
  `,
  styles: `
    nav {
      display: flex;
      gap: 4px;
      border-bottom: 1px solid var(--line);
    }
    a {
      display: flex;
      align-items: center;
      min-height: var(--touch);
      padding: 0 16px;
      border-bottom: 3px solid transparent;
      color: var(--muted);
      text-decoration: none;
    }
    a[aria-current] {
      border-color: var(--primary);
      color: var(--ink);
      font-weight: 700;
    }
  `,
})
export class Tabs {
  readonly label = input.required<string>();
  readonly tabs = input.required<Tab[]>();

  /** Its filters and its page do not change which screen it is. */
  protected readonly EXACT: IsActiveMatchOptions = {
    ...{ paths: 'exact', queryParams: 'ignored', matrixParams: 'ignored', fragment: 'ignored' },
  };
}
