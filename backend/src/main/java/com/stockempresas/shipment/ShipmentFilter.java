package com.stockempresas.shipment;

import jakarta.validation.constraints.Size;

import com.stockempresas.shared.PlainText;

/** What the list is filtered by. A null or empty value does not filter. */
record ShipmentFilter(ShipmentSide side, ShipmentStatus status,
		@Size(max = 160, message = "Puede tener hasta 160 caracteres") @PlainText String q) {

	ShipmentFilter {
		q = q == null ? "" : q.strip();
	}

}
