package com.stockempresas.shared;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Why someone says no: to a shipment, to what was counted or to a purchase. The version is the one the screen showed.
 */
public record ReasonRequest(
		@NotBlank(message = "Falta el motivo") @Size(max = 500, message = "Puede tener hasta 500 caracteres") @PlainText String reason,
		@Schema(description = ReasonRequest.VERSION) @NotNull(message = "Falta la versión") Long version) {

	/** What the specification says of "version". */
	private static final String VERSION = "Cada cambio la sube. Se manda la que se vio en pantalla: si ya tiene otra, "
			+ "VERSION_CONFLICT.";

	public ReasonRequest {
		reason = reason == null ? null : reason.strip();
	}

}
