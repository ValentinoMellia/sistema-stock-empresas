package com.stockempresas.product;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.stockempresas.shared.IdempotencyKey;

/** One row of the stock history. Nothing here changes it, and the database forbids it too. */
@Entity
class StockMovement {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "stock_movement_seq")
	@SequenceGenerator(name = "stock_movement_seq", sequenceName = "stock_movement_seq", allocationSize = 50)
	private Long id;

	private Long productId;

	private Long companyId;

	@Enumerated(EnumType.STRING)
	private MovementType type;

	private int quantity;

	private int resultingStock;

	/** Null when nobody wrote one. */
	private String reason;

	/** Null in the initial stock: it is not registered with a key. */
	private UUID requestKey;

	@JdbcTypeCode(SqlTypes.CHAR)
	private String requestHash;

	/** Only in the movements of a shipment. They have no key: the shipment has it. */
	private Long shipmentId;

	private Long userId;

	private Instant createdAt;

	protected StockMovement() {
	}

	/** The resulting stock is the one the product has now, so the product changes first. */
	StockMovement(Product product, MovementType type, int quantity, Long userId, Instant createdAt) {
		this.productId = product.id();
		this.companyId = product.companyId();
		this.type = type;
		this.quantity = quantity;
		this.resultingStock = product.stock();
		this.userId = userId;
		this.createdAt = createdAt;
	}

	StockMovement(Product product, MovementType type, int quantity, String reason, IdempotencyKey key, Long userId,
			Instant createdAt) {
		this(product, type, quantity, userId, createdAt);
		this.reason = reason;
		this.requestKey = key.value();
		this.requestHash = key.hash();
	}

	static StockMovement ofShipment(Long shipmentId, Product product, MovementType type, int quantity, Long userId,
			Instant createdAt) {
		var movement = new StockMovement(product, type, quantity, userId, createdAt);
		movement.shipmentId = shipmentId;
		return movement;
	}

	Long id() {
		return id;
	}

	MovementType type() {
		return type;
	}

	int quantity() {
		return quantity;
	}

	int resultingStock() {
		return resultingStock;
	}

	String reason() {
		return reason;
	}

	String requestHash() {
		return requestHash;
	}

	Long userId() {
		return userId;
	}

	Instant createdAt() {
		return createdAt;
	}

}
