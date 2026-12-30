package com.stockempresas.purchase;

/** The supplier stopped it, and nothing is reserved until it is sent again. */
class OnHoldState extends PurchaseState {

	OnHoldState() {
		super(PurchaseAction.CANCEL, PurchaseAction.MODIFY);
	}

	@Override
	PurchaseStatus afterModify() {
		return PurchaseStatus.SENT;
	}

	@Override
	PurchaseStatus afterCancel() {
		return PurchaseStatus.CANCELLED;
	}

}
