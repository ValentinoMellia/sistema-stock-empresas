package com.stockempresas.purchase;

/** The supplier offered less, and what it offered is reserved while the buyer answers. */
class AdjustedState extends PurchaseState {

	@Override
	boolean reserves() {
		return true;
	}

}
