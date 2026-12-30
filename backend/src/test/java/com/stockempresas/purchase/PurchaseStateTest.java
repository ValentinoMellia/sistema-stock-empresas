package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.EnumSource.Mode;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

class PurchaseStateTest {

	@Test
	void answersWhatWasSentOnlyFromTheSideThatSells() {
		var state = PurchaseStatus.SENT.state();

		state.require(PurchaseAction.ACCEPT);
		state.require(PurchaseAction.REJECT);
		state.require(PurchaseAction.ADJUST);
		assertThat(state.afterAccept()).isEqualTo(PurchaseStatus.ACCEPTED);
		assertThat(state.afterReject()).isEqualTo(PurchaseStatus.REJECTED);
		assertThat(state.afterAdjust()).isEqualTo(PurchaseStatus.ADJUSTED);
		assertThat(state.actionsFor(PurchaseSide.SOLD, true)).containsExactly("accept", "adjust", "cancel", "reject");
		assertThat(state.actionsFor(PurchaseSide.BOUGHT, true)).containsExactly("cancel", "lines");
	}

	@Test
	void offersOnlyToCancelToASupplierThatStoppedSelling() {
		assertThat(PurchaseStatus.SENT.state().actionsFor(PurchaseSide.SOLD, false)).containsExactly("cancel");
	}

	@ParameterizedTest
	@EnumSource(mode = Mode.EXCLUDE, names = "SENT")
	void answersNothingElse(PurchaseStatus status) {
		var state = status.state();

		assertRefused(() -> state.require(PurchaseAction.ACCEPT));
		assertRefused(state::afterAccept);
		assertRefused(() -> state.require(PurchaseAction.REJECT));
		assertRefused(state::afterReject);
		assertRefused(() -> state.require(PurchaseAction.ADJUST));
		assertRefused(state::afterAdjust);
		assertThat(state.actionsFor(PurchaseSide.SOLD, true)).doesNotContain("accept", "adjust", "reject");
	}

	// The buyer does not have to sell to others.
	@Test
	void confirmsAnAdjustmentOnlyFromTheSideThatBuys() {
		var state = PurchaseStatus.ADJUSTED.state();

		state.require(PurchaseAction.CONFIRM_ADJUSTMENT);
		assertThat(state.afterConfirmAdjustment()).isEqualTo(PurchaseStatus.ACCEPTED);
		assertThat(state.actionsFor(PurchaseSide.BOUGHT, false)).containsExactly("cancel", "confirm-adjustment");
		assertThat(state.actionsFor(PurchaseSide.SOLD, true)).containsExactly("cancel");
	}

	@ParameterizedTest
	@EnumSource(mode = Mode.EXCLUDE, names = "ADJUSTED")
	void confirmsNothingElse(PurchaseStatus status) {
		var state = status.state();

		assertRefused(() -> state.require(PurchaseAction.CONFIRM_ADJUSTMENT));
		assertRefused(state::afterConfirmAdjustment);
		assertThat(state.actionsFor(PurchaseSide.BOUGHT, true)).doesNotContain("confirm-adjustment");
	}

	@Test
	void sendsOnlyWhatWasAcceptedAndOnlyFromTheSideThatSells() {
		var state = PurchaseStatus.ACCEPTED.state();

		state.require(PurchaseAction.DISPATCH);
		assertThat(state.afterDispatch()).isEqualTo(PurchaseStatus.DISPATCHED);
		assertThat(state.actionsFor(PurchaseSide.SOLD, true)).containsExactly("cancel", "dispatch", "hold");
		assertThat(state.actionsFor(PurchaseSide.SOLD, false)).containsExactly("cancel");
		assertThat(state.actionsFor(PurchaseSide.BOUGHT, true)).containsExactly("cancel");
	}

	@ParameterizedTest
	@EnumSource(mode = Mode.EXCLUDE, names = "ACCEPTED")
	void sendsNothingElse(PurchaseStatus status) {
		var state = status.state();

		assertRefused(() -> state.require(PurchaseAction.DISPATCH));
		assertRefused(state::afterDispatch);
		assertThat(state.actionsFor(PurchaseSide.SOLD, true)).doesNotContain("dispatch");
	}

	@Test
	void putsOnHoldOnlyWhatWasAccepted() {
		var state = PurchaseStatus.ACCEPTED.state();

		state.require(PurchaseAction.HOLD);
		assertThat(state.afterHold()).isEqualTo(PurchaseStatus.ON_HOLD);
	}

	@ParameterizedTest
	@EnumSource(mode = Mode.EXCLUDE, names = "ACCEPTED")
	void putsNothingElseOnHold(PurchaseStatus status) {
		var state = status.state();

		assertRefused(() -> state.require(PurchaseAction.HOLD));
		assertRefused(state::afterHold);
		assertThat(state.actionsFor(PurchaseSide.SOLD, true)).doesNotContain("hold");
	}

	// The buyer does not have to sell to others.
	@ParameterizedTest
	@EnumSource(names = { "SENT", "ON_HOLD" })
	void changesTheLinesWhileNothingIsAcceptedAndSendsThemAgain(PurchaseStatus status) {
		var state = status.state();

		state.require(PurchaseAction.MODIFY);
		assertThat(state.afterModify()).isEqualTo(PurchaseStatus.SENT);
		assertThat(state.actionsFor(PurchaseSide.BOUGHT, false)).containsExactly("cancel", "lines");
		assertThat(state.actionsFor(PurchaseSide.SOLD, true)).doesNotContain("lines");
	}

	@ParameterizedTest
	@EnumSource(mode = Mode.EXCLUDE, names = { "SENT", "ON_HOLD" })
	void changesTheLinesOfNothingElse(PurchaseStatus status) {
		var state = status.state();

		assertRefused(() -> state.require(PurchaseAction.MODIFY));
		assertRefused(state::afterModify);
		assertThat(state.actionsFor(PurchaseSide.BOUGHT, true)).doesNotContain("lines");
	}

	// Neither of the two has to sell to others.
	@ParameterizedTest
	@EnumSource(names = { "SENT", "ADJUSTED", "ACCEPTED", "ON_HOLD" })
	void cancelsFromBothSidesUntilTheDispatch(PurchaseStatus status) {
		var state = status.state();

		state.require(PurchaseAction.CANCEL);
		assertThat(state.afterCancel()).isEqualTo(PurchaseStatus.CANCELLED);
		assertThat(PurchaseSide.values()).allSatisfy(side -> assertThat(state.actionsFor(side, false)).contains("cancel"));
	}

	@ParameterizedTest
	@EnumSource(names = { "DISPATCHED", "REJECTED", "CANCELLED" })
	void doesNothingWithAPurchaseThatEnded(PurchaseStatus status) {
		var state = status.state();

		assertRefused(() -> state.require(PurchaseAction.CANCEL));
		assertRefused(state::afterCancel);
		assertThat(PurchaseSide.values()).allSatisfy(side -> assertThat(state.actionsFor(side, true)).isEmpty());
	}

	@ParameterizedTest
	@EnumSource
	void hasUnitsReservedOnlyBetweenTheAnswerAndTheDispatch(PurchaseStatus status) {
		assertThat(status.state().reserves())
			.isEqualTo(status == PurchaseStatus.ADJUSTED || status == PurchaseStatus.ACCEPTED);
	}

	private void assertRefused(ThrowingCallable action) {
		assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class,
				refused -> assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_STATUS));
	}

}
