package com.stockempresas.shipment;

/** Something was missing, and the sender has to answer. */
class WithDifferencesState extends ShipmentState {

	WithDifferencesState() {
		super(ShipmentAction.ACCEPT_DIFFERENCE, ShipmentAction.REJECT_DIFFERENCE);
	}

	@Override
	ShipmentStatus afterAcceptDifference() {
		return ShipmentStatus.RECEIVED;
	}

	/** It has to be counted again. */
	@Override
	ShipmentStatus afterRejectDifference() {
		return ShipmentStatus.IN_TRANSIT;
	}

}
