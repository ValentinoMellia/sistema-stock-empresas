package com.stockempresas.shipment;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.stockempresas.shared.IdempotencyKey;

/**
 * Goods that travel from one company to another. The lines and the events keep the number of the
 * shipment, and not the other way round, so adding one does not change the version.
 */
@Entity
class Shipment {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "shipment_seq")
	@SequenceGenerator(name = "shipment_seq", sequenceName = "shipment_seq", allocationSize = 50)
	private Long id;

	private Long originId;

	private Long destinationId;

	/** Only its number. Null when it was sent without a purchase. */
	private Long purchaseId;

	@Enumerated(EnumType.STRING)
	private ShipmentStatus status;

	private UUID requestKey;

	@JdbcTypeCode(SqlTypes.CHAR)
	private String requestHash;

	private Instant createdAt;

	@Version
	private long version;

	protected Shipment() {
	}

	/** Every shipment starts on its way. */
	Shipment(Long originId, Long destinationId, Long purchaseId, IdempotencyKey key, Instant createdAt) {
		this.originId = originId;
		this.destinationId = destinationId;
		this.purchaseId = purchaseId;
		this.status = ShipmentStatus.IN_TRANSIT;
		this.requestKey = key.value();
		this.requestHash = key.hash();
		this.createdAt = createdAt;
	}

	/** What it is for one of its two companies. */
	ShipmentSide sideOf(Long companyId) {
		return originId.equals(companyId) ? ShipmentSide.SENT : ShipmentSide.RECEIVED;
	}

	Long otherCompany(Long companyId) {
		return originId.equals(companyId) ? destinationId : originId;
	}

	void moveTo(ShipmentStatus next) {
		status = next;
	}

	Long id() {
		return id;
	}

	Long originId() {
		return originId;
	}

	Long destinationId() {
		return destinationId;
	}

	Long purchaseId() {
		return purchaseId;
	}

	ShipmentStatus status() {
		return status;
	}

	String requestHash() {
		return requestHash;
	}

	Instant createdAt() {
		return createdAt;
	}

	long version() {
		return version;
	}

}
