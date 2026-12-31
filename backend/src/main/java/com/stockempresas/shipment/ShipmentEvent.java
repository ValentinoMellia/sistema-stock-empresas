package com.stockempresas.shipment;

import java.time.Instant;
import java.util.List;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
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

	/** Null for the steps that do not ask for one. */
	private String reason;

	private Instant createdAt;

	/** Only when the step was counting: one for each line, also when everything matched. */
	@ElementCollection
	@CollectionTable(name = "shipment_count", joinColumns = @JoinColumn(name = "event_id"))
	private List<ShipmentCount> counts = List.of();

	protected ShipmentEvent() {
	}

	ShipmentEvent(Long shipmentId, ShipmentEventType type, Long userId, Instant createdAt) {
		this.shipmentId = shipmentId;
		this.type = type;
		this.userId = userId;
		this.createdAt = createdAt;
	}

	/** For the steps that say why. */
	ShipmentEvent(Long shipmentId, ShipmentEventType type, Long userId, String reason, Instant createdAt) {
		this(shipmentId, type, userId, createdAt);
		this.reason = reason;
	}

	ShipmentEvent(Long shipmentId, ShipmentEventType type, Long userId, Instant createdAt, List<ShipmentCount> counts) {
		this(shipmentId, type, userId, createdAt);
		this.counts = counts;
	}

	Long id() {
		return id;
	}

	ShipmentEventType type() {
		return type;
	}

	Long userId() {
		return userId;
	}

	String reason() {
		return reason;
	}

	Instant createdAt() {
		return createdAt;
	}

}
