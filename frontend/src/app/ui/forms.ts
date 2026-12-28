import { FieldTree } from '@angular/forms/signals';

/** For the onInvalid of a form: takes the person to the first thing to correct. */
export function focusFirstError(form: FieldTree<unknown>): void {
  form().errorSummary()[0]?.fieldTree().focusBoundControl();
}
