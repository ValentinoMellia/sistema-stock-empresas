package com.stockempresas.purchase;

import java.math.BigDecimal;

/** What the screen receives for each price that is not the one the person saw. */
record PriceChange(Long productId, BigDecimal seenPrice, BigDecimal currentPrice) {
}
