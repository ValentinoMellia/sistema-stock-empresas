package com.stockempresas.product;

import java.math.BigDecimal;

/** A copy of the product as it was when its units left. The barcode and the price are null when it has none. */
public record DispatchedItem(Long productId, String name, String barcode, BigDecimal price, int quantity) {
}
