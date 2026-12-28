package com.stockempresas.account;

/** All that one company can know about another. */
public record CompanyResponse(Long id, String name, CompanyType type, boolean delivers, boolean sellsToCompanies) {

	static CompanyResponse of(Company company) {
		return new CompanyResponse(company.id(), company.name(), company.type(), company.delivers(),
				company.sellsToCompanies());
	}

}
