package com.stockempresas.product;

import java.math.BigDecimal;
import java.time.Instant;

/** The old price is null in the first one. */
record PriceChangeResponse(BigDecimal oldPrice, BigDecimal newPrice, String user, Instant createdAt) {

	static PriceChangeResponse of(CatalogChange change, String user) {
		return new PriceChangeResponse(change.oldPrice(), change.newPrice(), user, change.createdAt());
	}

}
