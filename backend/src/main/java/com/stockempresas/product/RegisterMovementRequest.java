package com.stockempresas.product;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import com.stockempresas.shared.PlainText;

/** The quantity is always positive: the type says if it comes in or goes out. */
record RegisterMovementRequest(
		@NotNull(message = "Falta el tipo") @Pattern(regexp = "INBOUND|OUTBOUND", message = "Tiene que ser una entrada o una salida") String type,
		@NotNull(message = "Falta la cantidad") @Positive(message = "Tiene que ser mayor a cero")
		@Max(value = 1_000_000, message = "Puede ser hasta 1.000.000") Integer quantity,
		@Size(max = 500, message = "Puede tener hasta 500 caracteres") @PlainText String reason) {

	/** An empty reason means none. */
	RegisterMovementRequest {
		reason = reason == null || reason.isBlank() ? null : reason.strip();
	}

	MovementType movementType() {
		return MovementType.valueOf(type);
	}

}
