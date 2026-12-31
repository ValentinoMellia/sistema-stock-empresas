package com.stockempresas.purchase;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.IdempotencyKey;

/**
 * Sends a purchase and reads it again once it is saved. Of two equal requests at once the database saves
 * only one, and the other answers with that purchase. It is apart from PurchaseService and has no
 * transaction because a failed one cannot be used again: the second search needs its own.
 */
@Component
class PurchaseSending {

	/** PostgreSQL named it, from UNIQUE (buyer_id, request_key). */
	private static final String ONE_PURCHASE_PER_KEY = "purchase_buyer_id_request_key_key";

	private final PurchaseService purchases;

	private final PurchaseQueryService queries;

	PurchaseSending(PurchaseService purchases, PurchaseQueryService queries) {
		this.purchases = purchases;
		this.queries = queries;
	}

	PurchaseDetail send(SignedInUser user, IdempotencyKey key, PurchaseRequest request) {
		return queries.find(user, save(user, key, request));
	}

	private Long save(SignedInUser user, IdempotencyKey key, PurchaseRequest request) {
		try {
			return purchases.send(user, key, request);
		}
		catch (DataIntegrityViolationException ex) {
			if (ex.getCause() instanceof ConstraintViolationException broken
					&& ONE_PURCHASE_PER_KEY.equals(broken.getConstraintName())) {
				return purchases.repeated(user, key).orElseThrow(() -> ex);
			}
			throw ex;
		}
	}

}
