package com.stockempresas.shipment;

import java.math.BigDecimal;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;

import com.stockempresas.product.DispatchedItem;

/** One product of a shipment. The name, the barcode and the price are copies: an old delivery note never changes. */
@Entity
class ShipmentLine {

	@Id
	@GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "shipment_line_seq")
	@SequenceGenerator(name = "shipment_line_seq", sequenceName = "shipment_line_seq", allocationSize = 50)
	private Long id;

	private Long shipmentId;

	/** The two companies are repeated here so the database can check that each product is of its own one. */
	private Long originId;

	private Long destinationId;

	private Long originProductId;

	/** The product of the receiver where the units entered. Null until then. */
	private Long destinationProductId;

	private String name;

	/** Null when the product had none. */
	private String barcode;

	/** Null when the product had none. */
	private BigDecimal unitPrice;

	private int sentQuantity;

	/** The latest count. Null until the goods are counted. */
	private Integer receivedQuantity;

	@Enumerated(EnumType.STRING)
	private DifferenceReason differenceReason;

	protected ShipmentLine() {
	}

	ShipmentLine(Shipment shipment, DispatchedItem item) {
		this.shipmentId = shipment.id();
		this.originId = shipment.originId();
		this.destinationId = shipment.destinationId();
		this.originProductId = item.productId();
		this.name = item.name();
		this.barcode = item.barcode();
		this.unitPrice = item.price();
		this.sentQuantity = item.quantity();
	}

	/** The numbers must be checked already. */
	void count(int quantity, DifferenceReason reason) {
		this.receivedQuantity = quantity;
		this.differenceReason = reason;
	}

	void enterIn(Long productId) {
		this.destinationProductId = productId;
	}

	Long id() {
		return id;
	}

	Long shipmentId() {
		return shipmentId;
	}

	Long originProductId() {
		return originProductId;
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

	int sentQuantity() {
		return sentQuantity;
	}

	/** What did not arrive, once the goods are counted. */
	int missingQuantity() {
		return sentQuantity - receivedQuantity;
	}

	Integer receivedQuantity() {
		return receivedQuantity;
	}

	DifferenceReason differenceReason() {
		return differenceReason;
	}

}
