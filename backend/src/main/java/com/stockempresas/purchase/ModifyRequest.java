package com.stockempresas.purchase;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import com.stockempresas.purchase.PurchaseRequest.Line;

/**
 * All that the buyer wants now, not only what changed. The lines are the ones of PurchaseRequest and are checked in
 * the same order. There is no supplier, because it cannot change.
 */
record ModifyRequest(@Schema(description = PurchaseRequest.VERSION) @NotNull(message = "Falta la versión") Long version,
		@NotEmpty(message = "Falta al menos un producto")
		@Size(max = PurchaseRequest.MAX_LINES, groups = PurchaseRequest.Amount.class,
				message = "Puede tener hasta 100 productos")
		@ArraySchema(maxItems = PurchaseRequest.MAX_LINES)
		List<@NotNull(message = "Falta el producto") @Valid Line> lines) {
}
