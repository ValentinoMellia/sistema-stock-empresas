package com.stockempresas.purchase;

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
@RequestMapping("/api/v1/purchases")
class PurchaseController {

	private final PurchaseSending purchases;

	private final PurchaseQueryService queries;

	PurchaseController(PurchaseSending purchases, PurchaseQueryService queries) {
		this.purchases = purchases;
		this.queries = queries;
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

}
