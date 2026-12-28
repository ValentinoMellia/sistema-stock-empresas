import { Component, ViewEncapsulation } from '@angular/core';

/**
 * Dresses a real table. In a phone each row becomes an item of a list, and these classes of the
 * cells say where each one goes: "title" above, "aside" on the right, "number" for quantities.
 * "answer" has a box to write in and takes a whole row. The rest go below the title, one after the other, and "data-label" gives them their name.
 * "keep" is never split, such as a code or a date, and "free" is text of a person, cut where needed.
 */
@Component({
  selector: 'table[appDataTable]',
  template: '<ng-content />',
  // The rows belong to the screen: with the usual isolation these styles would not reach them.
  encapsulation: ViewEncapsulation.None,
  styles: `
    table[appDataTable] {
      width: 100%;
      border-collapse: collapse;

      th {
        height: 40px;
        padding: 0 8px;
        border-bottom: 1px solid var(--ink);
        font-size: 0.8125rem;
        text-align: left;
      }
      td {
        height: var(--touch);
        padding: 0 8px;
        border-bottom: 1px solid var(--line);
      }
      .number {
        text-align: right;
      }
      /* Whatever a person wrote, also a word with no end, stays inside the page. */
      td.title,
      td.free {
        overflow-wrap: anywhere;
      }
      /* A price, a quantity, a code or a date is read as one piece. */
      td.number,
      td.keep {
        white-space: nowrap;
      }
    }

    /* A tablet, with the menu beside: every column gives up some air so that they all fit. */
    @media screen and (min-width: 768px) and (max-width: 999px) {
      table[appDataTable] {
        th,
        td {
          padding: 0 3px;
        }
      }
    }

    /* Not when printing: a sheet is narrower than this, and it needs the headings. */
    @media screen and (max-width: 767px) {
      table[appDataTable] {
        &,
        tbody {
          display: block;
        }
        thead {
          position: absolute;
          clip-path: inset(50%);
        }
        tr {
          position: relative;
          display: flex;
          flex-wrap: wrap;
          padding: 10px 0;
          border-bottom: 1px solid var(--line);
        }
        tr:has(.aside) {
          padding-right: 112px;
        }
        td {
          height: auto;
          padding: 0;
          border: 0;
          color: var(--muted);
          font-size: 0.8125rem;
        }
        /* Only here: in a wide table it would squeeze the other columns and cut their words. */
        td:not(.number) {
          overflow-wrap: anywhere;
        }
        td[data-label]::before {
          content: attr(data-label) '\\00a0';
        }
        td:not(.title, .aside, .answer):has(~ td:not(.title, .aside, .answer))::after {
          content: '\\00a0·\\00a0';
        }
        td.title {
          flex-basis: 100%;
          order: -1;
          color: var(--ink);
          font-size: 1rem;
          font-weight: 700;
        }
        td.answer {
          flex-basis: 100%;
          margin-top: 8px;
        }
        td.aside {
          position: absolute;
          top: 0;
          right: 0;
          bottom: 0;
          display: flex;
          align-items: center;
          color: var(--ink);
          font-size: 0.9375rem;
          font-weight: 700;
        }
      }
    }
  `,
})
export class DataTable {}
