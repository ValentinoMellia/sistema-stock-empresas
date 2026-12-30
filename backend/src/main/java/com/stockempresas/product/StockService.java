package com.stockempresas.product;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.ObjIntConsumer;
import java.util.stream.Collectors;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.SignedInUser;
import com.stockempresas.account.UserDirectory;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.IdempotencyKey;
import com.stockempresas.shared.InvalidFieldException;
import com.stockempresas.shared.PageQuery;

/**
 * The only place that changes the stock of an existing product, and what is reserved of it. Every change of the
 * stock writes its movement.
 */
@Service
public class StockService {

	private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "id");

	private final ProductRepository products;

	private final StockMovementRepository movements;

	private final ProductMatcher matcher;

	private final UserDirectory people;

	private final EntityManager entities;

	private final Clock clock;

	StockService(ProductRepository products, StockMovementRepository movements, ProductMatcher matcher,
			UserDirectory people, EntityManager entities, Clock clock) {
		this.products = products;
		this.movements = movements;
		this.matcher = matcher;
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

	/**
	 * Takes out what a shipment sends, all or nothing, and returns the products by id. It joins the
	 * transaction of the shipment and never opens its own: alone, it would discount without a shipment.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(propagation = Propagation.MANDATORY)
	public List<DispatchedItem> dispatch(SignedInUser user, Long shipmentId, List<DispatchItem> items) {
		var quantities = items.stream().collect(Collectors.toMap(DispatchItem::productId, DispatchItem::quantity));
		var locked = products.findAllByIdAndCompanyIdForUpdate(quantities.keySet(), user.companyId());
		if (locked.size() < quantities.size()) {
			throw new BusinessException(ErrorCode.NOT_FOUND);
		}
		requireBarcode(locked);
		requireStock(locked, quantities);
		return takeOut(user, shipmentId, locked, quantities, Product::sell);
	}

	/**
	 * The same for an accepted purchase, whose units are already kept apart: they leave the stock and what is
	 * reserved together. They are not released first, so nobody can take them in between.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(propagation = Propagation.MANDATORY)
	public List<DispatchedItem> dispatchReserved(SignedInUser user, Long shipmentId, List<DispatchItem> items) {
		var quantities = items.stream().collect(Collectors.toMap(DispatchItem::productId, DispatchItem::quantity));
		var locked = products.findAllByIdAndCompanyIdForUpdate(quantities.keySet(), user.companyId());
		// The database does not let it happen. If it did, the purchase would leave without all its products.
		if (locked.size() < quantities.size()) {
			throw new IllegalStateException("A product to send is missing");
		}
		requireBarcode(locked);
		return takeOut(user, shipmentId, locked, quantities, Product::sellReserved);
	}

	/** Discounts each product, already locked and checked, and writes its movement. */
	private List<DispatchedItem> takeOut(SignedInUser user, Long shipmentId, List<Product> locked,
			Map<Long, Integer> quantities, ObjIntConsumer<Product> discount) {
		var dispatched = locked.stream().map(product -> {
			int quantity = quantities.get(product.id());
			discount.accept(product, quantity);
			movements.save(StockMovement.ofShipment(shipmentId, product, MovementType.SHIPMENT_DISPATCHED, -quantity,
					user.id(), now()));
			return new DispatchedItem(product.id(), product.name(), product.barcode(), product.price(), quantity);
		}).toList();
		movements.flush();
		return dispatched;
	}

	/**
	 * Keeps apart what the own company accepted to sell, all or nothing. The units do not leave, so the stock is the
	 * same and there is no movement. As dispatch, it never opens its own transaction: alone, it would reserve for no
	 * purchase.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(propagation = Propagation.MANDATORY)
	public void reserve(SignedInUser user, List<DispatchItem> items) {
		var quantities = items.stream().collect(Collectors.toMap(DispatchItem::productId, DispatchItem::quantity));
		var locked = products.findAllByIdAndCompanyIdForUpdate(quantities.keySet(), user.companyId());
		// The database does not let it happen. If it did, the purchase would be accepted without its units.
		if (locked.size() < quantities.size()) {
			throw new IllegalStateException("A product to reserve is missing");
		}
		requireStock(locked, quantities);
		locked.forEach(product -> product.reserve(quantities.get(product.id())));
	}

	/**
	 * Gives back what reserve kept apart, for a purchase that will not leave: again without a movement, because the
	 * stock is the same. The company that has the units is the one that sells, and the person may be of the one that
	 * buys, so it comes apart. As dispatch, it never opens its own transaction.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(propagation = Propagation.MANDATORY)
	public void release(Long supplierId, List<DispatchItem> items) {
		var quantities = items.stream().collect(Collectors.toMap(DispatchItem::productId, DispatchItem::quantity));
		var locked = products.findAllByIdAndCompanyIdForUpdate(quantities.keySet(), supplierId);
		// The database does not let it happen. If it did, those units would stay reserved for nobody.
		if (locked.size() < quantities.size()) {
			throw new IllegalStateException("A product to release is missing");
		}
		locked.forEach(product -> product.release(quantities.get(product.id())));
	}

	/**
	 * Puts what a shipment brought in the stock of its receiver, and returns the id of the product where each line
	 * entered, by the id of the line. The receiver comes apart because the person may be of the company that sent.
	 * As dispatch, it never opens its own transaction.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(propagation = Propagation.MANDATORY)
	public Map<Long, Long> receive(SignedInUser user, Long receiverId, Long shipmentId, List<ReceivedItem> items) {
		var matched = matcher.match(receiverId, items);
		for (var item : items) {
			enter(user, matched.get(item.lineId()), item.quantity(), MovementType.SHIPMENT_RECEIVED, shipmentId);
		}
		movements.flush();
		return matched.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().id()));
	}

	/**
	 * Puts back the units of a shipment that its receiver did not take. The company that gets them is the one that
	 * sent, not the one of the person, so it comes apart. A product takes them back even if today it could not be
	 * sent. As dispatch, it never opens its own transaction.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(propagation = Propagation.MANDATORY)
	public void giveBack(SignedInUser user, Long senderId, Long shipmentId, List<DispatchItem> items) {
		var quantities = items.stream().collect(Collectors.toMap(DispatchItem::productId, DispatchItem::quantity));
		var locked = products.findAllByIdAndCompanyIdForUpdate(quantities.keySet(), senderId);
		// The database does not let it happen. If it did, those units would be lost without an error.
		if (locked.size() < quantities.size()) {
			throw new IllegalStateException("A product of shipment " + shipmentId + " is missing");
		}
		for (var product : locked) {
			enter(user, product, quantities.get(product.id()), MovementType.SHIPMENT_RETURNED, shipmentId);
		}
		movements.flush();
	}

	/**
	 * Splits a shipment between its two companies: what arrived enters in the receiver and the rest goes back to
	 * the sender. All the products are locked first, together, so receive and giveBack usually ask again for rows that
	 * are already taken. The exception is a product that gets one of the barcodes in between: receive finds it and locks
	 * it out of order. If that ends in a deadlock, nothing is saved and the answer is BUSY. Returns the same as receive.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(propagation = Propagation.MANDATORY)
	public Map<Long, Long> split(SignedInUser user, Long senderId, Long receiverId, Long shipmentId,
			List<ReceivedItem> arrived, List<DispatchItem> missing) {
		products.findAllOfBothForUpdate(senderId, missing.stream().map(DispatchItem::productId).toList(), receiverId,
				arrived.stream().map(ReceivedItem::barcode).filter(Objects::nonNull).toList());
		var entered = receive(user, receiverId, shipmentId, arrived);
		giveBack(user, senderId, shipmentId, missing);
		return entered;
	}

	/** The stock of the other company is private: if the units do not fit there, the answer does not say why. */
	private void enter(SignedInUser user, Product product, int quantity, MovementType type, Long shipmentId) {
		if (!product.companyId().equals(user.companyId()) && !product.canReceive(quantity)) {
			throw new BusinessException(ErrorCode.OTHER_COMPANY_LIMIT);
		}
		product.receive(quantity);
		movements.save(StockMovement.ofShipment(shipmentId, product, type, quantity, user.id(), now()));
	}

	/** The kiosk matches what it receives by barcode: without one, each shipment would create another product. */
	private void requireBarcode(List<Product> locked) {
		var missing = locked.stream().filter(product -> product.barcode() == null).map(Product::id).toList();
		if (!missing.isEmpty()) {
			throw new BusinessException(ErrorCode.BARCODE_REQUIRED, ErrorCode.BARCODE_REQUIRED.detail(),
					Map.of("productIds", missing));
		}
	}

	/** Looks at every product before failing, so the screen can show all that is missing at once. */
	private void requireStock(List<Product> locked, Map<Long, Integer> quantities) {
		var missing = locked.stream()
			.filter(product -> quantities.get(product.id()) > product.available())
			.map(product -> StockShortage.Line.of(product, quantities.get(product.id())))
			.toList();
		if (!missing.isEmpty()) {
			throw new BusinessException(ErrorCode.NOT_ENOUGH_STOCK, ErrorCode.NOT_ENOUGH_STOCK.detail(),
					new StockShortage(missing));
		}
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
		return movements.save(new StockMovement(product, type, quantity, reason, key, user.id(), now()));
	}

	/** The database keeps microseconds: with more digits, a repeated key would get another date. */
	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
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
