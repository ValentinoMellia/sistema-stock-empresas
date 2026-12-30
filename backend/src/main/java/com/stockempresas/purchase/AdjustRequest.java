package com.stockempresas.purchase;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import com.stockempresas.shared.InvalidFieldException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * What the supplier can send of each product. It is checked as PurchaseRequest: first how many lines there are, then
 * each one.
 */
record AdjustRequest(@Schema(description = PurchaseRequest.VERSION) @NotNull(message = "Falta la versión") Long version,
		@NotEmpty(message = "Falta al menos un producto")
		@Size(max = PurchaseRequest.MAX_LINES, groups = PurchaseRequest.Amount.class,
				message = "Puede tener hasta 100 productos")
		@ArraySchema(maxItems = PurchaseRequest.MAX_LINES)
		List<@NotNull(message = "Falta el producto") @Valid Line> lines) {

	/** Zero is for a product that the supplier cannot send. */
	record Line(@NotNull(message = "Falta el producto") Long productId,
			@NotNull(message = "Falta la cantidad") @PositiveOrZero(message = "Tiene que ser cero o más") Integer quantity) {
	}

	/** The offered quantities by product, once they are checked against what was asked. */
	Map<Long, Integer> offerFor(List<PurchaseLine> asked) {
		var requested = asked.stream().collect(Collectors.toMap(PurchaseLine::productId, PurchaseLine::requestedQuantity));
		var ids = lines.stream().map(Line::productId).collect(Collectors.toSet());
		if (ids.size() < lines.size() || !ids.equals(requested.keySet())) {
			throw new InvalidFieldException("lines", "Respondé cada producto del pedido una sola vez");
		}
		for (int index = 0; index < lines.size(); index++) {
			var line = lines.get(index);
			if (line.quantity() > requested.get(line.productId())) {
				throw new InvalidFieldException("lines[" + index + "].quantity", "Es más de lo que pidieron");
			}
		}
		if (lines.stream().allMatch(line -> line.quantity() == 0)) {
			throw new InvalidFieldException("lines", "Dejá al menos un producto, o rechazá el pedido");
		}
		return lines.stream().collect(Collectors.toMap(Line::productId, Line::quantity));
	}

}
