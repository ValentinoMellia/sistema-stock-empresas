package com.stockempresas.shipment;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.IdempotencyKey;

/**
 * The same shipment twice at once: neither request finds the key, and the database saves only one. The
 * other is undone and answers with the shipment of the first. It is apart from ShipmentService and has
 * no transaction because a failed one cannot be used again: the second search needs its own.
 */
@Component
class ShipmentDispatch {

	/** PostgreSQL named it, from UNIQUE (origin_id, request_key). */
	private static final String ONE_SHIPMENT_PER_KEY = "shipment_origin_id_request_key_key";

	private final ShipmentService shipments;

	ShipmentDispatch(ShipmentService shipments) {
		this.shipments = shipments;
	}

	ShipmentResponse dispatch(SignedInUser user, IdempotencyKey key, DispatchRequest request) {
		try {
			return shipments.dispatch(user, key, request);
		}
		catch (DataIntegrityViolationException ex) {
			if (ex.getCause() instanceof ConstraintViolationException broken
					&& ONE_SHIPMENT_PER_KEY.equals(broken.getConstraintName())) {
				return shipments.repeated(user, key).orElseThrow(() -> ex);
			}
			throw ex;
		}
	}

}
