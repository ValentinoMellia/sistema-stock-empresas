package com.stockempresas.product;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.IdempotencyKey;

/** The only place that changes the stock of an existing product. Every change writes its movement. */
@Service
class StockService {

	private final ProductRepository products;

	private final StockMovementRepository movements;

	private final Clock clock;

	StockService(ProductRepository products, StockMovementRepository movements, Clock clock) {
		this.products = products;
		this.movements = movements;
		this.clock = clock;
	}

	/**
	 * The key is searched after locking the product, so the second click sees the movement of the
	 * first one. And before looking at the stock, because the first sale may have taken it all.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	StockMovement register(SignedInUser user, Long productId, IdempotencyKey key, RegisterMovementRequest request) {
		Product product = products.findByIdAndCompanyIdForUpdate(productId, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
		var repeated = movements.findByCompanyIdAndRequestKey(user.companyId(), key.value());
		if (repeated.isPresent()) {
			key.requireSameContent(repeated.get().requestHash());
			return repeated.get();
		}
		MovementType type = request.movementType();
		int quantity = request.quantity();
		if (type == MovementType.OUTBOUND) {
			product.sell(quantity);
			quantity = -quantity;
		}
		else {
			product.receive(quantity);
		}
		// The database keeps microseconds: with more digits, a repeated key would get another date.
		var movement = movements.save(new StockMovement(product, type, quantity, request.reason(), key, user.id(),
				clock.instant().truncatedTo(ChronoUnit.MICROS)));
		flush();
		return movement;
	}

	/**
	 * The same key at once in two products: each one locks its own and does not see the other, so
	 * the unique index stops the second. With another product the content is always different.
	 */
	private void flush() {
		try {
			movements.flush();
		}
		catch (DataIntegrityViolationException ex) {
			if (ex.getCause() instanceof ConstraintViolationException broken
					&& "stock_movement_key".equals(broken.getConstraintName())) {
				throw new BusinessException(ErrorCode.KEY_REUSED);
			}
			throw ex;
		}
	}

}
