package com.stockempresas.shipment;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import jakarta.validation.GroupSequence;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import jakarta.validation.groups.Default;

import io.swagger.v3.oas.annotations.media.ArraySchema;

import com.stockempresas.product.DispatchItem;
import com.stockempresas.shared.IdempotencyKey;

/** What the screen sends. The company that sends, the prices and the total are never here: the server knows them. */
record DispatchRequest(@NotNull(message = "Falta el destino") Long destinationId,
		@NotEmpty(message = "Falta al menos un producto")
		@Size(max = DispatchRequest.MAX_LINES, groups = Amount.class, message = "Puede tener hasta 100 productos")
		@ArraySchema(maxItems = DispatchRequest.MAX_LINES)
		List<@NotNull(message = "Falta el producto") @Valid Line> lines) {

	/** Declared twice on each list: the specification does not read a limit that has its own group. */
	static final int MAX_LINES = 100;

	/** The check of how many lines there are. */
	interface Amount {
	}

	/**
	 * First how many lines there are and, only if they are not too many, everything else. A limit does not
	 * stop the checks of each line: thousands of wrong ones would keep a processor busy for seconds.
	 */
	@GroupSequence({ Amount.class, Default.class })
	interface InOrder {
	}

	record Line(@NotNull(message = "Falta el producto") Long productId,
			@NotNull(message = "Falta la cantidad") @Positive(message = "Tiene que ser mayor a cero")
			@Max(value = 1_000_000, message = "Puede ser hasta 1.000.000") Integer quantity) {
	}

	/** The lines go by product, because the same ones in another order are the same shipment. */
	IdempotencyKey key(String header, Long userId) {
		var content = new ArrayList<Object>(List.of("DISPATCH_SHIPMENT", destinationId));
		lines.stream().sorted(Comparator.comparing(Line::productId)).forEach(line -> {
			content.add(line.productId());
			content.add(line.quantity());
		});
		content.add(userId);
		return IdempotencyKey.of(header, content.toArray());
	}

	boolean repeatsAProduct() {
		return lines.stream().map(Line::productId).distinct().count() < lines.size();
	}

	List<DispatchItem> items() {
		return lines.stream().map(line -> new DispatchItem(line.productId(), line.quantity())).toList();
	}

}
