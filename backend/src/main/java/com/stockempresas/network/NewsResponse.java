package com.stockempresas.network;

import java.math.BigDecimal;
import java.time.Instant;

/** One notice of a supplier. The type is PUBLISHED, PRICE or WITHDRAWN. */
record NewsResponse(Long id, String type, String product, String company, BigDecimal oldPrice, BigDecimal newPrice,
		boolean isNew, Instant createdAt) {
}
