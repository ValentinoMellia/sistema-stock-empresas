package com.stockempresas.shipment;

import java.math.BigDecimal;
import java.time.Instant;

/** One row of the shipment list. The purchase is null until purchases exist. */
record ShipmentSummary(Long id, String otherCompany, ShipmentStatus status, Long purchaseId, BigDecimal total,
		Instant createdAt) {

	static ShipmentSummary of(Shipment shipment, String otherCompany, BigDecimal total) {
		return new ShipmentSummary(shipment.id(), otherCompany, shipment.status(), null, total, shipment.createdAt());
	}

}
