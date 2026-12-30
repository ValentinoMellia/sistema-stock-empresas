package com.stockempresas.product;

/**
 * A product that another module asks to send, and how many units. The screen is checked before: less than one here is
 * a mistake of ours, and a negative number would add stock when sending.
 */
public record DispatchItem(Long productId, int quantity) {

	public DispatchItem {
		if (quantity < 1) {
			throw new IllegalArgumentException("Product " + productId + " needs at least one unit");
		}
	}

}
