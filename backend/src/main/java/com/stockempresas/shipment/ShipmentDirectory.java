package com.stockempresas.shipment;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

/**
 * Where the goods of some purchases are, for the module that only keeps the purchases. It is not an API operation and
 * does not check who asks: the numbers must come from purchases that the person can see. The two companies of a
 * purchase are the ones of its shipment.
 */
@Component
public class ShipmentDirectory {

	public record Located(Long id, String status) {
	}

	/** One step of the timeline of a shipment. */
	public record Step(Long id, String type, Long userId, String reason, Instant createdAt) {
	}

	private final ShipmentRepository shipments;

	private final ShipmentEventRepository events;

	ShipmentDirectory(ShipmentRepository shipments, ShipmentEventRepository events) {
		this.shipments = shipments;
		this.events = events;
	}

	/** The shipment of each purchase that already left. One query, however many there are. */
	public Map<Long, Located> ofPurchases(Collection<Long> purchaseIds) {
		return shipments.findByPurchaseIdIn(purchaseIds)
			.stream()
			.collect(Collectors.toMap(Shipment::purchaseId,
					shipment -> new Located(shipment.id(), shipment.status().name())));
	}

	/** What happened to a shipment, in order. */
	public List<Step> stepsOf(Long shipmentId) {
		return events.findByShipmentIdOrderById(shipmentId)
			.stream()
			.map(event -> new Step(event.id(), event.type().name(), event.userId(), event.reason(), event.createdAt()))
			.toList();
	}

}
