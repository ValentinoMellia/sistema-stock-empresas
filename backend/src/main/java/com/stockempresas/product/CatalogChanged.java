package com.stockempresas.product;

import java.math.BigDecimal;

/** The product already changed. Whoever listens runs in the same transaction: if one fails, nothing is saved. */
record CatalogChanged(Product product, CatalogChangeType type, BigDecimal oldPrice, BigDecimal newPrice, boolean visible,
		Long userId) {

	/** Other companies only see the price of what is published. The old price is null when it is the first one. */
	static CatalogChanged price(Product product, BigDecimal oldPrice, Long userId) {
		return new CatalogChanged(product, CatalogChangeType.PRICE, oldPrice, product.price(), product.published(), userId);
	}

	/** Both are for other companies: what is offered now, with its price, or that it is not offered any more. */
	static CatalogChanged publication(Product product, Long userId) {
		return product.published()
				? new CatalogChanged(product, CatalogChangeType.PUBLISHED, null, product.price(), true, userId)
				: new CatalogChanged(product, CatalogChangeType.WITHDRAWN, null, null, true, userId);
	}

}
