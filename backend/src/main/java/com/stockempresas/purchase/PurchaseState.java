package com.stockempresas.purchase;

import java.util.List;
import java.util.Set;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

/**
 * How a purchase behaves in one status: the actions it accepts, who can do them, where each one leads and whether
 * its units are reserved. It refuses everything unless the class of the status says otherwise. It only answers: the
 * database and the stock belong to the services.
 */
abstract class PurchaseState {

	private final Set<PurchaseAction> accepted;

	protected PurchaseState(PurchaseAction... accepted) {
		this.accepted = Set.of(accepted);
	}

	/** The actions that a company can do now, for the screen to show their buttons. */
	final List<String> actionsFor(PurchaseSide side, boolean sells) {
		return accepted.stream()
			.filter(action -> action.isFor(side) && (sells || !action.needsSelling()))
			.map(PurchaseAction::code)
			.sorted()
			.toList();
	}

	final void require(PurchaseAction action) {
		if (!accepted.contains(action)) {
			throw refused();
		}
	}

	/** Nobody can do anything else with the purchase. */
	final boolean isFinal() {
		return accepted.isEmpty();
	}

	/** Whether the supplier keeps apart what it accepted. */
	boolean reserves() {
		return false;
	}

	/** Where the purchase goes once its supplier takes it as it is. */
	PurchaseStatus afterAccept() {
		throw refused();
	}

	/** Where the purchase goes once its supplier does not take it. */
	PurchaseStatus afterReject() {
		throw refused();
	}

	/** Where the purchase goes once its supplier offers less. */
	PurchaseStatus afterAdjust() {
		throw refused();
	}

	/** Where the purchase goes once its buyer agrees with what was offered. */
	PurchaseStatus afterConfirmAdjustment() {
		throw refused();
	}

	/** Where the purchase goes once one of its two companies calls it off. */
	PurchaseStatus afterCancel() {
		throw refused();
	}

	/** Where the purchase goes once its supplier sends it. */
	PurchaseStatus afterDispatch() {
		throw refused();
	}

	/** Where the purchase goes once its supplier stops it, for the buyer to correct it. */
	PurchaseStatus afterHold() {
		throw refused();
	}

	/** Where the purchase goes once its buyer changes what it asks for. */
	PurchaseStatus afterModify() {
		throw refused();
	}

	private BusinessException refused() {
		return new BusinessException(ErrorCode.INVALID_STATUS);
	}

}
