package com.stockempresas.purchase;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.CompanyService;
import com.stockempresas.account.SignedInUser;
import com.stockempresas.product.PurchaseProducts;
import com.stockempresas.product.PurchaseProducts.PublishedProduct;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.IdempotencyKey;
import com.stockempresas.shared.InvalidFieldException;

/** The transactions of the purchases. */
@Service
class PurchaseService {

	/** Waiting for a key, or for a product that a sale has locked, has no limit of its own. */
	private static final int MAX_SECONDS = 5;

	private final PurchaseRepository purchases;

	private final PurchaseLineRepository lines;

	private final PurchaseEventRepository events;

	private final PurchaseProducts products;

	private final CompanyService companies;

	private final Clock clock;

	PurchaseService(PurchaseRepository purchases, PurchaseLineRepository lines, PurchaseEventRepository events,
			PurchaseProducts products, CompanyService companies, Clock clock) {
		this.purchases = purchases;
		this.lines = lines;
		this.events = events;
		this.products = products;
		this.companies = companies;
		this.clock = clock;
	}

	/**
	 * Saves the purchase and returns its number. The key goes first, because the supplier, the products and
	 * the prices may have changed since the first time. No product is locked: nothing is reserved until
	 * the supplier accepts. The lines are saved by product, so two purchases never wait for each other in
	 * opposite order.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(timeout = MAX_SECONDS)
	Long send(SignedInUser user, IdempotencyKey key, PurchaseRequest request) {
		var repeated = findRepeated(user, key);
		if (repeated.isPresent()) {
			return repeated.get();
		}
		requireValid(user, request);
		var asked = request.linesByProduct();
		var published = findPublished(request.supplierId(), asked);
		requireSeenPrices(published, asked);
		// The database keeps microseconds.
		var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		var purchase = purchases.save(new Purchase(user.companyId(), request.supplierId(), key, now));
		// The database lets only one of two equal requests go on.
		purchases.flush();
		published.forEach(product -> lines.save(new PurchaseLine(purchase, product, asked.get(product.id()).quantity())));
		events.save(new PurchaseEvent(purchase.id(), PurchaseEventType.SENT, user.id(), now));
		return purchase.id();
	}

	/** The purchase that already has this key, for the request that lost the race to save it. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Optional<Long> repeated(SignedInUser user, IdempotencyKey key) {
		return findRepeated(user, key);
	}

	private Optional<Long> findRepeated(SignedInUser user, IdempotencyKey key) {
		return purchases.findByBuyerIdAndRequestKey(user.companyId(), key.value()).map(purchase -> {
			key.requireSameContent(purchase.requestHash());
			return purchase.id();
		});
	}

	private void requireValid(SignedInUser user, PurchaseRequest request) {
		if (request.repeatsAProduct()) {
			throw new InvalidFieldException("lines", "Cada producto puede estar una sola vez");
		}
		if (request.supplierId().equals(user.companyId())) {
			throw new InvalidFieldException("supplierId", "Tiene que ser otra empresa");
		}
		if (!companies.findVisible(request.supplierId()).sellsToCompanies()) {
			throw new InvalidFieldException("supplierId", "Esta empresa no vende a otras");
		}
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
