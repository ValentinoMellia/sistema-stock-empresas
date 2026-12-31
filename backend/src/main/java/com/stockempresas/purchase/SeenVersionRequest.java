package com.stockempresas.purchase;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;

/** For the answers that say nothing else. The version is the one the screen showed, so it is that same purchase. */
record SeenVersionRequest(@Schema(description = PurchaseRequest.VERSION)
		@NotNull(message = "Falta la versión") Long version) {
}
