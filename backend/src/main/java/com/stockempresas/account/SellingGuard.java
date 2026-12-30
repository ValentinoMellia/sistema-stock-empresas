package com.stockempresas.account;

/**
 * What has to end before a company stops selling. "account" asks, and the module that knows the answer implements it:
 * "purchase" already depends on "account", so calling it from here would make a cycle.
 */
public interface SellingGuard {

	/** It is asked with the company locked, inside the transaction that would stop the sales. */
	boolean hasOpenSales(Long companyId);

}
