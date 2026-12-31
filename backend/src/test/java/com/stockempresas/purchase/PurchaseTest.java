package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.stockempresas.shared.IdempotencyKey;

class PurchaseTest {

	private final Purchase purchase = new Purchase(1L, 2L, IdempotencyKey.of(UUID.randomUUID().toString()), Instant.EPOCH);

	// That way gives back what is reserved, and a dispatch takes it out: the same units would count twice.
	@Test
	void isNeverMarkedAsDispatchedLikeAnyOtherChange() {
		purchase.moveTo(PurchaseStatus.ACCEPTED);

		assertThatIllegalStateException().isThrownBy(() -> purchase.moveTo(PurchaseStatus.DISPATCHED));

		assertThat(purchase.status()).isEqualTo(PurchaseStatus.ACCEPTED);
	}

}
