package com.stockempresas.shipment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

record ShipmentResponse(Long id, String destination, ShipmentStatus status, BigDecimal total, Instant createdAt,
		long version, List<Line> lines) {

	record Line(Long id, String name, String barcode, BigDecimal unitPrice, int sentQuantity) {
	}

	static ShipmentResponse of(Shipment shipment, String destination, List<ShipmentLine> lines) {
		return new ShipmentResponse(shipment.id(), destination, shipment.status(), totalOf(lines), shipment.createdAt(),
				shipment.version(), lines.stream()
					.map(line -> new Line(line.id(), line.name(), line.barcode(), line.unitPrice(), line.sentQuantity()))
					.toList());
	}

	/** Adds the lines that have a price. Null when none has: it is not the same as costing zero. */
	private static BigDecimal totalOf(List<ShipmentLine> lines) {
		return lines.stream()
			.filter(line -> Objects.nonNull(line.unitPrice()))
			.map(line -> line.unitPrice().multiply(BigDecimal.valueOf(line.sentQuantity())))
			.reduce(BigDecimal::add)
			.orElse(null);
	}

}
