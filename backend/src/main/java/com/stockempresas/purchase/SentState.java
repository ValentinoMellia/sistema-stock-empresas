package com.stockempresas.purchase;

/** The supplier has to answer. Nothing is reserved yet. */
class SentState extends PurchaseState {

	SentState() {
		super(PurchaseAction.ACCEPT, PurchaseAction.REJECT, PurchaseAction.ADJUST, PurchaseAction.CANCEL,
				PurchaseAction.MODIFY);
	}

	@Override
	PurchaseStatus afterAccept() {
		return PurchaseStatus.ACCEPTED;
	}

	@Override
	PurchaseStatus afterReject() {
		return PurchaseStatus.REJECTED;
	}

	@Override
	PurchaseStatus afterAdjust() {
		return PurchaseStatus.ADJUSTED;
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
