package com.stockempresas.account;

import java.time.Duration;
import java.time.Instant;

/** The failures in a row and the wait they gave. The same sums for an email with an account and without one. */
record FailedAttempts(int count, Instant lockedUntil) {

	static final FailedAttempts NONE = new FailedAttempts(0, null);

	/** How long is left to wait, or zero. */
	Duration waitAt(Instant now) {
		return lockedUntil == null || !lockedUntil.isAfter(now) ? Duration.ZERO : Duration.between(now, lockedUntil);
	}

	FailedAttempts oneMore(Instant now, LockoutProperties lockout) {
		Duration wait = lockout.waitAfter(count + 1);
		return new FailedAttempts(count + 1, wait.isZero() ? null : now.plus(wait));
	}

}
