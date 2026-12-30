package com.stockempresas.shipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

	@ParameterizedTest
	@EnumSource(mode = Mode.EXCLUDE, names = "IN_TRANSIT")
	void refusesEverythingInTheOthers(ShipmentStatus status) {
		var state = status.state();

		assertThatThrownBy(() -> state.require(ShipmentAction.COUNT)).isInstanceOfSatisfying(BusinessException.class,
				refused -> assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_STATUS));
		assertThatThrownBy(() -> state.afterCount(true)).isInstanceOfSatisfying(BusinessException.class,
				refused -> assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_STATUS));
		assertThatThrownBy(() -> state.require(ShipmentAction.REJECT)).isInstanceOfSatisfying(BusinessException.class,
				refused -> assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_STATUS));
		assertThatThrownBy(state::afterReject).isInstanceOfSatisfying(BusinessException.class,
				refused -> assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_STATUS));
		assertThat(state.actionsFor(ShipmentSide.RECEIVED)).isEmpty();
		assertThat(state.actionsFor(ShipmentSide.SENT)).isEmpty();
	}

}
