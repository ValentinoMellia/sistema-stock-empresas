import { apiErrorOf, minutesToWait } from './api-error.model';

export const GENERAL_MESSAGE = 'No pudimos completar la operación. Probá de nuevo.';

/** Also said by the screens that have nothing to offer until the other company comes back. */
export const OTHER_SUSPENDED_MESSAGE =
  'La otra empresa está suspendida. Vas a poder seguir cuando la reactiven.';

/**
 * The only place that turns a code of the API into words. The screens can add what they know,
 * such as how much stock is left, but never show the code.
 */
const MESSAGES = new Map([
  // Any operation
  ['VALIDATION_ERROR', 'Hay datos para corregir.'],
  ['SESSION_REQUIRED', 'Tu sesión venció. Volvé a ingresar.'],
  ['NOT_ALLOWED', 'No tenés permiso para hacer esto.'],
  ['COMPANY_DOES_NOT_SELL', 'Tu empresa no tiene activada la venta a otras.'],
  ['INVALID_CSRF', 'Actualizá la página y probá de nuevo.'],
  ['NOT_FOUND', 'No lo encontramos.'],
  ['VERSION_CONFLICT', 'Otra persona lo modificó. Mirá cómo quedó.'],
  ['INVALID_STATUS', 'Esto ya cambió de estado. Mirá cómo quedó.'],
  ['KEY_REUSED', 'No pudimos completar la operación. Actualizá la página y probá de nuevo.'],
  ['BUSY', 'Otra operación está en curso y no se guardó nada. Probá de nuevo.'],
  ['TOO_MANY_REQUESTS', 'Esperá un momento y probá de nuevo.'],
  // Accounts
  ['BAD_CREDENTIALS', 'El mail o la contraseña no coinciden.'],
  ['EMAIL_NOT_CONFIRMED', 'Falta confirmar tu mail.'],
  ['INVALID_CODE', 'El código no coincide o venció. Pedí otro.'],
  ['COMPANY_SUSPENDED', 'Tu empresa está suspendida.'],
  ['MAIL_UNAVAILABLE', 'No pudimos mandar el mail. Probá de nuevo en unos minutos.'],
  ['CUIT_TAKEN', 'Ya hay una empresa registrada con ese CUIT.'],
  [
    'INVALID_INVITATION',
    'Este enlace ya no sirve. Pedile a tu administrador que te invite de nuevo.',
  ],
  ['LAST_ADMIN', 'Tiene que quedar al menos un administrador. Nombrá a otro antes de seguir.'],
  ['OPEN_PURCHASES', 'Hay pedidos sin terminar. Cerralos antes de hacer este cambio.'],
  // Products and stock
  ['CODE_TAKEN', 'Ya tenés un producto con ese código.'],
  ['BARCODE_TAKEN', 'Ya tenés un producto con ese código de barras.'],
  ['PRICE_REQUIRED', 'Ponele un precio antes de publicarlo.'],
  ['BARCODE_REQUIRED', 'Cargale el código de barras antes de mandarlo.'],
  ['NOT_ENOUGH_STOCK', 'No alcanza el stock. Bajá la cantidad.'],
  ['STOCK_CHANGED', 'El stock cambió mientras lo corregías. Mirá cuánto hay ahora.'],
  ['BELOW_RESERVED', 'No puede quedar menos stock que el reservado para pedidos.'],
  // Purchases and network
  ['OTHER_COMPANY_SUSPENDED', OTHER_SUSPENDED_MESSAGE],
  // Trying again would not help.
  ['OTHER_COMPANY_LIMIT', 'No pudimos completar la operación. Hablalo con la otra empresa.'],
  [
    'PRICE_CHANGED',
    'Cambió un precio mientras armabas el pedido. Revisá el total antes de mandar.',
  ],
  ['PRODUCT_UNAVAILABLE', 'Un producto ya no está a la venta. Sacalo del pedido.'],
  ['NETWORK_EXISTS', 'Tu empresa ya tiene una red.'],
  ['ALREADY_INVITED', 'Ya invitaste a esa empresa.'],
]);

export function errorMessage(error: unknown): string {
  const code = apiErrorOf(error)?.code;
  // "A moment" would not be true: a limit can ask for almost an hour.
  const minutes = code === 'TOO_MANY_REQUESTS' ? (minutesToWait(error) ?? 0) : 0;
  if (minutes > 1) {
    return `Probá de nuevo en ${minutes} minutos.`;
  }
  return MESSAGES.get(code ?? '') ?? GENERAL_MESSAGE;
}

/**
 * For an action that may be tried again. BUSY only speaks for this attempt: after a lost answer,
 * the one before may have been saved.
 */
export function retryMessage(error: unknown, uncertain: boolean): string {
  return uncertain && apiErrorOf(error)?.code === 'BUSY' ? GENERAL_MESSAGE : errorMessage(error);
}
