package com.stockempresas.shipment;

/** The goods left and nobody counted them, or the sender asked to count them again. */
class InTransitState extends ShipmentState {

	InTransitState() {
		super(ShipmentAction.COUNT, ShipmentAction.REJECT);
	}

	@Override
	ShipmentStatus afterCount(boolean matches) {
		return matches ? ShipmentStatus.RECEIVED : ShipmentStatus.WITH_DIFFERENCES;
	}

	@Override
	ShipmentStatus afterReject() {
		return ShipmentStatus.REJECTED;
	}

}
