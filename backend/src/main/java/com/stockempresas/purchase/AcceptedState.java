package com.stockempresas.purchase;

/** Both companies agree, and the units wait for the dispatch. */
class AcceptedState extends PurchaseState {

	AcceptedState() {
		super(PurchaseAction.CANCEL, PurchaseAction.DISPATCH, PurchaseAction.HOLD);
	}

	@Override
	boolean reserves() {
		return true;
	}

	@Override
	PurchaseStatus afterCancel() {
		return PurchaseStatus.CANCELLED;
	}

	@Override
	PurchaseStatus afterDispatch() {
		return PurchaseStatus.DISPATCHED;
	}

	@Override
	PurchaseStatus afterHold() {
		return PurchaseStatus.ON_HOLD;
	}

}
