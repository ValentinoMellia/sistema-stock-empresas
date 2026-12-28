package com.stockempresas.product;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.account.UserDirectory;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.IdempotencyKey;
import com.stockempresas.shared.InvalidFieldException;
import com.stockempresas.shared.PageQuery;

/** The only place that changes the stock of an existing product. Every change writes its movement. */
@Service
class StockService {

	private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "id");

	private final ProductRepository products;

	private final StockMovementRepository movements;

	private final UserDirectory people;

	private final EntityManager entities;

	private final Clock clock;

	StockService(ProductRepository products, StockMovementRepository movements, UserDirectory people,
			EntityManager entities, Clock clock) {
		this.products = products;
		this.movements = movements;
		this.people = people;
		this.entities = entities;
		this.clock = clock;
	}

	/** The key is searched before looking at the stock, because the first sale may have taken it all. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional
	StockMovement register(SignedInUser user, Long productId, IdempotencyKey key, RegisterMovementRequest request) {
		Product product = lock(user, productId);
		var repeated = findRepeated(user, key);
		if (repeated.isPresent()) {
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
		var movement = save(product, type, quantity, request.reason(), key, user);
		flush();
		return movement;
	}

	/**
	 * The order matters. The key goes first: a correction changes the version, so repeating it would
	 * look like a conflict. The stock goes before the version, to answer the number there is now.
	 */
	@PreAuthorize("hasRole('SUPERVISOR')")
	@Transactional
	StockMovement correct(SignedInUser user, Long productId, IdempotencyKey key, CorrectStockRequest request) {
		Product product = lock(user, productId);
		var repeated = findRepeated(user, key);
		if (repeated.isPresent()) {
			return repeated.get();
		}
		if (product.stock() != request.seenStock()) {
			throw new BusinessException(ErrorCode.STOCK_CHANGED, ErrorCode.STOCK_CHANGED.detail(),
					Map.of("currentStock", product.stock(), "currentVersion", product.version()));
		}
		if (product.version() != request.version()) {
			throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		}
		int difference = product.correctTo(request.newStock());
		var movement = save(product, MovementType.CORRECTION, difference, request.reason(), key, user);
		// The stock alone does not change the version (see Product), and an open edition has to fail.
		entities.lock(product, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
		flush();
		return movement;
	}

	/** It has only one order, so asking for another one is a mistake. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Page<MovementResponse> history(SignedInUser user, Long productId, PageQuery page) {
		if (page.sort() != null && !page.sort().isEmpty()) {
			throw new InvalidFieldException("sort", "Esta lista no se puede ordenar");
		}
		products.findByIdAndCompanyId(productId, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
		var rows = movements.findByProductIdAndCompanyId(productId, user.companyId(),
				PageRequest.of(page.page(), page.size(), NEWEST_FIRST));
		var names = people.namesOf(rows.map(StockMovement::userId).toSet());
		return rows.map(movement -> MovementResponse.of(movement, names.get(movement.userId())));
	}

	private Product lock(SignedInUser user, Long productId) {
		return products.findByIdAndCompanyIdForUpdate(productId, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
	}

	/** Goes after locking the product, so the second click sees the movement of the first one. */
	private Optional<StockMovement> findRepeated(SignedInUser user, IdempotencyKey key) {
		var repeated = movements.findByCompanyIdAndRequestKey(user.companyId(), key.value());
		repeated.ifPresent(movement -> key.requireSameContent(movement.requestHash()));
		return repeated;
	}

	private StockMovement save(Product product, MovementType type, int quantity, String reason, IdempotencyKey key,
			SignedInUser user) {
		// The database keeps microseconds: with more digits, a repeated key would get another date.
		return movements.save(new StockMovement(product, type, quantity, reason, key, user.id(),
				clock.instant().truncatedTo(ChronoUnit.MICROS)));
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
