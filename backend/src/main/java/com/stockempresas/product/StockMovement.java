package com.stockempresas.product;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;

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

}
