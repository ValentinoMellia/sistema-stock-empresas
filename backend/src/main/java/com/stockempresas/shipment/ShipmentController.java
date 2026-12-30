package com.stockempresas.shipment;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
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
@RequestMapping("/api/v1/shipments")
class ShipmentController {

	private final ShipmentDispatch shipments;

	private final ShipmentCounting counting;

	private final ShipmentQueryService queries;

	ShipmentController(ShipmentDispatch shipments, ShipmentCounting counting, ShipmentQueryService queries) {
		this.shipments = shipments;
		this.counting = counting;
		this.queries = queries;
	}

	@GetMapping
	PagedModel<ShipmentSummary> list(@AuthenticationPrincipal SignedInUser user, @Valid ShipmentFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(queries.list(user, filter, page));
	}

	@GetMapping("/{id}")
	ShipmentDetail find(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id) {
		return queries.find(user, id);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	ShipmentResponse dispatch(@AuthenticationPrincipal SignedInUser user,
			@RequestHeader(IdempotencyKey.HEADER) String key,
			@Validated(DispatchRequest.InOrder.class) @RequestBody DispatchRequest request) {
		return shipments.dispatch(user, request.key(key, user.id()), request);
	}

	@PostMapping("/{id}/count")
	ShipmentDetail count(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Validated(DispatchRequest.InOrder.class) @RequestBody CountRequest request) {
		return counting.count(user, id, request);
	}

}
