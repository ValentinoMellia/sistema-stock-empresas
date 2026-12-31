package com.stockempresas.shipment;

import java.util.List;
import java.util.Set;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

/**
 * How a shipment behaves in one status: the actions it accepts, who can do them and where each one leads.
 * It refuses everything unless the class of the status says otherwise. It only answers: the database and
 * the stock belong to the services.
 */
abstract class ShipmentState {

	private final Set<ShipmentAction> accepted;

	protected ShipmentState(ShipmentAction... accepted) {
		this.accepted = Set.of(accepted);
	}

	/** The actions that a company can do now, for the screen to show their buttons. */
	final List<String> actionsFor(ShipmentSide side) {
		return accepted.stream().filter(action -> action.side() == side).map(ShipmentAction::code).sorted().toList();
	}

	final void require(ShipmentAction action) {
		if (!accepted.contains(action)) {
			throw refused();
		}
	}

	/** Where the shipment goes once it is counted. */
	ShipmentStatus afterCount(boolean matches) {
		throw refused();
	}

	/** Where the shipment goes once its receiver does not take it. */
	ShipmentStatus afterReject() {
		throw refused();
	}

	/** Where the shipment goes once its sender agrees with what was counted. */
	ShipmentStatus afterAcceptDifference() {
		throw refused();
	}

	/** Where the shipment goes once its sender does not agree. */
	ShipmentStatus afterRejectDifference() {
		throw refused();
	}

	private BusinessException refused() {
		return new BusinessException(ErrorCode.INVALID_STATUS);
	}

}
