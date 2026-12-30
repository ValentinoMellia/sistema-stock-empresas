package com.stockempresas.purchase;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

import com.stockempresas.shared.PlainText;

/** For the supplier that stops a purchase. It can say why, and a blank reason is the same as none. */
record HoldRequest(@Size(max = 500, message = "Puede tener hasta 500 caracteres") @PlainText String reason,
		@Schema(description = PurchaseRequest.VERSION) @NotNull(message = "Falta la versión") Long version) {

	HoldRequest {
		reason = reason == null || reason.isBlank() ? null : reason.strip();
	}

}
