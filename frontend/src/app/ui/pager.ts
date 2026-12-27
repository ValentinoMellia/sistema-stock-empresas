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

/** Goes below a list. The page stays in the address, counted from 1 as people do. */
@Component({
  selector: 'app-pager',
  imports: [DecimalPipe, Icon, RouterLink],
  template: `
    <p role="status">
      {{ first() | number }} a {{ last() | number }} de {{ page().totalElements | number }}
    </p>
    @if (page().totalPages > 1) {
      <nav aria-label="Páginas">
        @if (page().number > 0) {
          <a
            routerLink="."
            [queryParams]="{ page: page().number > 1 ? page().number : null }"
            queryParamsHandling="merge"
            aria-label="Página anterior"
          >
            <app-icon name="prev" />
          </a>
        }
        <strong>Página {{ page().number + 1 | number }} de {{ page().totalPages | number }}</strong>
        @if (page().number + 1 < page().totalPages) {
          <a
            routerLink="."
            [queryParams]="{ page: page().number + 2 }"
            queryParamsHandling="merge"
            aria-label="Página siguiente"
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
    a {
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

  protected readonly first = computed(() => this.page().number * this.page().size + 1);
  protected readonly last = computed(() =>
    Math.min(this.first() + this.page().size - 1, this.page().totalElements),
  );
}
