import { HttpResourceRef } from '@angular/common/http';
import { Signal, linkedSignal, untracked } from '@angular/core';
import { Router } from '@angular/router';
import { PageInfo } from './pager';
import { Option } from './select';

/** A page of any list of the API. */
export interface ListPage<T> {
  content: T[];
  page: PageInfo;
}

export interface ShownPage<T> extends ListPage<T> {
  filtered: boolean;
}

/**
 * Keeps the previous rows until the new ones arrive, so the screen does not jump. Each answer
 * remembers if it was filtered: the address may already say something else.
 */
export function shownPage<T>(
  resource: HttpResourceRef<ListPage<T> | undefined>,
  filtered: () => boolean,
): Signal<ShownPage<T> | undefined> {
  return linkedSignal<ListPage<T> | undefined, ShownPage<T> | undefined>({
    source: () => (resource.hasValue() ? resource.value() : undefined),
    computation: (arrived, previous) =>
      arrived ? { ...arrived, filtered: untracked(filtered) } : previous?.value,
  });
}

/** What the address says, if it is one of the options. Anyone can write there. */
export const oneOf = (options: Option[]) => (value: string | undefined) =>
  options.some((option) => option.value === value) ? value! : options[0].value;

/** Control and joining characters, half an emoji, and line breaks: no name can have them. */
const HIDDEN = /[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}]/gu;

/** What to search, as the server takes it: up to what the longest name can have, and visible. */
export const searchText = (value: string | undefined) =>
  (value ?? '').slice(0, 160).replace(HIDDEN, '').trim();

/** What to say instead of the list when it has no rows. Nothing while it loads, or if it failed. */
export function nothingIn<T>(
  resource: HttpResourceRef<ListPage<T> | undefined>,
  list: ShownPage<T> | undefined,
  empty: string,
  noMatch = 'No encontramos nada con esos filtros',
): string {
  if (resource.error() || !list || list.content.length) {
    return '';
  }
  return list.filtered ? noMatch : empty;
}

/** Leaves the filters in the address, and goes back to the first page. An empty one is taken out. */
export function filterList(router: Router, filters: Record<string, string | null>): void {
  const params = Object.entries(filters).map(([name, value]) => [name, value || null]);
  router.navigate([], {
    queryParams: { ...Object.fromEntries(params), page: null },
    queryParamsHandling: 'merge',
    replaceUrl: true,
  });
}
