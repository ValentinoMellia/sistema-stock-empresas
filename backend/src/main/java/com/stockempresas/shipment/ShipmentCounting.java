package com.stockempresas.shipment;

import java.util.Set;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

/**
 * Two shipments that create the same product at once: neither finds it, and the database saves only one. The
 * other is undone and starts again, and now it finds the product. As ShipmentDispatch, it is apart from
 * ShipmentService and has no transaction because each attempt needs its own.
 */
@Component
class ShipmentCounting {

	private static final int MAX_ATTEMPTS = 3;

	/** PostgreSQL named them, from UNIQUE (company_id, code) and UNIQUE (company_id, barcode). */
	private static final Set<String> ONE_PRODUCT_PER_CODE = Set.of("product_company_id_code_key",
			"product_company_id_barcode_key");

	private final ShipmentService shipments;

	private final ShipmentQueryService queries;

	ShipmentCounting(ShipmentService shipments, ShipmentQueryService queries) {
		this.shipments = shipments;
		this.queries = queries;
	}

	ShipmentDetail count(SignedInUser user, Long id, CountRequest request) {
		return repeating(user, id, () -> shipments.count(user, id, request));
	}

	ShipmentDetail acceptDifference(SignedInUser user, Long id, AcceptDifferenceRequest request) {
		return repeating(user, id, () -> shipments.acceptDifference(user, id, request));
	}

	/** Answers with the shipment read again, once everything is confirmed. */
	private ShipmentDetail repeating(SignedInUser user, Long id, Runnable operation) {
		for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
			try {
				operation.run();
				return queries.find(user, id);
			}
			catch (DataIntegrityViolationException ex) {
				if (!createdMeanwhile(ex)) {
					throw ex;
				}
			}
		}
		throw new BusinessException(ErrorCode.BUSY);
	}

	private boolean createdMeanwhile(DataIntegrityViolationException ex) {
		return ex.getCause() instanceof ConstraintViolationException broken && broken.getConstraintName() != null
				&& ONE_PRODUCT_PER_CODE.contains(broken.getConstraintName());
	}

}
