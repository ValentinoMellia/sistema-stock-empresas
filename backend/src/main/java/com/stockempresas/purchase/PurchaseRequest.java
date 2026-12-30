package com.stockempresas.purchase;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.validation.GroupSequence;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import jakarta.validation.groups.Default;

import io.swagger.v3.oas.annotations.media.ArraySchema;

import com.stockempresas.shared.IdempotencyKey;
import com.stockempresas.shared.InvalidFieldException;

/**
 * What the screen sends. The seen price is only compared: the one that is saved, and the total, come
 * from the server.
 */
record PurchaseRequest(@NotNull(message = "Falta el proveedor") Long supplierId,
		@NotEmpty(message = "Falta al menos un producto")
		@Size(max = PurchaseRequest.MAX_LINES, groups = Amount.class, message = "Puede tener hasta 100 productos")
		@ArraySchema(maxItems = PurchaseRequest.MAX_LINES)
		List<@NotNull(message = "Falta el producto") @Valid Line> lines) {

	/** Declared twice on each list: the specification does not read a limit that has its own group. */
	static final int MAX_LINES = 100;

	/** What the specification says of "version", the same wherever a purchase carries it. */
	static final String VERSION = "Cada cambio del pedido la sube. Se manda la que se vio en pantalla: si el pedido ya tiene "
			+ "otra, VERSION_CONFLICT.";

	/** The check of how many lines there are. */
	interface Amount {
	}

	/** First how many lines there are and, only if they are not too many, everything else, as in a dispatch. */
	@GroupSequence({ Amount.class, Default.class })
	interface InOrder {
	}

	/** The price stays as it arrived: giving two decimals to 1e999999999 before validating it would fill the memory. */
	record Line(@NotNull(message = "Falta el producto") Long productId,
			@NotNull(message = "Falta la cantidad") @Positive(message = "Tiene que ser mayor a cero")
			@Max(value = 1_000_000, message = "Puede ser hasta 1.000.000") Integer quantity,
			@NotNull(message = "Falta el precio")
			@DecimalMin(value = "0.01", message = "Tiene que ser 0,01 o más")
			@DecimalMax(value = "9999999999.99", message = "Puede ser hasta 9.999.999.999,99")
			@Digits(integer = Integer.MAX_VALUE, fraction = 2, message = "Puede tener hasta dos decimales")
			BigDecimal seenPrice) {
	}

	/**
	 * The lines go by product, because the same ones in another order are the same purchase. The price
	 * goes without its last zeros: 1500 and 1500.00 are the same one.
	 */
	IdempotencyKey key(String header, Long userId) {
		var content = new ArrayList<Object>(List.of("SEND_PURCHASE", supplierId));
		lines.stream().sorted(Comparator.comparing(Line::productId)).forEach(line -> {
			content.add(line.productId());
			content.add(line.quantity());
			content.add(line.seenPrice().stripTrailingZeros());
		});
		content.add(userId);
		return IdempotencyKey.of(header, content.toArray());
	}

	/** The same for any list of lines: a product can be only once. */
	static Map<Long, Line> byProduct(List<Line> lines) {
		if (lines.stream().map(Line::productId).distinct().count() < lines.size()) {
			throw new InvalidFieldException("lines", "Cada producto puede estar una sola vez");
		}
		return lines.stream().collect(Collectors.toMap(Line::productId, Function.identity()));
	}

}
