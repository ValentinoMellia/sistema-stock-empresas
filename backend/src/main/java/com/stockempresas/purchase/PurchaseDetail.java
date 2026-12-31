package com.stockempresas.purchase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import com.stockempresas.product.PurchaseProducts.StockLevel;
import com.stockempresas.shipment.ShipmentDirectory.Step;

/**
 * One purchase, as each of its two companies sees it: only the side and the stock differ. The screen
 * shows a button for each action. The shipment is null until it is dispatched.
 */
record PurchaseDetail(Long id, PurchaseSide side, String buyer, String supplier, Long supplierId,
		PurchaseStatus status, Shipment shipment, BigDecimal total, Instant createdAt,
		@Schema(description = PurchaseRequest.VERSION) long version,
		List<String> actions, List<Line> lines, List<Event> events) {

	/** The shipment that carries the purchase. */
	record Shipment(Long id, String status) {
	}

	/** The stock and what is available are of the supplier. They are always null for the buyer. */
	record Line(Long id, Long productId, String name, String barcode, BigDecimal unitPrice, int requestedQuantity,
			Integer acceptedQuantity, Integer stock, Integer available) {

		/** The level is null for the buyer. */
		static Line of(PurchaseLine line, StockLevel level) {
			return new Line(line.id(), line.productId(), line.name(), line.barcode(), line.unitPrice(),
					line.requestedQuantity(), line.acceptedQuantity(),
					level == null ? null : level.stock(), level == null ? null : level.available());
		}

	}

	/** A step of the purchase or of its shipment. Each of the two has its own numbers, so an id can appear twice. */
	record Event(Long id, String type, String user, String reason, Instant createdAt) {

		static Event of(Step step, String user) {
			return new Event(step.id(), step.type(), user, step.reason(), step.createdAt());
		}

	}

}
