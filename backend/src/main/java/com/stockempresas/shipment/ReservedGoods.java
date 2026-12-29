package com.stockempresas.shipment;

import java.math.BigDecimal;
import java.util.List;

/**
 * What another module asks to send because it was agreed and reserved before. The price is the agreed one. The number
 * of the purchase is only kept: this module does not know what a purchase is.
 */
public record ReservedGoods(Long purchaseId, Long destinationId, List<Line> lines) {

	public record Line(Long productId, int quantity, BigDecimal unitPrice) {
	}

}
