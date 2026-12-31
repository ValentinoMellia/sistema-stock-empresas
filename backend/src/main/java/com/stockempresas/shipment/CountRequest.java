package com.stockempresas.shipment;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.ArraySchema;

import com.stockempresas.shared.InvalidFieldException;

/** What the receiver counted. It is checked as DispatchRequest: first how many lines there are, then each one. */
record CountRequest(@NotNull(message = "Falta la versión") Long version,
		@NotEmpty(message = "Falta al menos un producto")
		@Size(max = DispatchRequest.MAX_LINES, groups = DispatchRequest.Amount.class,
				message = "Puede tener hasta 100 productos")
		@ArraySchema(maxItems = DispatchRequest.MAX_LINES)
		List<@NotNull(message = "Falta el producto") @Valid Line> lines) {

	/** The reason is only for the lines where something is missing. */
	record Line(@NotNull(message = "Falta el producto") Long lineId,
			@NotNull(message = "Falta la cantidad") @PositiveOrZero(message = "Tiene que ser cero o más") Integer quantity,
			DifferenceReason reason) {
	}

	/** The counted lines by their id, once they are checked against the ones that were sent. */
	Map<Long, Line> countOf(List<ShipmentLine> sent) {
		var sentQuantities = sent.stream().collect(Collectors.toMap(ShipmentLine::id, ShipmentLine::sentQuantity));
		var ids = lines.stream().map(Line::lineId).collect(Collectors.toSet());
		if (ids.size() < lines.size() || !ids.equals(sentQuantities.keySet())) {
			throw new InvalidFieldException("lines", "Contá cada producto del envío una sola vez");
		}
		for (int index = 0; index < lines.size(); index++) {
			var line = lines.get(index);
			int missing = sentQuantities.get(line.lineId()) - line.quantity();
			if (missing < 0) {
				throw new InvalidFieldException("lines[" + index + "].quantity", "Es más de lo que mandaron");
			}
			if (missing > 0 && line.reason() == null) {
				throw new InvalidFieldException("lines[" + index + "].reason", "Falta decir qué pasó");
			}
			if (missing == 0 && line.reason() != null) {
				throw new InvalidFieldException("lines[" + index + "].reason", "Va solo cuando falta algo");
			}
		}
		return lines.stream().collect(Collectors.toMap(Line::lineId, Function.identity()));
	}

}
