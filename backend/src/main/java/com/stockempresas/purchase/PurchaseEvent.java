package com.stockempresas.purchase;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;

/** One step in the timeline of a purchase, and who did it. */
@Entity
class PurchaseEvent {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "purchase_event_seq")
	@SequenceGenerator(name = "purchase_event_seq", sequenceName = "purchase_event_seq", allocationSize = 50)
	private Long id;

	private Long purchaseId;

	@Enumerated(EnumType.STRING)
	private PurchaseEventType type;

	private Long userId;

	/** Null for the steps that do not ask for one, and when it is optional and nobody wrote it. */
	private String reason;

	private Instant createdAt;

	protected PurchaseEvent() {
	}

	PurchaseEvent(Long purchaseId, PurchaseEventType type, Long userId, Instant createdAt) {
		this.purchaseId = purchaseId;
		this.type = type;
		this.userId = userId;
		this.createdAt = createdAt;
	}

	/** For the steps that say why, or can. */
	PurchaseEvent(Long purchaseId, PurchaseEventType type, Long userId, String reason, Instant createdAt) {
		this(purchaseId, type, userId, createdAt);
		this.reason = reason;
	}

	Long id() {
		return id;
	}

	PurchaseEventType type() {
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
