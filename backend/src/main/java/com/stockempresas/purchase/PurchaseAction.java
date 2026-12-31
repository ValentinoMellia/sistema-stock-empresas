package com.stockempresas.purchase;

import java.util.Set;

/**
 * What a company can do with a purchase. Who does it, one of the two or both, never changes, whatever the status
 * is. Some also ask the company to sell to others today.
 */
enum PurchaseAction {

	ACCEPT("accept", true, PurchaseSide.SOLD), REJECT("reject", true, PurchaseSide.SOLD),
	ADJUST("adjust", true, PurchaseSide.SOLD), CONFIRM_ADJUSTMENT("confirm-adjustment", false, PurchaseSide.BOUGHT),
	CANCEL("cancel", false, PurchaseSide.BOUGHT, PurchaseSide.SOLD), DISPATCH("dispatch", true, PurchaseSide.SOLD),
	HOLD("hold", true, PurchaseSide.SOLD), MODIFY("lines", false, PurchaseSide.BOUGHT);

	private final String code;

	private final boolean needsSelling;

	private final Set<PurchaseSide> sides;

	PurchaseAction(String code, boolean needsSelling, PurchaseSide... sides) {
		this.code = code;
		this.needsSelling = needsSelling;
		this.sides = Set.of(sides);
	}

	/** The name that the screen knows. */
	String code() {
		return code;
	}

	boolean isFor(PurchaseSide side) {
		return sides.contains(side);
	}

	boolean needsSelling() {
		return needsSelling;
	}

}
