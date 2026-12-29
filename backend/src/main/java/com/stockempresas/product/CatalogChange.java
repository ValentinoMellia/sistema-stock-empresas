package com.stockempresas.product;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;

/** One notice: the price history of a product, and what other companies will be told. */
@Entity
class CatalogChange {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "catalog_change_seq")
	@SequenceGenerator(name = "catalog_change_seq", sequenceName = "catalog_change_seq", allocationSize = 50)
	private Long id;

	private Long companyId;

	private Long productId;

	@Enumerated(EnumType.STRING)
	private CatalogChangeType type;

	/** A copy: changing the name of the product later does not change the notice. */
	private String name;

	private BigDecimal oldPrice;

	private BigDecimal newPrice;

	/** If other companies can see it. */
	private boolean visible;

	private Long userId;

	private Instant createdAt;

	protected CatalogChange() {
	}

	CatalogChange(CatalogChanged change, Instant createdAt) {
		this.companyId = change.product().companyId();
		this.productId = change.product().id();
		this.type = change.type();
		this.name = change.product().name();
		this.oldPrice = change.oldPrice();
		this.newPrice = change.newPrice();
		this.visible = change.visible();
		this.userId = change.userId();
		this.createdAt = createdAt;
	}

	Long id() {
		return id;
	}

	Long companyId() {
		return companyId;
	}

	CatalogChangeType type() {
		return type;
	}

	String name() {
		return name;
	}

	BigDecimal oldPrice() {
		return oldPrice;
	}

	BigDecimal newPrice() {
		return newPrice;
	}

	Long userId() {
		return userId;
	}

	Instant createdAt() {
		return createdAt;
	}

}
