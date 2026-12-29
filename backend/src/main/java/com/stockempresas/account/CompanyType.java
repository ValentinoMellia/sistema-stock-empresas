package com.stockempresas.account;

/** What a company does. Only a retailer starts without selling to other companies. */
public enum CompanyType {

	MANUFACTURER, DISTRIBUTOR, SUBDISTRIBUTOR, RETAILER;

	boolean startsSelling() {
		return this != RETAILER;
	}

}
