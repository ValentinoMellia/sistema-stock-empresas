package com.stockempresas.activity;

import java.math.BigDecimal;
import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One thing that somebody did. The id repeats between types. Each type fills only its own fields and leaves the
 * others null.
 */
record ActivityResponse(Long id, ActivityType type,
		@Schema(description = "El paso del envío o del pedido, la clase de movimiento, o PRICE.") String action,
		@Schema(description = "Quién lo hizo, si es de mi empresa.") String user,
		@Schema(description = "La empresa que lo hizo, si fue la otra.") String otherCompany,
		@Schema(description = "El envío o el pedido; en movimientos y precios, el producto.") Long targetId,
		String product, @Schema(description = "Con su signo.") Integer quantity, BigDecimal oldPrice,
		BigDecimal newPrice, String reason, Instant createdAt) {
}
