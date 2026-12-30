package com.stockempresas.purchase;

import java.util.List;
import java.util.stream.Stream;

/** Where a purchase is. The last three are final. Each one has its class, which says what it accepts. */
enum PurchaseStatus {

	SENT(new SentState()), ADJUSTED(new AdjustedState()), ACCEPTED(new AcceptedState()), ON_HOLD(new OnHoldState()),
	DISPATCHED(new DispatchedState()), REJECTED(new RejectedState()), CANCELLED(new CancelledState());

	private final PurchaseState state;

	PurchaseStatus(PurchaseState state) {
		this.state = state;
	}

	/** The ones that are not final. */
	static List<PurchaseStatus> open() {
		return Stream.of(values()).filter(status -> !status.state.isFinal()).toList();
	}

	PurchaseState state() {
		return state;
	}

}
