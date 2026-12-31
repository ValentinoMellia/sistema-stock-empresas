import { computed, linkedSignal } from '@angular/core';
import { moneyText, unitsText } from './formats';

interface Item {
  id: number;
  name: string;
  price: number | null;
}

/** What was written for a product. */
export interface Chosen<T> {
  product: T;
  text: string;
}

/** Null if it is not a whole number, written without points. */
export const wholeNumber = (text: string): number | null =>
  /^\d+$/.test(text.trim()) ? Number(text) : null;

/** Only to explain it: the server does its own sums. Null if nothing has a price. */
export const totalOf = (lines: { price: number | null; quantity: number }[]): number | null =>
  lines.some(({ price }) => price !== null)
    ? lines.reduce((total, { price, quantity }) => total + (price ?? 0) * quantity, 0)
    : null;

/** The quantities written next to the products of a list. They stay while searching others. */
export class Basket<T extends Item> {
  /** Each time the list arrives, what was chosen takes its price and its stock from there. */
  private readonly chosen = linkedSignal<readonly T[], ReadonlyMap<number, Chosen<T>>>({
    source: () => this.listed(),
    computation: (listed, previous) => {
      const chosen = new Map(previous?.value);
      for (const product of listed) {
        const before = chosen.get(product.id);
        if (before) {
          chosen.set(product.id, { ...before, product });
        }
      }
      return chosen;
    },
  });

  readonly lines = computed(() =>
    [...this.chosen().values()]
      .map(({ product, text }) => ({ product, quantity: wholeNumber(text) ?? 0 }))
      .filter(({ quantity }) => quantity > 0),
  );
  readonly units = computed(() => this.lines().reduce((sum, { quantity }) => sum + quantity, 0));
  readonly total = computed(() =>
    totalOf(this.lines().map(({ product, quantity }) => ({ price: product.price, quantity }))),
  );
  /** "limit" says what is wrong with a quantity that is a number, or nothing. */
  constructor(
    private readonly listed: () => readonly T[],
    private readonly limit: (product: T, quantity: number) => string,
  ) {}

  /** "total" is for a screen that sends other prices than the ones here. */
  summary(total = this.total()): string {
    const { length } = this.lines();
    return length
      ? `${length === 1 ? '1 producto' : `${length} productos`}, ${unitsText(this.units())}.` +
          (total === null ? '' : ` Total: ${moneyText(total)}`)
      : '';
  }

  textOf(product: T): string {
    return this.chosen().get(product.id)?.text ?? '';
  }

  problemOf(product: T, text = this.textOf(product)): string {
    if (!text.trim()) {
      return '';
    }
    const quantity = wholeNumber(text);
    return quantity === null ? 'Escribí un número entero.' : this.limit(product, quantity);
  }

  write(product: T, text: string): void {
    this.chosen.update((chosen) => new Map(chosen).set(product.id, { product, text }));
  }

  /** What is known now of something chosen. The quantity stays. */
  refresh(product: T): void {
    this.write(product, this.textOf(product));
  }

  remove(product: T): void {
    this.chosen.update((chosen) => new Map([...chosen].filter(([id]) => id !== product.id)));
  }

  firstProblem(): Problem<T> | undefined {
    for (const { product, text } of this.chosen().values()) {
      const problem = this.problemOf(product, text);
      if (problem) {
        const why = problem[0].toLowerCase() + problem.slice(1);
        return { text: `«${product.name}»: ${why}`, product };
      }
    }
    return undefined;
  }
}

/** Why it cannot go on. */
export interface Problem<T> {
  text: string;
  /** It may be in another page of the list, so it can be taken out from the message. */
  product?: T;
}
