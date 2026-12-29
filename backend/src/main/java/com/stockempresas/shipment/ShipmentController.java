package com.stockempresas.shipment;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.IdempotencyKey;

@RestController
@RequestMapping("/api/v1/shipments")
class ShipmentController {

	private final ShipmentDispatch shipments;

	ShipmentController(ShipmentDispatch shipments) {
		this.shipments = shipments;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	ShipmentResponse dispatch(@AuthenticationPrincipal SignedInUser user,
			@RequestHeader(IdempotencyKey.HEADER) String key,
			@Validated(DispatchRequest.InOrder.class) @RequestBody DispatchRequest request) {
		return shipments.dispatch(user, request.key(key, user.id()), request);
	}

}
