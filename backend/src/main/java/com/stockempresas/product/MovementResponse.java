package com.stockempresas.product;

import java.time.Instant;

record MovementResponse(Long id, MovementType type, int quantity, int resultingStock, String reason, String user,
		Instant createdAt) {

	static MovementResponse of(StockMovement movement, String user) {
		return new MovementResponse(movement.id(), movement.type(), movement.quantity(), movement.resultingStock(),
				movement.reason(), user, movement.createdAt());
	}

}
