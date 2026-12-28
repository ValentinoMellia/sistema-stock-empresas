import { HttpResourceRef } from '@angular/common/http';
import { Signal, linkedSignal, untracked } from '@angular/core';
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

/** What the address says to search, up to what the longest name can have. */
export const searchText = (value: string | undefined) => (value ?? '').slice(0, 160);
