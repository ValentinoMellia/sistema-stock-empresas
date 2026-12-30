package com.stockempresas.purchase;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.CompanyDirectory;
import com.stockempresas.account.CompanyService;
import com.stockempresas.account.SignedInUser;
import com.stockempresas.product.DispatchItem;
import com.stockempresas.product.PurchaseProducts;
import com.stockempresas.product.PurchaseProducts.PublishedProduct;
import com.stockempresas.product.StockService;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.IdempotencyKey;
import com.stockempresas.shared.InvalidFieldException;
import com.stockempresas.shared.ReasonRequest;
import com.stockempresas.shipment.ReservedGoods;
import com.stockempresas.shipment.ShipmentResponse;
import com.stockempresas.shipment.ShipmentService;

/** The transactions of the purchases. What is reserved is changed only by StockService, inside the same transaction. */
@Service
class PurchaseService {

	/**
	 * Waiting for another request with the same key has no limit of its own, and the waits of an answer add up. A
	 * sale does not make a new purchase wait.
	 */
	private static final int MAX_SECONDS = 5;

	private final PurchaseRepository purchases;

	private final PurchaseLineRepository lines;

	private final PurchaseEventRepository events;

	private final PurchaseProducts products;

	private final StockService stock;

	private final ShipmentService shipments;

	private final CompanyService companies;

	private final CompanyDirectory directory;

	private final EntityManager entities;

	private final Clock clock;

	PurchaseService(PurchaseRepository purchases, PurchaseLineRepository lines, PurchaseEventRepository events,
			PurchaseProducts products, StockService stock, ShipmentService shipments, CompanyService companies,
			CompanyDirectory directory, EntityManager entities, Clock clock) {
		this.purchases = purchases;
		this.lines = lines;
		this.events = events;
		this.products = products;
		this.stock = stock;
		this.shipments = shipments;
		this.companies = companies;
		this.directory = directory;
		this.entities = entities;
		this.clock = clock;
	}

	/**
	 * Saves the purchase and returns its number. The key goes first, because the supplier, the products and
	 * the prices may have changed since the first time. No product is locked: nothing is reserved until
	 * the supplier accepts. The lines are saved by product.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	Long send(SignedInUser user, IdempotencyKey key, PurchaseRequest request) {
		var repeated = findRepeated(user, key);
		if (repeated.isPresent()) {
			return repeated.get();
		}
		var asked = PurchaseRequest.byProduct(request.lines());
		requireSupplier(user, request.supplierId());
		var published = findOnSale(request.supplierId(), asked);
		// The database keeps microseconds.
		var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		var purchase = purchases.save(new Purchase(user.companyId(), request.supplierId(), key, now));
		// The database lets only one of two equal requests go on.
		purchases.flush();
		saveLines(purchase, published, asked);
		events.save(new PurchaseEvent(purchase.id(), PurchaseEventType.SENT, user.id(), now));
		return purchase.id();
	}

	/** The purchase that already has this key, for the request that lost the race to save it. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Optional<Long> repeated(SignedInUser user, IdempotencyKey key) {
		return findRepeated(user, key);
	}

	/**
	 * The buyer changes what it asked for and sends it again, with the prices, the names and the barcodes of today. The
	 * key keeps what was sent the first time. Nothing was reserved, so the stock is not touched.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	void modify(SignedInUser user, Long id, ModifyRequest request) {
		var purchase = lockFor(PurchaseAction.MODIFY, user, id, request.version());
		var asked = PurchaseRequest.byProduct(request.lines());
		var published = findOnSale(purchase.supplierId(), asked);
		// The database does not take a product twice in a purchase, not even for a moment.
		lines.deleteByPurchaseId(purchase.id());
		saveLines(purchase, published, asked);
		var next = purchase.status().state().afterModify();
		if (next == purchase.status()) {
			// The lines alone do not change the version, and an answer to the old ones has to fail.
			entities.lock(purchase, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
		}
		move(user, purchase, next);
		events.save(new PurchaseEvent(purchase.id(), PurchaseEventType.MODIFIED, user.id(), clock.instant()));
	}

	/**
	 * The supplier takes the purchase as it is. The price, the publication and the barcode of today do not matter:
	 * the price was fixed when it was sent.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	void accept(SignedInUser user, Long id, SeenVersionRequest request) {
		var purchase = lockFor(PurchaseAction.ACCEPT, user, id, request.version());
		lines.findByPurchaseIdOrderById(purchase.id()).forEach(line -> line.accept(line.requestedQuantity()));
		move(user, purchase, purchase.status().state().afterAccept());
		events.save(new PurchaseEvent(purchase.id(), PurchaseEventType.ACCEPTED, user.id(), clock.instant()));
	}

	/** The supplier does not take the purchase, and says why. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	void reject(SignedInUser user, Long id, ReasonRequest request) {
		var purchase = lockFor(PurchaseAction.REJECT, user, id, request.version());
		move(user, purchase, purchase.status().state().afterReject());
		events.save(new PurchaseEvent(purchase.id(), PurchaseEventType.REJECTED, user.id(), request.reason(),
				clock.instant()));
	}

	/**
	 * The supplier offers less than what was asked. It is reserved now, so nobody sells it while the buyer answers.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	void adjust(SignedInUser user, Long id, AdjustRequest request) {
		var purchase = lockFor(PurchaseAction.ADJUST, user, id, request.version());
		var asked = lines.findByPurchaseIdOrderById(purchase.id());
		var offer = request.offerFor(asked);
		asked.forEach(line -> line.accept(offer.get(line.productId())));
		move(user, purchase, purchase.status().state().afterAdjust());
		events.save(new PurchaseEvent(purchase.id(), PurchaseEventType.ADJUSTED, user.id(), clock.instant()));
	}

	/** The buyer agrees with what was offered, which is reserved since then. It does not have to sell to others. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	void confirmAdjustment(SignedInUser user, Long id, SeenVersionRequest request) {
		var purchase = lockFor(PurchaseAction.CONFIRM_ADJUSTMENT, user, id, request.version());
		move(user, purchase, purchase.status().state().afterConfirmAdjustment());
		events.save(new PurchaseEvent(purchase.id(), PurchaseEventType.ADJUSTMENT_CONFIRMED, user.id(), clock.instant()));
	}

	/**
	 * One of the two companies calls the purchase off before it leaves, and says why. Neither of them has to sell to
	 * others.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	void cancel(SignedInUser user, Long id, ReasonRequest request) {
		var purchase = lockFor(PurchaseAction.CANCEL, user, id, request.version());
		move(user, purchase, purchase.status().state().afterCancel());
		events.save(new PurchaseEvent(purchase.id(), PurchaseEventType.CANCELLED, user.id(), request.reason(),
				clock.instant()));
	}

	/**
	 * The supplier stops what it accepted, for the buyer to correct it. The units are given back with what was accepted,
	 * so that is forgotten only after: the purchase has to be accepted again.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	void hold(SignedInUser user, Long id, HoldRequest request) {
		var purchase = lockFor(PurchaseAction.HOLD, user, id, request.version());
		move(user, purchase, purchase.status().state().afterHold());
		lines.findByPurchaseIdOrderById(purchase.id()).forEach(PurchaseLine::forgetAnswer);
		events.save(new PurchaseEvent(purchase.id(), PurchaseEventType.PUT_ON_HOLD, user.id(), request.reason(),
				clock.instant()));
	}

	/**
	 * The supplier sends what it accepted, without loading anything again: the shipment, the stock and the purchase
	 * change together. The key goes before the version, because the first time changed it: repeating the request would
	 * look like a conflict. Who cannot send does not get to the key.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	ShipmentResponse dispatch(SignedInUser user, Long id, IdempotencyKey key, SeenVersionRequest request) {
		var purchase = lockAllowed(PurchaseAction.DISPATCH, user, id);
		var repeated = shipments.repeated(user, key);
		if (repeated.isPresent()) {
			return repeated.get();
		}
		requireReady(PurchaseAction.DISPATCH, user, purchase, request.version());
		var goods = acceptedLines(purchase)
			.map(line -> new ReservedGoods.Line(line.productId(), line.acceptedQuantity(), line.unitPrice()))
			.toList();
		var shipment = shipments.dispatchReserved(user, key, new ReservedGoods(purchase.id(), purchase.buyerId(), goods));
		purchase.dispatch();
		events.save(new PurchaseEvent(purchase.id(), PurchaseEventType.DISPATCHED, user.id(), clock.instant()));
		return shipment;
	}

	/**
	 * Every change of status goes through here, so what is reserved always follows it: the units are kept apart when
	 * the purchase starts to need them and given back when it stops, only once each. What was accepted must be in the
	 * lines already. The dispatch is the exception, and Purchase refuses it here: its units leave with the shipment.
	 */
	private void move(SignedInUser user, Purchase purchase, PurchaseStatus next) {
		boolean reserved = purchase.status().state().reserves();
		boolean reserves = next.state().reserves();
		if (reserves && !reserved) {
			stock.reserve(user, acceptedItems(purchase));
		}
		else if (reserved && !reserves) {
			stock.release(purchase.supplierId(), acceptedItems(purchase));
		}
		purchase.moveTo(next);
	}

	private List<DispatchItem> acceptedItems(Purchase purchase) {
		return acceptedLines(purchase).map(line -> new DispatchItem(line.productId(), line.acceptedQuantity())).toList();
	}

	/** A line where nothing was accepted has nothing reserved, and nothing to send. */
	private Stream<PurchaseLine> acceptedLines(Purchase purchase) {
		return lines.findByPurchaseIdOrderById(purchase.id()).stream().filter(line -> line.acceptedQuantity() > 0);
	}

	/** The purchase, once nobody else is changing it and this person can do the action now. */
	private Purchase lockFor(PurchaseAction action, SignedInUser user, Long id, long seenVersion) {
		var purchase = lockAllowed(action, user, id);
		requireReady(action, user, purchase, seenVersion);
		return purchase;
	}

	/**
	 * The purchase, once nobody else is changing it, if the action belongs to this person. Who is not part of it
	 * learns nothing. The products are locked later, always after the purchase.
	 */
	private Purchase lockAllowed(PurchaseAction action, SignedInUser user, Long id) {
		var purchase = purchases.findVisibleForUpdate(id, user.companyId())
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
		if (!action.isFor(purchase.sideOf(user.companyId()))) {
			throw new BusinessException(ErrorCode.NOT_ALLOWED);
		}
		if (action.needsSelling()) {
			user.requireSelling();
		}
		return purchase;
	}

	/** Goes after lockAllowed: only who can do the action learns that the other company is suspended. */
	private void requireReady(PurchaseAction action, SignedInUser user, Purchase purchase, long seenVersion) {
		Long other = purchase.otherCompany(user.companyId());
		if (directory.summariesOf(List.of(other)).get(other).suspended()) {
			throw new BusinessException(ErrorCode.OTHER_COMPANY_SUSPENDED);
		}
		if (purchase.version() != seenVersion) {
			throw new BusinessException(ErrorCode.VERSION_CONFLICT);
		}
		purchase.status().state().require(action);
	}

	private Optional<Long> findRepeated(SignedInUser user, IdempotencyKey key) {
		return purchases.findByBuyerIdAndRequestKey(user.companyId(), key.value()).map(purchase -> {
			key.requireSameContent(purchase.requestHash());
			return purchase.id();
		});
	}

	private void requireSupplier(SignedInUser user, Long supplierId) {
		if (supplierId.equals(user.companyId())) {
			throw new InvalidFieldException("supplierId", "Tiene que ser otra empresa");
		}
		// Until this purchase is saved, the supplier cannot stop selling. After that, the purchase does not let it.
		if (!companies.lockVisible(supplierId).sellsToCompanies()) {
			throw new InvalidFieldException("supplierId", "Esta empresa no vende a otras");
		}
	}

	/** What was asked, as it is sold today and at the prices that the person saw. */
	private List<PublishedProduct> findOnSale(Long supplierId, Map<Long, PurchaseRequest.Line> asked) {
		var published = findPublished(supplierId, asked);
		requireSeenPrices(published, asked);
		return published;
	}

	private void saveLines(Purchase purchase, List<PublishedProduct> published, Map<Long, PurchaseRequest.Line> asked) {
		published.forEach(product -> lines.save(new PurchaseLine(purchase, product, asked.get(product.id()).quantity())));
	}

	/** A product of another company is answered as a missing one: its existence is not told. */
	private List<PublishedProduct> findPublished(Long supplierId, Map<Long, PurchaseRequest.Line> asked) {
		var published = products.publishedBy(supplierId, asked.keySet());
		if (published.size() < asked.size()) {
			var found = published.stream().map(PublishedProduct::id).toList();
			var missing = asked.keySet().stream().filter(id -> !found.contains(id)).sorted().toList();
			throw new BusinessException(ErrorCode.PRODUCT_UNAVAILABLE, ErrorCode.PRODUCT_UNAVAILABLE.detail(),
					Map.of("productIds", missing));
		}
		return published;
	}

	/** Names every price that changed, so the screen can show them all at once. */
	private void requireSeenPrices(List<PublishedProduct> published, Map<Long, PurchaseRequest.Line> asked) {
		var changed = published.stream()
			.map(product -> new PriceChange(product.id(), asked.get(product.id()).seenPrice(), product.price()))
			// Not equals: for it, 1500 and 1500.00 are different.
			.filter(price -> price.seenPrice().compareTo(price.currentPrice()) != 0)
			.toList();
		if (!changed.isEmpty()) {
			throw new BusinessException(ErrorCode.PRICE_CHANGED, ErrorCode.PRICE_CHANGED.detail(),
					Map.of("prices", changed));
		}
	}

}
