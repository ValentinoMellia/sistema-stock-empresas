package com.stockempresas.purchase;

/** Both companies agree, and the units wait for the dispatch. */
class AcceptedState extends PurchaseState {

	@Override
	boolean reserves() {
		return true;
	}

}
