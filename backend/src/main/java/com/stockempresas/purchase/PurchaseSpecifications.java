package com.stockempresas.purchase;

import java.util.List;
import java.util.regex.Pattern;

import org.springframework.data.jpa.domain.Specification;

/** The conditions of the purchase list, one method each. */
final class PurchaseSpecifications {

	/** Up to 18 digits: a longer number does not fit in an id. */
	private static final Pattern NUMBER = Pattern.compile("\\d{1,18}");

	private PurchaseSpecifications() {
	}

	/**
	 * The company is not one of the filters: it is always there. The ids are those of the companies
	 * whose name has the searched text.
	 */
	static Specification<Purchase> matching(Long companyId, PurchaseFilter filter, List<Long> named) {
		return ofCompany(companyId).and(onSide(companyId, filter.side()))
			.and(withStatus(filter.status()))
			.and(found(companyId, filter.q(), named));
	}

	/** Bought or sold by the company. */
	private static Specification<Purchase> ofCompany(Long companyId) {
		return (purchase, query, builder) -> builder.or(builder.equal(purchase.get("buyerId"), companyId),
				builder.equal(purchase.get("supplierId"), companyId));
	}

	private static Specification<Purchase> onSide(Long companyId, PurchaseSide side) {
		if (side == null) {
			return Specification.unrestricted();
		}
		String column = side == PurchaseSide.BOUGHT ? "buyerId" : "supplierId";
		return (purchase, query, builder) -> builder.equal(purchase.get(column), companyId);
	}

	private static Specification<Purchase> withStatus(PurchaseStatus status) {
		if (status == null) {
			return Specification.unrestricted();
		}
		return (purchase, query, builder) -> builder.equal(purchase.get("status"), status);
	}

	/** By the name of the other company, never of the own one, or by the exact number of the purchase. */
	private static Specification<Purchase> found(Long companyId, String text, List<Long> named) {
		if (text.isEmpty()) {
			return Specification.unrestricted();
		}
		return (purchase, query, builder) -> {
			var boughtFromThem = builder.and(builder.equal(purchase.get("buyerId"), companyId),
					purchase.get("supplierId").in(named));
			var soldToThem = builder.and(builder.equal(purchase.get("supplierId"), companyId),
					purchase.get("buyerId").in(named));
			var byName = builder.or(boughtFromThem, soldToThem);
			return NUMBER.matcher(text).matches()
					? builder.or(byName, builder.equal(purchase.get("id"), Long.parseLong(text)))
					: byName;
		};
	}

}
