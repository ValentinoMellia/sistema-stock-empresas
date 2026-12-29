package com.stockempresas.shipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.EnumSource.Mode;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

class ShipmentStateTest {

	@Test
	void countsWhatIsOnItsWay() {
		var state = ShipmentStatus.IN_TRANSIT.state();

		state.require(ShipmentAction.COUNT);
		assertThat(state.afterCount(true)).isEqualTo(ShipmentStatus.RECEIVED);
		assertThat(state.afterCount(false)).isEqualTo(ShipmentStatus.WITH_DIFFERENCES);
		assertThat(state.actionsFor(ShipmentSide.RECEIVED)).containsExactly("count", "reject");
		assertThat(state.actionsFor(ShipmentSide.SENT)).isEmpty();
	}

	@Test
	void rejectsWhatIsOnItsWay() {
		var state = ShipmentStatus.IN_TRANSIT.state();

		state.require(ShipmentAction.REJECT);
		assertThat(state.afterReject()).isEqualTo(ShipmentStatus.REJECTED);
	}

	@Test
	void answersADifferenceOnlyFromTheSideThatSent() {
		var state = ShipmentStatus.WITH_DIFFERENCES.state();

		state.require(ShipmentAction.ACCEPT_DIFFERENCE);
		state.require(ShipmentAction.REJECT_DIFFERENCE);
		assertThat(state.afterAcceptDifference()).isEqualTo(ShipmentStatus.RECEIVED);
		assertThat(state.afterRejectDifference()).isEqualTo(ShipmentStatus.IN_TRANSIT);
		assertThat(state.actionsFor(ShipmentSide.SENT)).containsExactly("accept-difference", "reject-difference");
		assertThat(state.actionsFor(ShipmentSide.RECEIVED)).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(mode = Mode.EXCLUDE, names = "IN_TRANSIT")
	void countsAndRejectsNothingElse(ShipmentStatus status) {
		var state = status.state();

		assertRefused(() -> state.require(ShipmentAction.COUNT));
		assertRefused(() -> state.afterCount(true));
		assertRefused(() -> state.require(ShipmentAction.REJECT));
		assertRefused(state::afterReject);
		assertThat(state.actionsFor(ShipmentSide.RECEIVED)).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(mode = Mode.EXCLUDE, names = "WITH_DIFFERENCES")
	void answersNoDifferenceInTheOthers(ShipmentStatus status) {
		var state = status.state();

		assertRefused(() -> state.require(ShipmentAction.ACCEPT_DIFFERENCE));
		assertRefused(state::afterAcceptDifference);
		assertRefused(() -> state.require(ShipmentAction.REJECT_DIFFERENCE));
		assertRefused(state::afterRejectDifference);
		assertThat(state.actionsFor(ShipmentSide.SENT)).isEmpty();
	}

	private void assertRefused(ThrowingCallable action) {
		assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class,
				refused -> assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_STATUS));
	}

}
