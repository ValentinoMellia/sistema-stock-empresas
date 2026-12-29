package com.stockempresas.product;

import java.util.List;

/** What the screen receives when the stock is not enough. A list, because a shipment moves many products. */
record StockShortage(List<Line> products) {

	static StockShortage of(Product product, int requested) {
		return new StockShortage(List.of(Line.of(product, requested)));
	}

	record Line(Long productId, int requested, int available) {

		static Line of(Product product, int requested) {
			return new Line(product.id(), requested, product.available());
		}

	}

}
