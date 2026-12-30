package com.stockempresas.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DispatchItemTest {

	@Test
	void takesFromOneUnit() {
		assertThat(new DispatchItem(7L, 1).quantity()).isEqualTo(1);
	}

	// A negative number would add stock when sending.
	@ParameterizedTest
	@ValueSource(ints = { 0, -1 })
	void refusesLessThanOneUnit(int quantity) {
		assertThatIllegalArgumentException().isThrownBy(() -> new DispatchItem(7L, quantity))
			.withMessage("Product 7 needs at least one unit");
	}

}
