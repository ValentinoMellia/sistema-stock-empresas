package com.stockempresas.product;

import java.math.BigDecimal;

/** The product already changed. Whoever listens runs in the same transaction: if one fails, nothing is saved. */
record CatalogChanged(Product product, CatalogChangeType type, BigDecimal oldPrice, BigDecimal newPrice, boolean visible,
		Long userId) {

	/** Other companies only see the price of what is published. The old price is null when it is the first one. */
	static CatalogChanged price(Product product, BigDecimal oldPrice, Long userId) {
		return new CatalogChanged(product, CatalogChangeType.PRICE, oldPrice, product.price(), product.published(), userId);
	}

}
