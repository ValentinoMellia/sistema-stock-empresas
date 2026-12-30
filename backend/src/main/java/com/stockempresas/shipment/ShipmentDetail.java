package com.stockempresas.shipment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * One shipment, as each of its two companies sees it: only the side and the own names differ. The
 * screen shows a button for each action.
 */
record ShipmentDetail(Long id, ShipmentSide side, String origin, String destination, ShipmentStatus status,
		Long purchaseId, BigDecimal total, Instant createdAt, long version, List<String> actions, List<Line> lines,
		List<Event> events) {

	/** The own name is what the receiver calls the product with that barcode. */
	record Line(Long id, String name, String ownName, String barcode, BigDecimal unitPrice, int sentQuantity,
			Integer receivedQuantity, DifferenceReason differenceReason) {

		static Line of(ShipmentLine line, String ownName) {
			return new Line(line.id(), line.name(), ownName, line.barcode(), line.unitPrice(), line.sentQuantity(),
					line.receivedQuantity(), line.differenceReason());
		}

	}

	record Event(Long id, ShipmentEventType type, String user, String reason, Instant createdAt) {

		static Event of(ShipmentEvent event, String user) {
			return new Event(event.id(), event.type(), user, event.reason(), event.createdAt());
		}

	}

}
