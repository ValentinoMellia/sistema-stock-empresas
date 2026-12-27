import { FieldTree, ValidationError } from '@angular/forms/signals';
import { apiErrorOf } from './api-error.model';
import { errorMessage } from './error-messages';

/**
 * Puts each error of the API next to its field and takes the person to the first one. The codes
 * that speak about a field, such as a repeated one, say which. "company.cuit" is a field inside another. Gives nothing if no field is to blame.
 */
export function serverErrors<T extends object>(
  form: FieldTree<T>,
  error: unknown,
  fieldOfCode: Record<string, string> = {},
): ValidationError.WithFieldTree[] {
  const answer = apiErrorOf(error);
  const blamed = fieldOfCode[answer?.code ?? ''];
  const wrong = blamed ? [{ field: blamed, message: errorMessage(error) }] : (answer?.errors ?? []);
  const found = wrong.flatMap(({ field, message }) => {
    const fieldTree = at(form, field);
    return fieldTree ? [{ kind: 'server', fieldTree, message }] : [];
  });
  found[0]?.fieldTree().focusBoundControl();
  return found;
}

type Fields = Record<string, FieldTree<unknown> | undefined>;

function at(form: unknown, path: string): FieldTree<unknown> | undefined {
  return path
    .split('.')
    .reduce((fields: unknown, name) => (fields as Fields | undefined)?.[name], form) as
    FieldTree<unknown> | undefined;
}
