package com.stockempresas.purchase;

import org.springframework.stereotype.Component;

import com.stockempresas.account.SellingGuard;

/** Tells "account" if a company still has purchases to answer or to send. What it buys does not matter. */
@Component
class OpenSales implements SellingGuard {

	private final PurchaseRepository purchases;

	OpenSales(PurchaseRepository purchases) {
		this.purchases = purchases;
	}

	@Override
	public boolean hasOpenSales(Long companyId) {
		return purchases.existsBySupplierIdAndStatusIn(companyId, PurchaseStatus.open());
	}

}
