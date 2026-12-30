package com.stockempresas.purchase;

/**
 * What a company can do with a purchase. Which of the two does it never changes, whatever the status is. Some also
 * ask the company to sell to others today.
 */
enum PurchaseAction {

	ACCEPT("accept", PurchaseSide.SOLD, true), REJECT("reject", PurchaseSide.SOLD, true),
	ADJUST("adjust", PurchaseSide.SOLD, true), CONFIRM_ADJUSTMENT("confirm-adjustment", PurchaseSide.BOUGHT, false);

	private final String code;

	private final PurchaseSide side;

	private final boolean needsSelling;

	PurchaseAction(String code, PurchaseSide side, boolean needsSelling) {
		this.code = code;
		this.side = side;
		this.needsSelling = needsSelling;
	}

	/** The name that the screen knows. */
	String code() {
		return code;
	}

	PurchaseSide side() {
		return side;
	}

	boolean needsSelling() {
		return needsSelling;
	}

}
