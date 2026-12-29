package com.stockempresas.purchase;

/** The supplier has to answer. Nothing is reserved yet. */
class SentState extends PurchaseState {

	SentState() {
		super(PurchaseAction.ACCEPT, PurchaseAction.REJECT);
	}

	@Override
	PurchaseStatus afterAccept() {
		return PurchaseStatus.ACCEPTED;
	}

	@Override
	PurchaseStatus afterReject() {
		return PurchaseStatus.REJECTED;
	}

}
