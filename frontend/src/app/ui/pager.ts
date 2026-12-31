import { DecimalPipe } from '@angular/common';
import { Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Icon } from './icon';

/** How the API describes the page of any list. The first one is the 0. */
export interface PageInfo {
  number: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** What the address says, if it is a page. Anyone can write there. */
export const pageNumber = (value: string | undefined) =>
  /^[1-9]\d{0,5}$/.test(value ?? '') ? +value! : 1;

/**
 * Goes below a list. The page stays in the address, counted from 1 as people do. In the first and
 * in the last page a link disappears, so the focus moves to the text beside it.
 */
@Component({
  selector: 'app-pager',
  imports: [DecimalPipe, Icon, RouterLink],
  template: `
    <p #status role="status" tabindex="-1">
      @if (past()) {
        No queda nada en esta página.
        <a
          routerLink="."
          [queryParams]="start()"
          queryParamsHandling="merge"
          (click)="status.focus()"
          >Ver la primera página</a
        >
      } @else {
        {{ first() | number }} a {{ last() | number }} de {{ page().totalElements | number }}
      }
    </p>
    @if (page().totalPages > 1 && !past()) {
      <nav aria-label="Páginas">
        @if (page().number > 0) {
          <a
            routerLink="."
            [queryParams]="previous()"
            queryParamsHandling="merge"
            aria-label="Página anterior"
            (click)="page().number === 1 && here.focus()"
          >
            <app-icon name="prev" />
          </a>
        }
        <strong #here tabindex="-1"
          >Página {{ page().number + 1 | number }} de {{ page().totalPages | number }}</strong
        >
        @if (page().number + 1 < page().totalPages) {
          <a
            routerLink="."
            [queryParams]="next()"
            queryParamsHandling="merge"
            aria-label="Página siguiente"
            (click)="page().number + 2 === page().totalPages && here.focus()"
          >
            <app-icon name="next" />
          </a>
        }
      </nav>
    }
  `,
  styles: `
    :host {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 0 16px;
      min-height: var(--touch);
      font-size: 0.875rem;
    }
    p {
      color: var(--muted);
    }
    nav {
      display: flex;
      align-items: center;
    }
    nav a {
      display: grid;
      place-items: center;
      width: var(--touch);
      height: var(--touch);
      color: var(--ink);
    }
  `,
})
export class Pager {
  readonly page = input.required<PageInfo>();
  /** Its name in the address, for a screen with more than one list. */
  readonly param = input('page');

  /** The address asks for a page after the last one. */
  protected readonly past = computed(
    () => this.page().number > 0 && this.page().number >= this.page().totalPages,
  );
  protected readonly start = computed(() => ({ [this.param()]: null }));
  protected readonly previous = computed(() => ({
    [this.param()]: this.page().number > 1 ? this.page().number : null,
  }));
  protected readonly next = computed(() => ({ [this.param()]: this.page().number + 2 }));
  protected readonly first = computed(() => this.page().number * this.page().size + 1);
  protected readonly last = computed(() =>
    Math.min(this.first() + this.page().size - 1, this.page().totalElements),
  );
}
