package com.stockempresas.product;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import com.stockempresas.shared.PlainText;

/** The seen stock and the version are the ones the screen showed: they tell if something changed meanwhile. */
record CorrectStockRequest(
		@NotNull(message = "Falta el stock nuevo") @PositiveOrZero(message = "Tiene que ser cero o más")
		@Max(value = 1_000_000_000, message = "Puede ser hasta 1.000.000.000") Integer newStock,
		@NotNull(message = "Falta el stock que viste") @PositiveOrZero(message = "Tiene que ser cero o más")
		@Max(value = 1_000_000_000, message = "Puede ser hasta 1.000.000.000") Integer seenStock,
		@NotBlank(message = "Falta el motivo") @Size(max = 500, message = "Puede tener hasta 500 caracteres") @PlainText String reason,
		@NotNull(message = "Falta la versión") Long version) {

	CorrectStockRequest {
		reason = reason == null ? null : reason.strip();
	}

}
