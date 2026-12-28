import { FieldTree, ValidationError } from '@angular/forms/signals';
import { apiErrorOf } from './api-error.model';
import { errorMessage } from './error-messages';

/**
 * Puts each error of the API next to its field and takes the person to the first one. The codes
 * that speak about a field, such as a repeated one, say which. Gives nothing if no field is to blame.
 */
export function serverErrors<T extends object>(
  form: FieldTree<T>,
  error: unknown,
  fieldOfCode: Record<string, keyof T & string> = {},
): ValidationError.WithFieldTree[] {
  const answer = apiErrorOf(error);
  const blamed = fieldOfCode[answer?.code ?? ''];
  const wrong = blamed ? [{ field: blamed, message: errorMessage(error) }] : (answer?.errors ?? []);
  const fields = form as unknown as Record<string, FieldTree<unknown> | undefined>;
  const found = wrong.flatMap(({ field, message }) => {
    const fieldTree = fields[field];
    return fieldTree ? [{ kind: 'server', fieldTree, message }] : [];
  });
  found[0]?.fieldTree().focusBoundControl();
  return found;
}
