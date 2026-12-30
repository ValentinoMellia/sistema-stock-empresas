package com.stockempresas.purchase;

/** The supplier offered less, and what it offered is reserved while the buyer answers. */
class AdjustedState extends PurchaseState {

	AdjustedState() {
		super(PurchaseAction.CONFIRM_ADJUSTMENT, PurchaseAction.CANCEL);
	}

	@Override
	boolean reserves() {
		return true;
	}

	@Override
	PurchaseStatus afterConfirmAdjustment() {
		return PurchaseStatus.ACCEPTED;
	}

	@Override
	PurchaseStatus afterCancel() {
		return PurchaseStatus.CANCELLED;
	}

}
