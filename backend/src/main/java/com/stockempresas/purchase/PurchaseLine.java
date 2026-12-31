package com.stockempresas.purchase;

import java.math.BigDecimal;
import java.util.List;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;

import com.stockempresas.product.PurchaseProducts.PublishedProduct;

/** One product of a purchase. The name, the barcode and the price are copies: what was seen when ordering. */
@Entity
class PurchaseLine {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "purchase_line_seq")
	@SequenceGenerator(name = "purchase_line_seq", sequenceName = "purchase_line_seq", allocationSize = 50)
	private Long id;

	private Long purchaseId;

	/** Repeated here so the database can check that the product is of the supplier. */
	private Long supplierId;

	private Long productId;

	private String name;

	/** Null when the product had none. */
	private String barcode;

	private BigDecimal unitPrice;

	private int requestedQuantity;

	/** Null until the supplier answers. */
	private Integer acceptedQuantity;

	protected PurchaseLine() {
	}

	PurchaseLine(Purchase purchase, PublishedProduct product, int quantity) {
		this.purchaseId = purchase.id();
		this.supplierId = purchase.supplierId();
		this.productId = product.id();
		this.name = product.name();
		this.barcode = product.barcode();
		this.unitPrice = product.price();
		this.requestedQuantity = quantity;
	}

	/** The number must be checked already: from zero to what was requested. */
	void accept(int quantity) {
		this.acceptedQuantity = quantity;
	}

	/** What was accepted does not count any more: the supplier has to answer again. */
	void forgetAnswer() {
		this.acceptedQuantity = null;
	}

	/** With what was accepted or, while there is no answer, with what was requested. */
	static BigDecimal totalOf(List<PurchaseLine> lines) {
		return lines.stream().map(PurchaseLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	private BigDecimal amount() {
		int quantity = acceptedQuantity == null ? requestedQuantity : acceptedQuantity;
		return unitPrice.multiply(BigDecimal.valueOf(quantity));
	}

	Long id() {
		return id;
	}

	Long purchaseId() {
		return purchaseId;
	}

	Long productId() {
		return productId;
	}

	String name() {
		return name;
	}

	String barcode() {
		return barcode;
	}

	BigDecimal unitPrice() {
		return unitPrice;
	}

	int requestedQuantity() {
		return requestedQuantity;
	}

	Integer acceptedQuantity() {
		return acceptedQuantity;
	}

}
