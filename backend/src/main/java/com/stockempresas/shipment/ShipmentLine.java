package com.stockempresas.shipment;

import java.math.BigDecimal;

import jakarta.persistence.Entity;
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

	private String name;

	/** Null when the product had none. */
	private String barcode;

	/** Null when the product had none. */
	private BigDecimal unitPrice;

	private int sentQuantity;

	/** The latest count. Null until the goods are counted. */
	private Integer receivedQuantity;

	private String differenceReason;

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

	Long id() {
		return id;
	}

	Long shipmentId() {
		return shipmentId;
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

	Integer receivedQuantity() {
		return receivedQuantity;
	}

	String differenceReason() {
		return differenceReason;
	}

}
