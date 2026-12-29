package com.stockempresas.shipment;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;

/** One step in the timeline of a shipment, and who did it. */
@Entity
class ShipmentEvent {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "shipment_event_seq")
	@SequenceGenerator(name = "shipment_event_seq", sequenceName = "shipment_event_seq", allocationSize = 50)
	private Long id;

	private Long shipmentId;

	@Enumerated(EnumType.STRING)
	private ShipmentEventType type;

	private Long userId;

	private Instant createdAt;

	protected ShipmentEvent() {
	}

	ShipmentEvent(Long shipmentId, ShipmentEventType type, Long userId, Instant createdAt) {
		this.shipmentId = shipmentId;
		this.type = type;
		this.userId = userId;
		this.createdAt = createdAt;
	}

}
