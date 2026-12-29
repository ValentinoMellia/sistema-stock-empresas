package com.stockempresas.purchase;

/** The supplier stopped it, and nothing is reserved until it is sent again. */
class OnHoldState extends PurchaseState {

	OnHoldState() {
		super(PurchaseAction.CANCEL);
	}

	@Override
	PurchaseStatus afterCancel() {
		return PurchaseStatus.CANCELLED;
	}

}
