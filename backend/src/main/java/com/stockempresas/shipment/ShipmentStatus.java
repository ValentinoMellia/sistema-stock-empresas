package com.stockempresas.shipment;

/** Where a shipment is. The last three are final. Each one has its class, which says what it accepts. */
enum ShipmentStatus {

	IN_TRANSIT(new InTransitState()), WITH_DIFFERENCES(new WithDifferencesState()), RECEIVED(new ReceivedState()),
	REJECTED(new RejectedState()), CANCELLED(new CancelledState());

	private final ShipmentState state;

	ShipmentStatus(ShipmentState state) {
		this.state = state;
	}

	ShipmentState state() {
		return state;
	}

}
