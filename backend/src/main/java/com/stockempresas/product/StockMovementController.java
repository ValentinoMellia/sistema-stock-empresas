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

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.IdempotencyKey;
import com.stockempresas.shared.PageQuery;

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
	@PostMapping("/movements")
	@ResponseStatus(HttpStatus.CREATED)
	MovementResponse register(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@RequestHeader(IdempotencyKey.HEADER) String key, @Valid @RequestBody RegisterMovementRequest request) {
		var idempotencyKey = IdempotencyKey.of(key, "REGISTER_MOVEMENT", id, request.type(), request.quantity(),
				request.reason(), user.id());
		return MovementResponse.of(stock.register(user, id, idempotencyKey, request), user.name());
	}

	@GetMapping("/movements")
	PagedModel<MovementResponse> history(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid PageQuery page) {
		return new PagedModel<>(stock.history(user, id, page));
	}

	@PostMapping("/corrections")
	@ResponseStatus(HttpStatus.CREATED)
	MovementResponse correct(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@RequestHeader(IdempotencyKey.HEADER) String key, @Valid @RequestBody CorrectStockRequest request) {
		var idempotencyKey = IdempotencyKey.of(key, "CORRECT_STOCK", id, request.newStock(), request.seenStock(),
				request.reason(), request.version(), user.id());
		return MovementResponse.of(stock.correct(user, id, idempotencyKey, request), user.name());
	}

}
