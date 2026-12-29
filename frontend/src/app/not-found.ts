import { Component } from '@angular/core';
import { PageState } from './ui/page-state';

/** What an unknown address shows. */
@Component({
  selector: 'app-not-found',
  imports: [PageState],
  template: '<main><app-page-state kind="not-found" /></main>',
  styles: `
    main {
      padding: 32px;
    }
  `,
})
export class NotFound {}
