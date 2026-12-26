package com.stockempresas.product;

import org.springframework.data.jpa.domain.Specification;

/** The conditions of the product list, one method each. */
final class ProductSpecifications {

	private ProductSpecifications() {
	}

	/** Always part of the search: it is what keeps the products of other companies out. */
	static Specification<Product> ofCompany(Long companyId) {
		return (product, query, builder) -> builder.equal(product.get("companyId"), companyId);
	}

}
