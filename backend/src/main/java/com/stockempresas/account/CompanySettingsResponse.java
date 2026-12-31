package com.stockempresas.account;

record CompanySettingsResponse(CompanyType type, boolean sellsToCompanies, boolean delivers) {

	static CompanySettingsResponse of(Company company) {
		return new CompanySettingsResponse(company.type(), company.sellsToCompanies(), company.delivers());
	}

}
