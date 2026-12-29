package com.stockempresas.product;

import java.math.BigDecimal;

/** All that another company sees of a product: never its stock, its version or its internal code. */
record CatalogResponse(Long id, String name, String barcode, BigDecimal price) {

	static CatalogResponse of(Product product) {
		return new CatalogResponse(product.id(), product.name(), product.barcode(), product.price());
	}

}
