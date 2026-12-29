package com.stockempresas.purchase;

/** Both companies agree, and the units wait for the dispatch. */
class AcceptedState extends PurchaseState {

	AcceptedState() {
		super(PurchaseAction.CANCEL);
	}

	@Override
	boolean reserves() {
		return true;
	}

	@Override
	PurchaseStatus afterCancel() {
		return PurchaseStatus.CANCELLED;
	}

}
