package com.stockempresas.shipment;

/** What a company can do with a shipment. Which of the two does it never changes, whatever the status is. */
enum ShipmentAction {

	COUNT("count", ShipmentSide.RECEIVED), REJECT("reject", ShipmentSide.RECEIVED),
	ACCEPT_DIFFERENCE("accept-difference", ShipmentSide.SENT), REJECT_DIFFERENCE("reject-difference", ShipmentSide.SENT);

	private final String code;

	private final ShipmentSide side;

	ShipmentAction(String code, ShipmentSide side) {
		this.code = code;
		this.side = side;
	}

	/** The name that the screen knows. */
	String code() {
		return code;
	}

	ShipmentSide side() {
		return side;
	}

}
