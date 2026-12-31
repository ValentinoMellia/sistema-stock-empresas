package com.stockempresas.product;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

import com.stockempresas.account.UserDirectory.Author;

record MovementResponse(Long id, MovementType type, int quantity, int resultingStock, String reason,
		@Schema(description = "Quién lo hizo, si es de mi empresa.") String user,
		@Schema(description = "La empresa que lo hizo, si fue la otra.") String otherCompany, Instant createdAt) {

	static MovementResponse of(StockMovement movement, Author author) {
		return new MovementResponse(movement.id(), movement.type(), movement.quantity(), movement.resultingStock(),
				movement.reason(), author.user(), author.otherCompany(), movement.createdAt());
	}

	/** What the person who asks has just done. */
	static MovementResponse of(StockMovement movement, String user) {
		return of(movement, new Author(user, null));
	}

}
