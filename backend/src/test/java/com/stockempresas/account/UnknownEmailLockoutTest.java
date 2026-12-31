package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.stockempresas.AbstractApiTest.MovableClock;

/** What the answers of the sign in cannot show: how much is remembered. LockoutTest has the rest. */
class UnknownEmailLockoutTest {

	private static final String EMAIL = "nobody@prueba.example";

	private final MovableClock clock = new MovableClock();

	private final UnknownEmailLockout lockout = new UnknownEmailLockout(clock,
			new LockoutProperties(5, Duration.ofMinutes(1), Duration.ofMinutes(15)));

	@Test
	void forgetsTheOneThatFailedLongestAgoWhenItIsFull() {
		fail("oldest@prueba.example", 5);
		fail(EMAIL, 4);
		for (int i = 3; i <= UnknownEmailLockout.MOST_EMAILS; i++) {
			fail("invented" + i + "@prueba.example", 1);
		}
		// Full, and nobody forgotten yet. This failure also makes it the most recent one.
		assertThat(lockout.waitOf("oldest@prueba.example")).isEqualTo(Duration.ofMinutes(1));
		fail(EMAIL, 1);

		fail("one-more@prueba.example", 1);

		assertThat(lockout.waitOf("oldest@prueba.example")).isZero();
		assertThat(lockout.waitOf(EMAIL)).isEqualTo(Duration.ofMinutes(1));
	}

	// An account never forgets its failures by itself, so this one takes long to do it.
	@Test
	void forgetsAnEmailThirtyDaysAfterItsLastFailure() {
		fail(EMAIL, 4);
		clock.advance(Duration.ofDays(30).minusSeconds(1));
		fail(EMAIL, 1);
		assertThat(lockout.waitOf(EMAIL)).isEqualTo(Duration.ofMinutes(1));

		clock.advance(Duration.ofDays(30));
		fail(EMAIL, 4);

		assertThat(lockout.waitOf(EMAIL)).isZero();
	}

	private void fail(String email, int times) {
		for (int i = 0; i < times; i++) {
			assertThat(lockout.recordFailure(email)).isZero();
		}
	}

}
