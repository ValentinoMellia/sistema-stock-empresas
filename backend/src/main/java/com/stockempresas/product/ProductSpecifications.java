package com.stockempresas.product;

import java.util.Locale;
import java.util.stream.Stream;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.jpa.domain.Specification;

/** The conditions of the product list and of the catalog, one method each. */
final class ProductSpecifications {

	private ProductSpecifications() {
	}

	/** The company is not one of the filters: it is always there. */
	static Specification<Product> matching(Long companyId, ProductFilter filter) {
		return ofCompany(companyId).and(containing(filter.q(), "name", "code"))
			.and(published(filter.published()))
			.and(withoutStock(filter.withoutStock()));
	}

	/** What the others see of a company. The internal code is not searched: it could be guessed. */
	static Specification<Product> offeredBy(Long companyId, String text) {
		return ofCompany(companyId).and(published(true)).and(containing(text, "name"));
	}

	private static Specification<Product> ofCompany(Long companyId) {
		return (product, query, builder) -> builder.equal(product.get("companyId"), companyId);
	}

	/** In any of the fields, ignoring case, or the whole barcode. */
	private static Specification<Product> containing(String text, String... fields) {
		if (text.isEmpty()) {
			return Specification.unrestricted();
		}
		// "%" and "_" typed by a person are searched as they are.
		String literal = text.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
		String pattern = "%" + literal + "%";
		return (product, query, builder) -> builder.or(Stream
			.concat(Stream.of(fields).map(field -> builder.like(builder.lower(product.get(field)), pattern, '\\')),
					Stream.of(builder.equal(product.get("barcode"), text)))
			.toArray(Predicate[]::new));
	}

	private static Specification<Product> published(Boolean published) {
		if (published == null) {
			return Specification.unrestricted();
		}
		return (product, query, builder) -> builder.equal(product.get("published"), published);
	}

	/** Without stock means nothing to sell: every unit is reserved, or there is none. */
	private static Specification<Product> withoutStock(Boolean withoutStock) {
		if (withoutStock == null) {
			return Specification.unrestricted();
		}
		return (product, query, builder) -> withoutStock
				? builder.equal(product.get("stock"), product.get("reserved"))
				: builder.greaterThan(product.<Integer>get("stock"), product.<Integer>get("reserved"));
	}

}
