package com.stockempresas.purchase;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

import com.stockempresas.shared.PlainText;

/** For the answers that end the purchase and say why. The version is the one the screen showed. */
record ReasonRequest(
		@NotBlank(message = "Falta el motivo") @Size(max = 500, message = "Puede tener hasta 500 caracteres") @PlainText String reason,
		@Schema(description = PurchaseRequest.VERSION) @NotNull(message = "Falta la versión") Long version) {

	ReasonRequest {
		reason = reason == null ? null : reason.strip();
	}

}
