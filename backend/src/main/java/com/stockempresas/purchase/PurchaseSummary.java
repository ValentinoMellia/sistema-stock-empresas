package com.stockempresas.purchase;

import java.math.BigDecimal;
import java.time.Instant;

/** One row of the purchase list. The status of the shipment is null until the purchase is dispatched. */
record PurchaseSummary(Long id, String otherCompany, PurchaseStatus status, String shipmentStatus, BigDecimal total,
		Instant createdAt) {

	static PurchaseSummary of(Purchase purchase, String otherCompany, String shipmentStatus, BigDecimal total) {
		return new PurchaseSummary(purchase.id(), otherCompany, purchase.status(), shipmentStatus, total,
				purchase.createdAt());
	}

}
