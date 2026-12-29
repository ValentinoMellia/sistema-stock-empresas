package com.stockempresas.product;

import java.util.List;

/** What the screen receives when the stock is not enough. A list, because a shipment moves many products. */
record StockShortage(List<Line> products) {

	static StockShortage of(Product product, int requested) {
		return new StockShortage(List.of(new Line(product.id(), requested, product.available())));
	}

	record Line(Long productId, int requested, int available) {
	}

}
