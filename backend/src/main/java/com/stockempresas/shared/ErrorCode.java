package com.stockempresas.shared;

import org.springframework.http.HttpStatus;

/** Fixed codes of the API. The screen translates each one into a message. */
public enum ErrorCode {

	VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "Hay datos para corregir."),
	SESSION_REQUIRED(HttpStatus.UNAUTHORIZED, "Volvé a ingresar."),
	BAD_CREDENTIALS(HttpStatus.UNAUTHORIZED, "El mail o la contraseña no son correctos."),
	EMAIL_NOT_CONFIRMED(HttpStatus.FORBIDDEN, "Falta confirmar tu mail."),
	LAST_ADMIN(HttpStatus.CONFLICT, "Tu empresa necesita al menos un administrador activo."),
	INVALID_INVITATION(HttpStatus.NOT_FOUND, "La invitación no sirve o venció. Pedí otra."),
	CUIT_TAKEN(HttpStatus.CONFLICT, "Ese CUIT ya está registrado."),
	INVALID_CODE(HttpStatus.UNAUTHORIZED, "No pudimos confirmarlo. Revisá los datos o pedí otro código."),
	MAIL_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "No pudimos mandar el mail. Probá de nuevo en unos minutos."),
	COMPANY_SUSPENDED(HttpStatus.FORBIDDEN, "Tu empresa está suspendida."),
	NOT_ALLOWED(HttpStatus.FORBIDDEN, "No tenés permiso para hacer esto."),
	INVALID_CSRF(HttpStatus.FORBIDDEN, "Actualizá la página."),
	NOT_FOUND(HttpStatus.NOT_FOUND, "No lo encontramos."),
	VERSION_CONFLICT(HttpStatus.CONFLICT, "Otra persona lo modificó. Mirá cómo quedó."),
	INVALID_STATUS(HttpStatus.CONFLICT, "Esto ya cambió de estado. Mirá cómo quedó."),
	NETWORK_EXISTS(HttpStatus.CONFLICT, "Tu empresa ya tiene una red."),
	ALREADY_INVITED(HttpStatus.CONFLICT, "Ya invitaste a esa empresa."),
	CODE_TAKEN(HttpStatus.CONFLICT, "Ya tenés un producto con ese código."),
	BARCODE_TAKEN(HttpStatus.CONFLICT, "Ya tenés un producto con ese código de barras."),
	NOT_ENOUGH_STOCK(HttpStatus.CONFLICT, "No alcanza el stock disponible."),
	KEY_REUSED(HttpStatus.UNPROCESSABLE_CONTENT, "No pudimos completar la operación."),
	STOCK_CHANGED(HttpStatus.CONFLICT, "El stock cambió. Mirá cuánto hay ahora."),
	BELOW_RESERVED(HttpStatus.CONFLICT, "No puede quedar menos de lo que está reservado."),
	COMPANY_DOES_NOT_SELL(HttpStatus.FORBIDDEN, "Tu empresa no tiene activada la venta a otras."),
	PRICE_REQUIRED(HttpStatus.CONFLICT, "Poné un precio antes de publicarlo."),
	OTHER_COMPANY_SUSPENDED(HttpStatus.CONFLICT, "La otra empresa está suspendida."),
	OTHER_COMPANY_LIMIT(HttpStatus.CONFLICT, "No pudimos completar la operación. Hablalo con la otra empresa."),
	BARCODE_REQUIRED(HttpStatus.CONFLICT, "Cargale el código de barras antes de mandarlo."),
	PRICE_CHANGED(HttpStatus.CONFLICT, "Cambió el precio de un producto."),
	PRODUCT_UNAVAILABLE(HttpStatus.CONFLICT, "Un producto ya no está a la venta."),
	OPEN_PURCHASES(HttpStatus.CONFLICT,
			"Tenés pedidos sin terminar. Respondelos o cancelalos antes de dejar de vender."),
	BUSY(HttpStatus.SERVICE_UNAVAILABLE, "Otra operación está en curso y no se guardó nada. Probá de nuevo."),
	TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "Esperá un momento y probá de nuevo."),
	UNEXPECTED_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "No pudimos completar la operación. Probá de nuevo.");

	private final HttpStatus status;
	private final String detail;

	ErrorCode(HttpStatus status, String detail) {
		this.status = status;
		this.detail = detail;
	}

	public HttpStatus status() {
		return status;
	}

	/** Detail used when nobody gives a more precise one. */
	public String detail() {
		return detail;
	}

}
