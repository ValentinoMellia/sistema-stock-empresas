package com.stockempresas.shipment;

import java.util.function.Supplier;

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
public class ShipmentDispatch {

	/** PostgreSQL named it, from UNIQUE (origin_id, request_key). */
	private static final String ONE_SHIPMENT_PER_KEY = "shipment_origin_id_request_key_key";

	private final ShipmentService shipments;

	ShipmentDispatch(ShipmentService shipments) {
		this.shipments = shipments;
	}

	ShipmentResponse dispatch(SignedInUser user, IdempotencyKey key, DispatchRequest request) {
		return once(user, key, () -> shipments.dispatch(user, key, request));
	}

	/** For any operation that saves a shipment with this key, in a transaction of its own. */
	public ShipmentResponse once(SignedInUser user, IdempotencyKey key, Supplier<ShipmentResponse> dispatch) {
		try {
			return dispatch.get();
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
