package com.stockempresas.account;

import java.time.Instant;

/**
 * Who wrote the right password and still has to write the code, until when, and the date of that password. The session
 * keeps only this between the two steps: Spring Security does not look at it, so it opens nothing.
 */
record PendingSignIn(Long userId, Instant expiresAt, Instant passwordChangedAt) {

	boolean waitsAt(Instant now) {
		return now.isBefore(expiresAt);
	}

}
