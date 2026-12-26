package com.stockempresas.product;

import java.math.BigDecimal;

record ProductResponse(Long id, String code, String name, String barcode, int stock, int reserved, int available,
		BigDecimal price, boolean published, long version) {

	static ProductResponse of(Product product) {
		return new ProductResponse(product.id(), product.code(), product.name(), product.barcode(), product.stock(),
				product.reserved(), product.available(), product.price(), product.published(), product.version());
	}

}
