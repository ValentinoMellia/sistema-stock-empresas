package com.stockempresas.shipment;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/** What was counted in one line. The line keeps only the latest count, and this one stays with its event. */
@Embeddable
record ShipmentCount(Long lineId, Long shipmentId, int quantity, @Enumerated(EnumType.STRING) DifferenceReason reason) {
}
