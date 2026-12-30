package com.stockempresas.account;

import java.util.Locale;

import org.springframework.data.jpa.domain.Specification;

/** The conditions of the list of the platform, one method each. Unlike CompanyRepository.search, it hides nobody. */
final class CompanySpecifications {

	private CompanySpecifications() {
	}

	static Specification<Company> matching(PlatformCompanyFilter filter) {
		return containing(filter.q()).and(suspended(filter.suspended()));
	}

	/**
	 * A part of the name, ignoring case, or the whole CUIT, with its hyphens or without them. locate has no wildcards,
	 * so "%" and "_" are searched as they are.
	 */
	private static Specification<Company> containing(String text) {
		if (text.isEmpty()) {
			return Specification.unrestricted();
		}
		return (company, query, builder) -> builder.or(
				builder.greaterThan(builder.locate(builder.lower(company.get("name")), text.toLowerCase(Locale.ROOT)), 0),
				builder.equal(company.get("cuit"), text.replace("-", "")));
	}

	private static Specification<Company> suspended(Boolean suspended) {
		if (suspended == null) {
			return Specification.unrestricted();
		}
		return (company, query, builder) -> suspended ? company.get("suspendedAt").isNotNull()
				: company.get("suspendedAt").isNull();
	}

}
