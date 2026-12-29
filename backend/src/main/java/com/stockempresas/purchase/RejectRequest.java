package com.stockempresas.purchase;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.stockempresas.shared.PlainText;

/** Why the supplier does not take the purchase. The version is the one the screen showed. */
record RejectRequest(
		@NotBlank(message = "Falta el motivo") @Size(max = 500, message = "Puede tener hasta 500 caracteres") @PlainText String reason,
		@NotNull(message = "Falta la versión") Long version) {

	RejectRequest {
		reason = reason == null ? null : reason.strip();
	}

}
