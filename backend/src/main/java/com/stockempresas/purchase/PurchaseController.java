package com.stockempresas.purchase;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.IdempotencyKey;
import com.stockempresas.shared.PageQuery;
import com.stockempresas.shipment.ShipmentDispatch;
import com.stockempresas.shipment.ShipmentResponse;

@RestController
@RequestMapping("/api/v1/purchases")
class PurchaseController {

	private final PurchaseSending purchases;

	private final PurchaseService service;

	private final PurchaseQueryService queries;

	private final ShipmentDispatch shipments;

	PurchaseController(PurchaseSending purchases, PurchaseService service, PurchaseQueryService queries,
			ShipmentDispatch shipments) {
		this.purchases = purchases;
		this.service = service;
		this.queries = queries;
		this.shipments = shipments;
	}

	@GetMapping
	PagedModel<PurchaseSummary> list(@AuthenticationPrincipal SignedInUser user, @Valid PurchaseFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(queries.list(user, filter, page));
	}

	@GetMapping("/{id}")
	PurchaseDetail find(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id) {
		return queries.find(user, id);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	PurchaseDetail send(@AuthenticationPrincipal SignedInUser user, @RequestHeader(IdempotencyKey.HEADER) String key,
			@Validated(PurchaseRequest.InOrder.class) @RequestBody PurchaseRequest request) {
		return purchases.send(user, request.key(key, user.id()), request);
	}

	@PutMapping("/{id}/lines")
	PurchaseDetail modify(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Validated(PurchaseRequest.InOrder.class) @RequestBody ModifyRequest request) {
		service.modify(user, id, request);
		return queries.find(user, id);
	}

	/** Answers with the purchase read again, once everything is confirmed. The other answers do the same. */
	@PostMapping("/{id}/accept")
	PurchaseDetail accept(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody SeenVersionRequest request) {
		service.accept(user, id, request);
		return queries.find(user, id);
	}

	@PostMapping("/{id}/reject")
	PurchaseDetail reject(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody ReasonRequest request) {
		service.reject(user, id, request);
		return queries.find(user, id);
	}

	@PostMapping("/{id}/adjust")
	PurchaseDetail adjust(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Validated(PurchaseRequest.InOrder.class) @RequestBody AdjustRequest request) {
		service.adjust(user, id, request);
		return queries.find(user, id);
	}

	@PostMapping("/{id}/confirm-adjustment")
	PurchaseDetail confirmAdjustment(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody SeenVersionRequest request) {
		service.confirmAdjustment(user, id, request);
		return queries.find(user, id);
	}

	@PostMapping("/{id}/cancel")
	PurchaseDetail cancel(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody ReasonRequest request) {
		service.cancel(user, id, request);
		return queries.find(user, id);
	}

	@PostMapping("/{id}/hold")
	PurchaseDetail hold(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@Valid @RequestBody HoldRequest request) {
		service.hold(user, id, request);
		return queries.find(user, id);
	}

	/**
	 * Answers with the shipment, as a dispatch without a purchase. The version is not part of the key: a purchase
	 * leaves only once, whatever the screen was showing.
	 */
	@PostMapping("/{id}/dispatch")
	@ResponseStatus(HttpStatus.CREATED)
	ShipmentResponse dispatch(@AuthenticationPrincipal SignedInUser user, @PathVariable Long id,
			@RequestHeader(IdempotencyKey.HEADER) String key, @Valid @RequestBody SeenVersionRequest request) {
		var idempotencyKey = IdempotencyKey.of(key, "DISPATCH_PURCHASE", id, user.id());
		return shipments.once(user, idempotencyKey, () -> service.dispatch(user, id, idempotencyKey, request));
	}

}
