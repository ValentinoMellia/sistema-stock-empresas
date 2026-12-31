import { SchemaPath, email, required, validate } from '@angular/forms/signals';

/** What people write to read it better: 351 555-0134, 20-12345678-6. The API wants it without that. */
export const withoutMarks = (text: string) => text.replace(/[\s().-]/g, '');

export function phoneRules(phone: SchemaPath<string>): void {
  required(phone, { message: 'Escribí tu teléfono.' });
  validate(phone, ({ value }) =>
    !value() || /^[+\d]\d{7,19}$/.test(withoutMarks(value()))
      ? undefined
      : { kind: 'phone', message: 'Tiene que tener de 8 a 20 números.' },
  );
}

/** The mail of an account, in the screens that sign in to it or send it a code. */
export function mailRules(mail: SchemaPath<string>): void {
  required(mail, { message: 'Escribí tu mail.' });
  email(mail, { message: 'Tiene que ser como nombre@empresa.com.' });
}

export function newPasswordRules(password: SchemaPath<string>): void {
  required(password, { message: 'Elegí una contraseña.' });
  validate(password, ({ value }) => {
    if (value() && value().length < 12) {
      return { kind: 'short', message: 'Tiene que tener 12 caracteres o más.' };
    }
    // The server only uses 72 bytes, and an accented letter takes two.
    return new TextEncoder().encode(value()).length > 72
      ? { kind: 'long', message: 'Es demasiado larga.' }
      : undefined;
  });
}
