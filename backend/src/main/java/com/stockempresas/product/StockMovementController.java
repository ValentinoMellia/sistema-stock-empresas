package com.stockempresas.product;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.FixedOrder;
import com.stockempresas.shared.IdempotencyKey;
import com.stockempresas.shared.PageQuery;

/** The changes of stock made by a person. They ask for Idempotency-Key, so a second click does not move it twice. */
@Tag(name = "Stock", description = "Entradas, salidas, correcciones e historial de un producto.")
@RestController
@RequestMapping("/api/v1/products/{id}")
class StockMovementController {

	private final StockService stock;

	StockMovementController(StockService stock) {
		this.stock = stock;
	}

	/**
	 * The person is part of the key: whoever repeats it only gets a movement of their own, and
	 * that is why the name can come from the session.
	 */
	@Operation(summary = "Registrar una entrada o salida",
			description = "No puede salir más que lo disponible. El motivo es opcional. Errores propios: NOT_ENOUGH_STOCK (409), "
				+ "KEY_REUSED (422) y BUSY (503). Quién puede: operador, supervisor o administrador.")
	@PostMapping("/movements")
	@ResponseStatus(HttpStatus.CREATED)
	MovementResponse register(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@RequestHeader(IdempotencyKey.HEADER) String key, @Valid @RequestBody RegisterMovementRequest request) {
		var idempotencyKey = IdempotencyKey.of(key, "REGISTER_MOVEMENT", id, request.type(), request.quantity(),
				request.reason(), user.id());
		return MovementResponse.of(stock.register(user, id, idempotencyKey, request), user.name());
	}

	@Operation(summary = "Ver los movimientos",
			description = "Del más nuevo al más viejo: qué cambió, quién y cuándo. Quién puede: operador, "
				+ "supervisor o administrador.")
	@FixedOrder
	@GetMapping("/movements")
	PagedModel<MovementResponse> history(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid PageQuery page) {
		return new PagedModel<>(stock.history(user, id, page));
	}

	@Operation(summary = "Corregir el stock",
			description = "Deja el stock en un valor contado a mano, con su motivo. seenStock y version son los que se vieron en "
				+ "pantalla: si el stock cambió, STOCK_CHANGED; si cambió otra cosa del producto, VERSION_CONFLICT. "
				+ "Errores propios: además de esos dos, BELOW_RESERVED (409), KEY_REUSED (422) y BUSY (503). "
				+ "Quién puede: supervisor o administrador.")
	@PostMapping("/corrections")
	@ResponseStatus(HttpStatus.CREATED)
	MovementResponse correct(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@RequestHeader(IdempotencyKey.HEADER) String key, @Valid @RequestBody CorrectStockRequest request) {
		var idempotencyKey = IdempotencyKey.of(key, "CORRECT_STOCK", id, request.newStock(), request.seenStock(),
				request.reason(), request.version(), user.id());
		return MovementResponse.of(stock.correct(user, id, idempotencyKey, request), user.name());
	}

}
